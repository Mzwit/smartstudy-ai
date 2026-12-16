import json

import httpx
import pytest

from app.ai.providers import GeminiProvider, pick_gemini_model
from app.config import Settings, get_settings, normalise_db_url

from .conftest import auth, register


def test_neon_urls_use_psycopg3():
    assert normalise_db_url("postgresql://u:p@ep-x.neon.tech/db?sslmode=require").startswith("postgresql+psycopg://u:p@ep-x")
    assert normalise_db_url("postgres://u:p@h/db") == "postgresql+psycopg://u:p@h/db"
    assert normalise_db_url("sqlite:///x.db") == "sqlite:///x.db"


def test_picks_newest_stable_general_flash_model():
    models = [
        {"name": "models/gemini-3.1-flash-lite", "supportedGenerationMethods": ["generateContent"]},
        {"name": "models/gemini-3.8-flash", "supportedGenerationMethods": ["generateContent"]},
        {"name": "models/gemini-3.8-flash-image", "supportedGenerationMethods": ["generateContent"]},
        {"name": "models/gemini-3.9-flash-preview-tts", "supportedGenerationMethods": ["generateContent"]},
        {"name": "models/gemini-3.6-flash", "supportedGenerationMethods": ["generateContent"]},
        {"name": "models/text-embedding-9", "supportedGenerationMethods": ["embedContent"]},
    ]
    assert pick_gemini_model(models) == "gemini-3.8-flash"
    assert pick_gemini_model([]) is None


class FakeTransport(httpx.AsyncBaseTransport):
    def __init__(self, handler):
        self.handler, self.calls = handler, []

    async def handle_async_request(self, request):
        self.calls.append(request)
        return self.handler(request, len(self.calls))


@pytest.mark.anyio
async def test_gemini_auto_discovers_model_and_retries_on_429(monkeypatch):
    def handler(req: httpx.Request, n: int):
        if req.url.path.endswith("/models"):
            return httpx.Response(200, json={"models": [{"name": "models/gemini-3.8-flash", "supportedGenerationMethods": ["generateContent"]}]})
        if n == 2:
            return httpx.Response(429, headers={"retry-after": "0"})
        return httpx.Response(200, json={"candidates": [{"content": {"parts": [{"text": "{\"ok\": true}"}]}}], "usageMetadata": {"totalTokenCount": 42}})

    transport = FakeTransport(handler)
    real = httpx.AsyncClient
    monkeypatch.setattr(httpx, "AsyncClient", lambda **kw: real(transport=transport, **kw))
    p = GeminiProvider(Settings(gemini_api_key="k", gemini_model="auto"))
    text, tokens = await p.complete_json("sys", "user")
    assert json.loads(text) == {"ok": True} and tokens == 42
    assert p.model == "gemini-3.8-flash"
    assert "gemini-3.8-flash:generateContent" in str(transport.calls[-1].url)
    assert len(transport.calls) == 3  # list, 429, retry


@pytest.mark.anyio
async def test_gemini_is_tuned_for_speed(monkeypatch):
    """Minimal thinking first, step down to low when refused, remember it, reuse one connection."""
    bodies = []

    def handler(req: httpx.Request, n: int):
        if req.url.path.endswith("/models"):
            return httpx.Response(200, json={"models": [{"name": "models/gemini-3.8-flash", "supportedGenerationMethods": ["generateContent"]}]})
        body = json.loads(req.content)
        bodies.append(body)
        if body["generationConfig"].get("thinkingConfig", {}).get("thinkingLevel") == "minimal":
            return httpx.Response(400, json={"error": {"message": "Thinking level MINIMAL is not supported for this model."}})
        return httpx.Response(200, json={"candidates": [{"content": {"parts": [
            {"text": "plan", "thought": True}, {"text": "{\"ok\": 1}"}]}}]})

    transport = FakeTransport(handler)
    real = httpx.AsyncClient
    made = []
    monkeypatch.setattr(httpx, "AsyncClient", lambda **kw: made.append(1) or real(transport=transport, **kw))
    p = GeminiProvider(Settings(gemini_api_key="k", gemini_model="auto"))
    await p.warm_up()
    assert p.model == "gemini-3.8-flash"
    text, _ = await p.complete_json("sys", "q1")
    assert json.loads(text) == {"ok": 1}  # thought parts are dropped
    await p.complete_json("sys", "q2")
    levels = [b["generationConfig"]["thinkingConfig"]["thinkingLevel"] for b in bodies]
    assert levels == ["minimal", "low", "low"]  # learned once, not retried every time
    assert all(b["generationConfig"]["maxOutputTokens"] == 2048 for b in bodies)
    assert len(made) == 1  # one kept-alive client for everything
    await p.aclose()


