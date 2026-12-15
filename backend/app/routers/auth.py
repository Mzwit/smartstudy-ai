import os

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, EmailStr, Field
from sqlalchemy.orm import Session

from ..config import get_settings
from ..db import StoredFile, User, get_db
from ..ratelimit import limit_by_ip
from ..security import (create_access_token, current_user, hash_password, issue_refresh_token, new_friend_code,
                        rotate_refresh_token, verify_password)

router = APIRouter(prefix="/auth", tags=["auth"])


class RegisterIn(BaseModel):
    email: EmailStr
    password: str = Field(min_length=10, max_length=128)
    display_name: str = Field(min_length=1, max_length=80)


class LoginIn(BaseModel):
    email: EmailStr
    password: str = Field(max_length=128)


class RefreshIn(BaseModel):
    refresh_token: str = Field(max_length=200)


class TokensOut(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in: int


class MeOut(BaseModel):
    id: str
    email: str
    display_name: str
    friend_code: str
    leaderboard_opt_in: bool
    training_consent: bool


class MePatch(BaseModel):
    display_name: str | None = Field(default=None, min_length=1, max_length=80)
    leaderboard_opt_in: bool | None = None
    training_consent: bool | None = None


def _tokens(db: Session, user_id: str) -> TokensOut:
    refresh = issue_refresh_token(db, user_id)
    db.commit()
    return TokensOut(access_token=create_access_token(user_id), refresh_token=refresh,
                     expires_in=get_settings().access_token_minutes * 60)


@router.post("/register", response_model=TokensOut, status_code=201, dependencies=[Depends(limit_by_ip)])
def register(body: RegisterIn, db: Session = Depends(get_db)):
    email = body.email.lower()
    if db.query(User).filter(User.email == email).first():
        raise HTTPException(status.HTTP_409_CONFLICT, "An account with this email already exists")
    code = new_friend_code()
    while db.query(User).filter(User.friend_code == code).first():
        code = new_friend_code()
    user = User(email=email, display_name=body.display_name.strip(), password_hash=hash_password(body.password), friend_code=code)
    db.add(user)
    db.flush()
    return _tokens(db, user.id)


@router.post("/login", response_model=TokensOut, dependencies=[Depends(limit_by_ip)])
def login(body: LoginIn, db: Session = Depends(get_db)):
    user = db.query(User).filter(User.email == body.email.lower()).first()
    # Same message either way, so the endpoint does not reveal which emails exist.
    if user is None or not verify_password(body.password, user.password_hash):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Email or password is wrong")
    return _tokens(db, user.id)


@router.post("/refresh", response_model=TokensOut, dependencies=[Depends(limit_by_ip)])
def refresh(body: RefreshIn, db: Session = Depends(get_db)):
    user_id = rotate_refresh_token(db, body.refresh_token)
    return _tokens(db, user_id)


@router.get("/me", response_model=MeOut)
def me(user: User = Depends(current_user)):
    return MeOut(id=user.id, email=user.email, display_name=user.display_name, friend_code=user.friend_code,
                 leaderboard_opt_in=user.leaderboard_opt_in, training_consent=user.training_consent)


@router.patch("/me", response_model=MeOut)
def update_me(body: MePatch, user: User = Depends(current_user), db: Session = Depends(get_db)):
    for field, value in body.model_dump(exclude_none=True).items():
        setattr(user, field, value)
    db.commit()
    return me(user)


@router.delete("/me", status_code=204)
def delete_account(user: User = Depends(current_user), db: Session = Depends(get_db)):
    """Deletes the account and everything stored for it, including backed-up files."""
    upload_dir = get_settings().upload_dir
    for f in db.query(StoredFile).filter(StoredFile.user_id == user.id):
        path = os.path.join(upload_dir, f.storage_name)
        if os.path.exists(path):
            os.remove(path)
    db.delete(user)  # cascades to every user-owned table
    db.commit()
