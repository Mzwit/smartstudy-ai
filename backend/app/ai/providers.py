"""LLM adapters behind one interface. Keys stay on the server; the app never sees them."""
from typing import Protocol

import asyncio
import logging
import time

import httpx

from ..config import Settings

log = logging.getLogger("smartstudy.ai")


async def _post_with_retry(client: httpx.AsyncClient, url: str, **kw) -> httpx.Response:
    """Free tiers allow only a few requests a minute: wait and retry once on 429."""
    r = await client.post(url, **kw)
    if r.status_code == 429:
        wait = min(float(r.headers.get("retry-after", "8") or 8), 20)
        await asyncio.sleep(wait)
        r = await client.post(url, **kw)
    return r


class ProviderError(Exception):
    pass


class AIProvider(Protocol):
    name: str

    async def complete_json(self, system: str, user: str) -> tuple[str, int]:
        """Return (JSON text, tokens used)."""


GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta"


def pick_gemini_model(models: list[dict], prefer_lite: bool = False) -> str | None:
    """Newest general-purpose Flash model that can generateContent (skips image, audio, live, TTS).
    prefer_lite picks Flash-Lite, the quickest model, when one is available."""
    skip = ("image", "tts", "audio", "live", "embedding", "thinking", "exp", "learnlm", "robotics", "computer")
    names = [m["name"].removeprefix("models/") for m in models
             if "generateContent" in m.get("supportedGenerationMethods", [])
             and "flash" in m.get("name", "") and not any(x in m["name"] for x in skip)]
    if not names:
        return None

    def rank(n: str):
        import re
        version = [int(x) for x in re.findall(r"\d+", n.split("flash")[0])] or [0]
        lite = "lite" in n
        return (lite == prefer_lite, version, "preview" not in n, "latest" in n)
    return max(names, key=rank)


class GeminiProvider:
    """Tuned for speed: one kept-alive connection, model found at startup, minimal thinking."""
    name = "gemini"
    # Thinking adds seconds to every answer. Older Flash and Flash-Lite accept "minimal";
    # the newest Flash only goes down to "low". We try in this order and remember what worked.
    THINKING_LEVELS = ("minimal", "low", None)

    def __init__(self, s: Settings):
        if not s.gemini_api_key:
            raise ProviderError("GEMINI_API_KEY is not set")
        self.key, self.timeout = s.gemini_api_key, s.ai_timeout_seconds
        self.prefer_lite = s.gemini_model == "auto-lite"
        self.model: str | None = None if s.gemini_model in ("", "auto", "auto-lite") else s.gemini_model
        self.max_output_tokens = s.ai_max_output_tokens
        self._level_index = 0
        self._client: httpx.AsyncClient | None = None

    @property
    def client(self) -> httpx.AsyncClient:
        if self._client is None or self._client.is_closed:
            self._client = httpx.AsyncClient(
                timeout=httpx.Timeout(self.timeout, connect=10),
                limits=httpx.Limits(max_keepalive_connections=5, keepalive_expiry=300),
                headers={"x-goog-api-key": self.key})
        return self._client

    async def aclose(self) -> None:
        if self._client is not None:
            await self._client.aclose()

    async def warm_up(self) -> None:
        """Pick the model and open the connection before the first student asks anything."""
        try:
            await self._resolve_model()
        except Exception as e:  # never block startup on the AI service
            log.warning("Gemini warm-up failed: %s", e)

    async def _resolve_model(self) -> str:
        if self.model:
            return self.model
        r = await self.client.get(f"{GEMINI_BASE}/models", params={"pageSize": 200})
        if r.status_code != 200:
            raise ProviderError(f"Gemini model list returned {r.status_code}")
        model = pick_gemini_model(r.json().get("models", []), prefer_lite=self.prefer_lite)
        if not model:
            raise ProviderError("No Gemini Flash model is available for this key")
        log.info("Using Gemini model %s", model)
        self.model = model
        return model

    def _body(self, system: str, user: str) -> dict:
        config: dict = {"responseMimeType": "application/json", "temperature": 0.2,
                        "maxOutputTokens": self.max_output_tokens}
        level = self.THINKING_LEVELS[self._level_index]
        if level:
            config["thinkingConfig"] = {"thinkingLevel": level}
        return {"systemInstruction": {"parts": [{"text": system}]},
                "contents": [{"role": "user", "parts": [{"text": user}]}],
                "generationConfig": config}

    async def _generate(self, system: str, user: str) -> httpx.Response:
        model = await self._resolve_model()
        url = f"{GEMINI_BASE}/models/{model}:generateContent"
        r = await _post_with_retry(self.client, url, json=self._body(system, user))
        # A thinking level this model does not support: step down and remember for next time.
        while r.status_code == 400 and "think" in r.text.lower() and self._level_index < len(self.THINKING_LEVELS) - 1:
            self._level_index += 1
            log.info("Gemini thinking level now %s", self.THINKING_LEVELS[self._level_index])
            r = await _post_with_retry(self.client, url, json=self._body(system, user))
        return r

    async def complete_json(self, system: str, user: str) -> tuple[str, int]:
        started = time.monotonic()
        r = await self._generate(system, user)
        if r.status_code == 404 and self.model:
            # The model was retired: discover a current one and try again.
            self.model, self._level_index = None, 0
            r = await self._generate(system, user)
        if r.status_code != 200:
            raise ProviderError(f"Gemini returned {r.status_code}")
        data = r.json()
        try:
            text = "".join(p.get("text", "") for p in data["candidates"][0]["content"]["parts"]
                           if not p.get("thought"))
        except (KeyError, IndexError) as e:
            raise ProviderError("Gemini returned no text") from e
        if not text:
            raise ProviderError("Gemini returned no text")
        log.info("Gemini %s answered in %.1fs", self.model, time.monotonic() - started)
        return text, int(data.get("usageMetadata", {}).get("totalTokenCount", 0))


