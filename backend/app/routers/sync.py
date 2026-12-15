"""Offline-first sync. The phone pushes rows it changed and pulls rows changed elsewhere since
its last server sequence number. Conflicts: the newer client updatedAt wins."""
import json

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field
from sqlalchemy import func
from sqlalchemy.orm import Session

from ..db import SyncRecord, User, get_db
from ..security import current_user

router = APIRouter(prefix="/sync", tags=["sync"])

SYNCED_TABLES = {
    "universities", "faculties", "programmes", "academic_years", "semesters", "modules", "topics", "learning_cards",
    "flashcards", "exam_papers", "exam_questions", "marking_guides", "question_attempts", "answer_evaluations",
    "revision_schedules", "study_goals", "user_preferences", "xp_transactions", "achievements", "performance_stats",
}


class Row(BaseModel):
    table: str = Field(max_length=40)
    id: str = Field(max_length=120)
    updated_at: int
    deleted: bool = False
    data: dict


class PushIn(BaseModel):
    rows: list[Row] = Field(max_length=2_000)


class PushOut(BaseModel):
    accepted: int
    ignored_older: int
    rejected_tables: list[str]
    server_seq: int


class PullOut(BaseModel):
    rows: list[Row]
    server_seq: int
    has_more: bool


def _max_seq(db: Session, user_id: str) -> int:
    return db.query(func.coalesce(func.max(SyncRecord.server_seq), 0)).filter(SyncRecord.user_id == user_id).scalar()


@router.post("/push", response_model=PushOut)
def push(body: PushIn, user: User = Depends(current_user), db: Session = Depends(get_db)):
    seq = _max_seq(db, user.id)
    accepted = older = 0
    rejected: set[str] = set()
    for r in body.rows:
        if r.table not in SYNCED_TABLES:
            rejected.add(r.table)
            continue
        existing = db.query(SyncRecord).filter_by(user_id=user.id, table_name=r.table, row_id=r.id).first()
        if existing and existing.updated_at >= r.updated_at:
            older += 1
            continue
        seq += 1
        payload = json.dumps(r.data, separators=(",", ":"))
        if existing:
            existing.data_json, existing.updated_at, existing.deleted, existing.server_seq = payload, r.updated_at, r.deleted, seq
        else:
            db.add(SyncRecord(user_id=user.id, table_name=r.table, row_id=r.id, data_json=payload,
                              updated_at=r.updated_at, deleted=r.deleted, server_seq=seq))
        accepted += 1
    db.commit()
    return PushOut(accepted=accepted, ignored_older=older, rejected_tables=sorted(rejected), server_seq=seq)


@router.get("/pull", response_model=PullOut)
def pull(since: int = 0, limit: int = 500, user: User = Depends(current_user), db: Session = Depends(get_db)):
    limit = max(1, min(limit, 1_000))
    rows = (db.query(SyncRecord).filter(SyncRecord.user_id == user.id, SyncRecord.server_seq > since)
            .order_by(SyncRecord.server_seq).limit(limit + 1).all())
    page = rows[:limit]
    return PullOut(
        rows=[Row(table=r.table_name, id=r.row_id, updated_at=r.updated_at, deleted=r.deleted, data=json.loads(r.data_json)) for r in page],
        server_seq=page[-1].server_seq if page else since,
        has_more=len(rows) > limit,
    )
