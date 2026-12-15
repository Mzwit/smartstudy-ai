"""Code runs only in an external sandbox: Judge0 (hosted, free plan) or a self-hosted Piston.
Both isolate the program with CPU, memory and time limits. This server never executes code."""
import httpx
from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field

from ..config import get_settings
from ..db import User
from ..ratelimit import limit_ai

router = APIRouter(prefix="/code", tags=["code"])

PISTON_LANG = {"C++": "c++", "Java": "java", "Python": "python", "JavaScript": "javascript", "Kotlin": "kotlin",
               "C#": "csharp", "C": "c", "PHP": "php", "SQL": "sqlite3"}
FILE_NAME = {"Java": "Main.java", "Kotlin": "main.kt", "C++": "main.cpp", "Python": "main.py", "C#": "main.cs", "SQL": "main.sql"}


class RunIn(BaseModel):
    language: str
    code: str = Field(min_length=1, max_length=50_000)
    stdin: str = Field(default="", max_length=10_000)


class RunOut(BaseModel):
    compiled: bool
    stdout: str
    stderr: str
    exit_code: int | None
    timed_out: bool


# Judge0 CE language ids (stable across Judge0 CE releases).
JUDGE0_LANG = {"C++": 54, "Java": 62, "Python": 71, "JavaScript": 63, "Kotlin": 78, "C#": 51, "C": 50, "PHP": 68, "SQL": 82}


@router.post("/run", response_model=RunOut)
async def run(body: RunIn, user: User = Depends(limit_ai)):
    s = get_settings()
    runner = s.code_runner.lower()
    if runner == "judge0" and s.judge0_key:
        return await _judge0(body, s)
    if runner == "piston" and s.piston_url:
        return await _piston(body, s)
    raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "Code running is not set up on this server")


async def _judge0(body: RunIn, s) -> RunOut:
    lang = JUDGE0_LANG.get(body.language)
    if lang is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, f"{body.language} cannot be run yet")
    payload = {"language_id": lang, "source_code": body.code, "stdin": body.stdin,
               "cpu_time_limit": max(1, s.run_timeout_ms // 1000), "memory_limit": s.run_memory_limit_bytes // 1024,
               "enable_network": False}
    host = s.judge0_url.removeprefix("https://").removeprefix("http://").split("/")[0]
    headers = {"X-RapidAPI-Key": s.judge0_key, "X-RapidAPI-Host": host}
    try:
        async with httpx.AsyncClient(timeout=40) as c:
            r = await c.post(f"{s.judge0_url.rstrip('/')}/submissions", params={"base64_encoded": "false", "wait": "true"},
                             json=payload, headers=headers)
    except httpx.HTTPError:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "The code sandbox is not reachable")
    if r.status_code == 429:
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, "Today's free code runs are used up. Submit to have it marked without running.")
    if r.status_code not in (200, 201):
        raise HTTPException(status.HTTP_502_BAD_GATEWAY, "The code sandbox rejected the run")
    d = r.json()
    status_id = (d.get("status") or {}).get("id", 0)
    compile_err = d.get("compile_output") or ""
    return RunOut(
        compiled=status_id != 6,  # 6 = Compilation Error
        stdout=(d.get("stdout") or "")[:10_000],
        stderr=(compile_err + (d.get("stderr") or "") + ("" if status_id in (3, 4) else f"\n{(d.get('status') or {}).get('description', '')}")).strip()[:10_000],
        exit_code=d.get("exit_code"),
        timed_out=status_id == 5,  # 5 = Time Limit Exceeded
    )


async def _piston(body: RunIn, s) -> RunOut:
    lang = PISTON_LANG.get(body.language)
    if lang is None:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, f"{body.language} cannot be run yet")
    payload = {
        "language": lang, "version": "*",
        "files": [{"name": FILE_NAME.get(body.language, "main.txt"), "content": body.code}],
        "stdin": body.stdin,
        "run_timeout": s.run_timeout_ms, "compile_timeout": s.compile_timeout_ms,
        "run_memory_limit": s.run_memory_limit_bytes, "compile_memory_limit": s.run_memory_limit_bytes * 2,
    }
    try:
        async with httpx.AsyncClient(timeout=30) as c:
            r = await c.post(f"{s.piston_url.rstrip('/')}/api/v2/execute", json=payload)
    except httpx.HTTPError:
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "The code sandbox is not reachable")
    if r.status_code != 200:
        raise HTTPException(status.HTTP_502_BAD_GATEWAY, "The code sandbox rejected the run")
    data = r.json()
    comp, runr = data.get("compile") or {}, data.get("run") or {}
    compiled = comp.get("code", 0) in (0, None)
    out = (runr.get("stdout") or "")[:10_000]
    err = ((comp.get("stderr") or "") + (runr.get("stderr") or ""))[:10_000]
    return RunOut(compiled=compiled, stdout=out, stderr=err, exit_code=runr.get("code"),
                  timed_out=runr.get("signal") == "SIGKILL" or "timed out" in err.lower())
