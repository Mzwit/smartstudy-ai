"""In-memory sliding-window rate limiter. Enough for one instance; use Redis if you run several."""
import time
from collections import defaultdict, deque
from threading import Lock

from fastapi import Depends, HTTPException, Request, status

from .config import get_settings
from .db import User
from .security import current_user


class SlidingWindow:
    def __init__(self) -> None:
        self._hits: dict[str, deque[float]] = defaultdict(deque)
        self._lock = Lock()

    def allow(self, key: str, limit: int, window_seconds: float = 60.0) -> bool:
        now = time.monotonic()
        with self._lock:
            q = self._hits[key]
            while q and now - q[0] > window_seconds:
                q.popleft()
            if len(q) >= limit:
                return False
            q.append(now)
            return True

    def reset(self) -> None:
        with self._lock:
            self._hits.clear()


limiter = SlidingWindow()


def limit_by_ip(request: Request) -> None:
    ip = request.client.host if request.client else "unknown"
    if not limiter.allow(f"ip:{request.url.path}:{ip}", get_settings().rate_limit_per_minute):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, "Too many requests, try again in a minute")


def limit_ai(user: User = Depends(current_user)) -> User:
    if not limiter.allow(f"ai:{user.id}", get_settings().ai_rate_limit_per_minute):
        raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, "Too many AI requests, try again in a minute")
    return user
