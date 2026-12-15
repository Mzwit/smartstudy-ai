"""Optional private leaderboard among friends. Off until the student opts in; only display name
and weekly XP are ever shown, never study content or scores per module."""
from datetime import date

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from ..db import Friendship, User, WeeklyXp, get_db
from ..security import current_user

router = APIRouter(prefix="/social", tags=["leaderboard"])


def this_week() -> str:
    y, w, _ = date.today().isocalendar()
    return f"{y}-W{w:02d}"


class XpIn(BaseModel):
    week: str = Field(pattern=r"^\d{4}-W\d{2}$")
    xp: int = Field(ge=0, le=100_000)


class FriendIn(BaseModel):
    friend_code: str = Field(min_length=8, max_length=8)


class Entry(BaseModel):
    display_name: str
    xp: int
    is_you: bool


@router.put("/xp", status_code=204)
def report_xp(body: XpIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    row = db.get(WeeklyXp, (user.id, body.week)) or WeeklyXp(user_id=user.id, week=body.week, xp=0)
    row.xp = body.xp
    db.merge(row)
    db.commit()


@router.post("/friends", status_code=201)
def add_friend(body: FriendIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    friend = db.query(User).filter(User.friend_code == body.friend_code.upper()).first()
    if friend is None or friend.id == user.id:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "No student with that code")
    for a, b in ((user.id, friend.id), (friend.id, user.id)):
        if db.get(Friendship, (a, b)) is None:
            db.add(Friendship(user_id=a, friend_id=b))
    db.commit()
    return {"display_name": friend.display_name}


@router.delete("/friends/{friend_code}", status_code=204)
def remove_friend(friend_code: str, user: User = Depends(current_user), db: Session = Depends(get_db)):
    friend = db.query(User).filter(User.friend_code == friend_code.upper()).first()
    if friend:
        db.query(Friendship).filter(((Friendship.user_id == user.id) & (Friendship.friend_id == friend.id)) |
                                    ((Friendship.user_id == friend.id) & (Friendship.friend_id == user.id))).delete()
        db.commit()


@router.get("/leaderboard", response_model=list[Entry])
def leaderboard(user: User = Depends(current_user), db: Session = Depends(get_db)):
    if not user.leaderboard_opt_in:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Turn on the leaderboard in settings first")
    ids = [f.friend_id for f in db.query(Friendship).filter(Friendship.user_id == user.id)] + [user.id]
    people = db.query(User).filter(User.id.in_(ids), User.leaderboard_opt_in.is_(True)).all()
    week = this_week()
    xp = {r.user_id: r.xp for r in db.query(WeeklyXp).filter(WeeklyXp.week == week, WeeklyXp.user_id.in_(ids))}
    return sorted((Entry(display_name=p.display_name, xp=xp.get(p.id, 0), is_you=p.id == user.id) for p in people),
                  key=lambda e: -e.xp)
