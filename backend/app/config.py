"""Settings come from environment variables (or a .env file). No secret has a usable default."""
from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    environment: str = "development"
    database_url: str = "sqlite:///./smartstudy.db"
    # Must be set in production: at least 32 random bytes. Startup refuses a weak one there.
    jwt_secret: str = "dev-only-change-me-dev-only-change-me"
    access_token_minutes: int = 15
    refresh_token_days: int = 30

    # AI: "gemini" (free tier), "groq", "openrouter", "ollama" or "rules" (no AI at all).
    ai_provider: str = "rules"
    gemini_api_key: str | None = None
    # "auto" picks a current free Flash model from the key's model list (model names change often).
    gemini_model: str = "auto"
    groq_api_key: str | None = None
    groq_model: str = "llama-3.3-70b-versatile"
    openrouter_api_key: str | None = None
    openrouter_model: str = "meta-llama/llama-3.3-70b-instruct:free"
    ollama_url: str = "http://localhost:11434"
    ollama_model: str = "llama3.1"
    ai_timeout_seconds: float = 60
    # Upper bound on an answer; shorter answers come back sooner.
    ai_max_output_tokens: int = 2048
    # Rough per-user daily cap on AI tokens (characters / 4), so a free key is not exhausted.
    daily_token_budget: int = 200_000

    # Code execution never happens on this server. "judge0" (RapidAPI free plan), "piston" (self-hosted) or "none".
    code_runner: str = "none"
    judge0_url: str = "https://judge0-ce.p.rapidapi.com"
    judge0_key: str | None = None
    piston_url: str | None = None
    run_timeout_ms: int = 3_000
    compile_timeout_ms: int = 10_000
    run_memory_limit_bytes: int = 128 * 1024 * 1024

    # Optional backups of original files (stored outside any web root, random names).
    # Off on hosts with a temporary disk (e.g. Render free), where files would vanish on restart.
    files_enabled: bool = True
    # Websites allowed to call the API from a browser (the web app on GitHub Pages), comma separated.
    cors_origins: str = "https://mzwit.github.io,http://localhost:8080,http://127.0.0.1:8080"
    upload_dir: str = "./uploads"
    max_upload_mb: int = 25
    clamav_host: str | None = None
    clamav_port: int = 3310

    rate_limit_per_minute: int = 60
    ai_rate_limit_per_minute: int = 20
    max_request_mb: int = 30

    @property
    def is_production(self) -> bool:
        return self.environment == "production"


def normalise_db_url(url: str) -> str:
    """Neon/Heroku-style postgres:// URLs -> SQLAlchemy's psycopg 3 driver."""
    for prefix in ("postgres://", "postgresql://"):
        if url.startswith(prefix):
            return "postgresql+psycopg://" + url[len(prefix):]
    return url


@lru_cache
def get_settings() -> Settings:
    s = Settings()
    s.database_url = normalise_db_url(s.database_url)
    if s.is_production and (len(s.jwt_secret) < 32 or "change-me" in s.jwt_secret):
        raise RuntimeError("Set JWT_SECRET to a long random value in production")
    if s.is_production and s.database_url.startswith("sqlite"):
        # Hosted disks are temporary: a SQLite file would lose every account on restart.
        raise RuntimeError(
            "DATABASE_URL is not set. In Render: Environment > add DATABASE_URL = your Neon "
            "connection string (postgresql://...sslmode=require)")
    return s