def test_auto_lite_prefers_flash_lite():
    models = [{"name": f"models/{n}", "supportedGenerationMethods": ["generateContent"]}
              for n in ("gemini-3.8-flash", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite")]
    assert pick_gemini_model(models, prefer_lite=True) == "gemini-3.5-flash-lite"
    assert pick_gemini_model(models) == "gemini-3.8-flash"


def test_missing_gemini_key_falls_back_to_rules():
    from app.ai.providers import build_provider
    assert build_provider(Settings(ai_provider="gemini", gemini_api_key=None)) is None


@pytest.fixture
def anyio_backend():
    return "asyncio"


def test_judge0_runs_code(client, monkeypatch):
    s = get_settings()
    monkeypatch.setattr(s, "code_runner", "judge0")
    monkeypatch.setattr(s, "judge0_key", "test-key")
    seen = {}

    def handler(req: httpx.Request, n: int):
        seen["body"] = json.loads(req.content)
        seen["headers"] = req.headers
        return httpx.Response(201, json={"stdout": "5\n", "stderr": None, "compile_output": None, "exit_code": 0,
                                         "status": {"id": 3, "description": "Accepted"}})

    transport = FakeTransport(handler)
    real = httpx.AsyncClient
    monkeypatch.setattr(httpx, "AsyncClient", lambda **kw: real(transport=transport, **kw))
    t = register(client)
    r = client.post("/code/run", json={"language": "Python", "code": "print(2+3)"}, headers=auth(t)).json()
    assert r == {"compiled": True, "stdout": "5\n", "stderr": "", "exit_code": 0, "timed_out": False}
    assert seen["body"]["language_id"] == 71 and seen["body"]["enable_network"] is False
    assert seen["headers"]["x-rapidapi-key"] == "test-key"


def test_judge0_compile_error_and_daily_limit(client, monkeypatch):
    s = get_settings()
    monkeypatch.setattr(s, "code_runner", "judge0")
    monkeypatch.setattr(s, "judge0_key", "k")
    replies = iter([
        httpx.Response(201, json={"stdout": None, "compile_output": "main.cpp:1: error", "exit_code": None, "status": {"id": 6, "description": "Compilation Error"}}),
        httpx.Response(429, json={"message": "quota"}),
    ])
    real = httpx.AsyncClient
    monkeypatch.setattr(httpx, "AsyncClient", lambda **kw: real(transport=FakeTransport(lambda req, n: next(replies)), **kw))
    t = register(client)
    r = client.post("/code/run", json={"language": "C++", "code": "int main( {"}, headers=auth(t)).json()
    assert r["compiled"] is False and "error" in r["stderr"]
    assert client.post("/code/run", json={"language": "C++", "code": "x"}, headers=auth(t)).status_code == 429


def test_file_backup_can_be_switched_off(client, monkeypatch):
    monkeypatch.setattr(get_settings(), "files_enabled", False)
    t = register(client)
    assert client.get("/files", headers=auth(t)).status_code == 404


def test_production_refuses_sqlite(monkeypatch):
    import pytest
    from app.config import get_settings
    monkeypatch.setenv("ENVIRONMENT", "production")
    monkeypatch.setenv("JWT_SECRET", "x" * 48)
    monkeypatch.delenv("DATABASE_URL", raising=False)
    get_settings.cache_clear() if hasattr(get_settings, "cache_clear") else None
    with pytest.raises(RuntimeError, match="DATABASE_URL is not set"):
        get_settings()
    get_settings.cache_clear() if hasattr(get_settings, "cache_clear") else None


def test_cors_allows_the_web_app_only(client):
    ok = client.options("/health", headers={"Origin": "https://mzwit.github.io", "Access-Control-Request-Method": "GET"})
    assert ok.headers.get("access-control-allow-origin") == "https://mzwit.github.io"
    bad = client.options("/health", headers={"Origin": "https://evil.example", "Access-Control-Request-Method": "GET"})
    assert "access-control-allow-origin" not in bad.headers
