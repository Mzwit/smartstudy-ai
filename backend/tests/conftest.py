import json
import os
import tempfile

_tmp = tempfile.mkdtemp()
os.environ.update({
    "DATABASE_URL": f"sqlite:///{_tmp}/test.db",
    "JWT_SECRET": "test-secret-that-is-long-enough-123456",
    "AI_PROVIDER": "rules",
    "UPLOAD_DIR": f"{_tmp}/uploads",
    "DAILY_TOKEN_BUDGET": "200000",
})

import pytest  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

from app.db import Base, engine  # noqa: E402
from app.main import app  # noqa: E402
from app.ratelimit import limiter  # noqa: E402


class FakeProvider:
    """Returns canned JSON per task, chosen by a keyword in the system prompt."""
    name = "fake"

    def __init__(self):
        self.replies: dict[str, str] = {}
        self.calls = 0

    async def complete_json(self, system: str, user: str):
        self.calls += 1
        for key, reply in self.replies.items():
            if key in system:
                return reply, 500
        return "{}", 10


@pytest.fixture()
def client():
    Base.metadata.drop_all(engine)
    Base.metadata.create_all(engine)
    limiter.reset()
    with TestClient(app) as c:
        app.state.ai_provider = None
        yield c


@pytest.fixture()
def fake_ai(client):
    p = FakeProvider()
    app.state.ai_provider = p
    yield p
    app.state.ai_provider = None


def register(client, email="student@example.com", name="Lindiwe"):
    r = client.post("/auth/register", json={"email": email, "password": "correct horse battery", "display_name": name})
    assert r.status_code == 201, r.text
    return r.json()


def auth(tokens):
    return {"Authorization": f"Bearer {tokens['access_token']}"}


def as_json(obj) -> str:
    return json.dumps(obj)