class OpenAICompatibleProvider:
    """Groq and OpenRouter both speak the OpenAI chat-completions format."""

    def __init__(self, name: str, base_url: str, key: str | None, model: str, timeout: float):
        if not key:
            raise ProviderError(f"{name.upper()}_API_KEY is not set")
        self.name, self.base_url, self.key, self.model, self.timeout = name, base_url, key, model, timeout

    async def complete_json(self, system: str, user: str) -> tuple[str, int]:
        body = {"model": self.model, "temperature": 0.2, "response_format": {"type": "json_object"},
                "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}]}
        async with httpx.AsyncClient(timeout=self.timeout) as c:
            r = await _post_with_retry(c, f"{self.base_url}/chat/completions", json=body, headers={"Authorization": f"Bearer {self.key}"})
        if r.status_code != 200:
            raise ProviderError(f"{self.name} returned {r.status_code}")
        data = r.json()
        try:
            return data["choices"][0]["message"]["content"], int(data.get("usage", {}).get("total_tokens", 0))
        except (KeyError, IndexError) as e:
            raise ProviderError(f"{self.name} returned no text") from e


class OllamaProvider:
    name = "ollama"

    def __init__(self, s: Settings):
        self.url, self.model, self.timeout = s.ollama_url.rstrip("/"), s.ollama_model, s.ai_timeout_seconds

    async def complete_json(self, system: str, user: str) -> tuple[str, int]:
        body = {"model": self.model, "stream": False, "format": "json", "options": {"temperature": 0.2},
                "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}]}
        async with httpx.AsyncClient(timeout=self.timeout) as c:
            r = await c.post(f"{self.url}/api/chat", json=body)
        if r.status_code != 200:
            raise ProviderError(f"Ollama returned {r.status_code}")
        data = r.json()
        return data.get("message", {}).get("content", ""), int(data.get("eval_count", 0)) + int(data.get("prompt_eval_count", 0))


def build_provider(s: Settings) -> AIProvider | None:
    """None means rules only."""
    match s.ai_provider.lower():
        case "gemini":
            try:
                return GeminiProvider(s)
            except ProviderError as e:
                log.warning("%s: using rules only until it is set", e)
                return None
        case "groq":
            return OpenAICompatibleProvider("groq", "https://api.groq.com/openai/v1", s.groq_api_key, s.groq_model, s.ai_timeout_seconds)
        case "openrouter":
            return OpenAICompatibleProvider("openrouter", "https://openrouter.ai/api/v1", s.openrouter_api_key, s.openrouter_model, s.ai_timeout_seconds)
        case "ollama":
            return OllamaProvider(s)
        case _:
            return None
