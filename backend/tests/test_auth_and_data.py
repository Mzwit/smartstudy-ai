from app.ratelimit import limiter

from .conftest import auth, register


def test_register_login_me(client):
    t = register(client)
    me = client.get("/auth/me", headers=auth(t)).json()
    assert me["email"] == "student@example.com" and len(me["friend_code"]) == 8
    assert me["training_consent"] is False  # never on by default
    r = client.post("/auth/login", json={"email": "STUDENT@example.com", "password": "correct horse battery"})
    assert r.status_code == 200


def test_wrong_password_and_unknown_email_look_the_same(client):
    register(client)
    a = client.post("/auth/login", json={"email": "student@example.com", "password": "nope-nope-nope"})
    b = client.post("/auth/login", json={"email": "nobody@example.com", "password": "nope-nope-nope"})
    assert a.status_code == b.status_code == 401 and a.json() == b.json()


def test_duplicate_and_weak_password_rejected(client):
    register(client)
    assert client.post("/auth/register", json={"email": "student@example.com", "password": "x" * 12, "display_name": "A"}).status_code == 409
    assert client.post("/auth/register", json={"email": "b@example.com", "password": "short", "display_name": "A"}).status_code == 422


def test_refresh_rotates_and_reuse_is_blocked(client):
    t = register(client)
    r1 = client.post("/auth/refresh", json={"refresh_token": t["refresh_token"]})
    assert r1.status_code == 200
    reuse = client.post("/auth/refresh", json={"refresh_token": t["refresh_token"]})
    assert reuse.status_code == 401
    # Reuse revokes the whole family, including the token issued by r1.
    assert client.post("/auth/refresh", json={"refresh_token": r1.json()["refresh_token"]}).status_code == 401


def test_protected_routes_need_token(client):
    assert client.get("/auth/me").status_code == 401
    assert client.get("/auth/me", headers={"Authorization": "Bearer junk"}).status_code == 401


def test_login_is_rate_limited(client):
    limiter.reset()
    codes = [client.post("/auth/login", json={"email": "x@example.com", "password": "whatever-123"}).status_code for _ in range(65)]
    assert 429 in codes


def test_sync_push_pull_and_last_write_wins(client):
    t = register(client)
    rows = [{"table": "modules", "id": "m1", "updated_at": 100, "data": {"name": "OOP"}},
            {"table": "users", "id": "u1", "updated_at": 1, "data": {}}]
    r = client.post("/sync/push", json={"rows": rows}, headers=auth(t)).json()
    assert r["accepted"] == 1 and r["rejected_tables"] == ["users"]
    older = client.post("/sync/push", json={"rows": [{"table": "modules", "id": "m1", "updated_at": 50, "data": {"name": "old"}}]}, headers=auth(t)).json()
    assert older["ignored_older"] == 1
    pulled = client.get("/sync/pull?since=0", headers=auth(t)).json()
    assert pulled["rows"][0]["data"]["name"] == "OOP"
    assert client.get(f"/sync/pull?since={pulled['server_seq']}", headers=auth(t)).json()["rows"] == []


def test_sync_is_private_per_user(client):
    a = register(client, "a@example.com")
    b = register(client, "b@example.com")
    client.post("/sync/push", json={"rows": [{"table": "modules", "id": "m1", "updated_at": 1, "data": {"secret": 1}}]}, headers=auth(a))
    assert client.get("/sync/pull", headers=auth(b)).json()["rows"] == []


def test_file_upload_validates_and_isolates(client):
    a = register(client, "a@example.com")
    b = register(client, "b@example.com")
    ok = client.post("/files", files={"file": ("notes.pdf", b"%PDF-1.7 content", "application/pdf")}, headers=auth(a))
    assert ok.status_code == 201 and ok.json()["mime_type"] == "application/pdf"
    fid = ok.json()["id"]
    exe = client.post("/files", files={"file": ("notes.pdf", b"MZ\x90\x00\x03\x00binary", "application/pdf")}, headers=auth(a))
    assert exe.status_code == 415  # a renamed executable is refused
    assert client.get(f"/files/{fid}", headers=auth(b)).status_code == 404  # no cross-user access
    assert client.get(f"/files/{fid}", headers=auth(a)).content == b"%PDF-1.7 content"
    dup = client.post("/files", files={"file": ("again.pdf", b"%PDF-1.7 content", "application/pdf")}, headers=auth(a))
    assert dup.json()["id"] == fid


def test_account_deletion_removes_everything(client):
    t = register(client)
    client.post("/sync/push", json={"rows": [{"table": "modules", "id": "m1", "updated_at": 1, "data": {}}]}, headers=auth(t))
    client.post("/files", files={"file": ("n.txt", b"hello notes", "text/plain")}, headers=auth(t))
    assert client.delete("/auth/me", headers=auth(t)).status_code == 204
    assert client.get("/auth/me", headers=auth(t)).status_code == 401
    from app.db import SessionLocal, StoredFile, SyncRecord
    with SessionLocal() as db:
        assert db.query(SyncRecord).count() == 0 and db.query(StoredFile).count() == 0


def test_leaderboard_is_opt_in_and_friends_only(client):
    a = register(client, "a@example.com", "Ann")
    b = register(client, "b@example.com", "Ben")
    register(client, "c@example.com", "Cat")
    assert client.get("/social/leaderboard", headers=auth(a)).status_code == 403
    code_b = client.get("/auth/me", headers=auth(b)).json()["friend_code"]
    assert client.post("/social/friends", json={"friend_code": code_b}, headers=auth(a)).status_code == 201
    for t in (a, b):
        client.patch("/auth/me", json={"leaderboard_opt_in": True}, headers=auth(t))
    from app.routers.social import this_week
    client.put("/social/xp", json={"week": this_week(), "xp": 120}, headers=auth(b))
    board = client.get("/social/leaderboard", headers=auth(a)).json()
    assert [e["display_name"] for e in board] == ["Ben", "Ann"]


def test_code_run_off_without_sandbox(client):
    t = register(client)
    r = client.post("/code/run", json={"language": "Python", "code": "print(1)"}, headers=auth(t))
    assert r.status_code == 503
