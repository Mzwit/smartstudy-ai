"""Optional private backups of original files. Validated by content, size-capped, malware-scanned
when ClamAV is configured, stored under random names outside any web root, and only ever
served back to their owner (no direct object references across users)."""
import hashlib
import os
import socket
import struct
from uuid import uuid4

from fastapi import APIRouter, Depends, HTTPException, UploadFile, status
from fastapi.responses import FileResponse
from pydantic import BaseModel
from sqlalchemy.orm import Session

from ..config import get_settings
from ..db import StoredFile, User, get_db
from ..security import current_user

def files_on():
    if not get_settings().files_enabled:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "File backup is switched off on this server")


router = APIRouter(prefix="/files", tags=["files"], dependencies=[Depends(files_on)])


def sniff(head: bytes, names_in_zip: list[str] | None = None) -> str | None:
    if head.startswith(b"%PDF"):
        return "application/pdf"
    if head.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if head.startswith(b"\x89PNG"):
        return "image/png"
    if head[:4] == b"RIFF" and head[8:12] == b"WEBP":
        return "image/webp"
    if head.startswith(b"PK\x03\x04"):
        names = names_in_zip or []
        if "word/document.xml" in names:
            return "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        if any(n.startswith("ppt/slides/") for n in names):
            return "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        return None
    if b"\x00" not in head:
        try:
            head.decode("utf-8")
            return "text/plain"
        except UnicodeDecodeError:
            return None
    return None


def clamav_clean(data: bytes) -> bool:
    """True if clean or ClamAV is not configured. False if a virus is found."""
    s = get_settings()
    if not s.clamav_host:
        return True
    try:
        with socket.create_connection((s.clamav_host, s.clamav_port), timeout=20) as sock:
            sock.sendall(b"zINSTREAM\0")
            for i in range(0, len(data), 64 * 1024):
                chunk = data[i:i + 64 * 1024]
                sock.sendall(struct.pack("!I", len(chunk)) + chunk)
            sock.sendall(struct.pack("!I", 0))
            reply = sock.recv(4096).decode(errors="replace")
    except OSError:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "Virus scanner unavailable; try again later")
    return reply.strip().endswith("OK")


class FileOut(BaseModel):
    id: str
    original_name: str
    mime_type: str
    size_bytes: int
    sha256: str


@router.post("", response_model=FileOut, status_code=201)
async def upload(file: UploadFile, user: User = Depends(current_user), db: Session = Depends(get_db)):
    s = get_settings()
    limit = s.max_upload_mb * 1024 * 1024
    data = await file.read(limit + 1)
    if not data:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "The file is empty")
    if len(data) > limit:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, f"Files must be {s.max_upload_mb} MB or smaller")
    names = None
    if data.startswith(b"PK\x03\x04"):
        import io
        import zipfile
        try:
            with zipfile.ZipFile(io.BytesIO(data)) as z:
                if len(z.infolist()) > 2_000 or sum(i.file_size for i in z.infolist()) > 200 * 1024 * 1024:
                    raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "File expands too much to accept")
                names = z.namelist()
        except zipfile.BadZipFile:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "Damaged document")
    mime = sniff(data[:4096], names)
    if mime is None:
        raise HTTPException(status.HTTP_415_UNSUPPORTED_MEDIA_TYPE, "Unsupported file type")
    if not clamav_clean(data):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "The file was flagged by the virus scanner")
    digest = hashlib.sha256(data).hexdigest()
    existing = db.query(StoredFile).filter_by(user_id=user.id, sha256=digest).first()
    if existing:
        return FileOut.model_validate(existing, from_attributes=True)
    os.makedirs(s.upload_dir, exist_ok=True)
    storage = uuid4().hex
    with open(os.path.join(s.upload_dir, storage), "wb") as f:
        f.write(data)
    name = os.path.basename(file.filename or "file")[:255]
    row = StoredFile(user_id=user.id, original_name=name, mime_type=mime, size_bytes=len(data), sha256=digest, storage_name=storage)
    db.add(row)
    db.commit()
    return FileOut.model_validate(row, from_attributes=True)


@router.get("", response_model=list[FileOut])
def list_files(user: User = Depends(current_user), db: Session = Depends(get_db)):
    return [FileOut.model_validate(f, from_attributes=True) for f in db.query(StoredFile).filter_by(user_id=user.id)]


def _owned(db: Session, user: User, file_id: str) -> StoredFile:
    f = db.query(StoredFile).filter_by(id=file_id, user_id=user.id).first()
    if f is None:  # 404 whether it does not exist or belongs to someone else
        raise HTTPException(status.HTTP_404_NOT_FOUND, "File not found")
    return f


@router.get("/{file_id}")
def download(file_id: str, user: User = Depends(current_user), db: Session = Depends(get_db)):
    f = _owned(db, user, file_id)
    return FileResponse(os.path.join(get_settings().upload_dir, f.storage_name), media_type=f.mime_type, filename=f.original_name)


@router.delete("/{file_id}", status_code=204)
def delete(file_id: str, user: User = Depends(current_user), db: Session = Depends(get_db)):
    f = _owned(db, user, file_id)
    path = os.path.join(get_settings().upload_dir, f.storage_name)
    if os.path.exists(path):
        os.remove(path)
    db.delete(f)
    db.commit()
