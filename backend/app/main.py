"""SmartStudy AI API. Run: uvicorn app.main:app --host 0.0.0.0 --port 8000 (behind HTTPS)."""
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse

from .ai.providers import build_provider
from .config import get_settings
from .db import Base, engine
from .routers import ai, auth, code, files, social, sync

logging.basicConfig(level=logging.INFO)


@asynccontextmanager
async def lifespan(app: FastAPI):
    s = get_settings()
    if not s.is_production:
        Base.metadata.create_all(engine)  # production uses Alembic migrations
    app.state.ai_provider = build_provider(s)
    warm = getattr(app.state.ai_provider, "warm_up", None)
    if warm:
        import asyncio
        app.state.warm_task = asyncio.create_task(warm())
    yield
    close = getattr(app.state.ai_provider, "aclose", None)
    if close:
        await close()


app = FastAPI(
    title="SmartStudy AI API",
    version="1.0.0",
    description="Backend for the SmartStudy AI Android app: accounts, AI extraction and marking, tutor, code sandbox, sync.",
    lifespan=lifespan,
    docs_url="/docs" if not get_settings().is_production else None,
    redoc_url=None,
)

# Bearer tokens, no cookies: credentials stay off, so only the listed sites can call from a browser.
app.add_middleware(
    CORSMiddleware,
    allow_origins=[o.strip() for o in get_settings().cors_origins.split(",") if o.strip()],
    allow_methods=["GET", "POST", "PUT", "PATCH", "DELETE"],
    allow_headers=["Authorization", "Content-Type"],
    max_age=86400,
)


@app.middleware("http")
async def guard(request: Request, call_next):
    limit = get_settings().max_request_mb * 1024 * 1024
    length = request.headers.get("content-length")
    if length and length.isdigit() and int(length) > limit:
        return JSONResponse({"detail": "Request too large"}, status_code=413)
    response = await call_next(request)
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["X-Frame-Options"] = "DENY"
    response.headers["Referrer-Policy"] = "no-referrer"
    response.headers["Cache-Control"] = "no-store"
    if get_settings().is_production:
        response.headers["Strict-Transport-Security"] = "max-age=63072000; includeSubDomains"
    return response


@app.get("/health", tags=["meta"])
def health():
    return {"status": "ok"}


for r in (auth.router, ai.router, code.router, sync.router, files.router, social.router):
    app.include_router(r)
