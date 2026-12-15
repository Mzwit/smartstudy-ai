"""LLM adapters behind one interface. Keys stay on the server; the app never sees them."""
from typing import Protocol

import asyncio
import logging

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


def pick_gemini_model(models: list[dict]) -> str | None:
    """Newest general-purpose Flash model that can generateContent (skips image, audio, live, TTS)."""
    skip = ("image", "tts", "audio", "live", "embedding", "thinking", "exp", "learnlm", "robotics", "computer")
    names = [m["name"].removeprefix("models/") for m in models
             if "generateContent" in m.get("supportedGenerationMethods", [])
             and "flash" in m.get("name", "") and not any(x in m["name"] for x in skip)]
    if not names:
        return None

    def rank(n: str):
        import re
        version = [int(x) for x in re.findall(r"\d+", n.split("flash")[0])] or [0]
        return (version, "preview" not in n, "lite" not in n, "latest" in n)
    return max(names, key=rank)


class GeminiProvider:
    name = "gemini"

    def __init__(self, s: Settings):
        if not s.gemini_api_key:
            raise ProviderError("GEMINI_API_KEY is not set")
        self.key, self.timeout = s.gemini_api_key, s.ai_timeout_seconds
        self.model: str | None = None if s.gemini_model in ("", "auto") else s.gemini_model

    async def _resolve_model(self, c: httpx.AsyncClient) -> str:
        if self.model:
            return self.model
        r = await c.get(f"{GEMINI_BASE}/models", params={"pageSize": 200}, headers={"x-goog-api-key": self.key})
        if r.status_code != 200:
            raise ProviderError(f"Gemini model list returned {r.status_code}")
        model = pick_gemini_model(r.json().get("models", []))
        if not model:
            raise ProviderError("No Gemini Flash model is available for this key")
        log.info("Using Gemini model %s", model)
        self.model = model
        return model

    async def complete_json(self, system: str, user: str) -> tuple[str, int]:
        body = {
            "systemInstruction": {"parts": [{"text": system}]},
            "contents": [{"role": "user", "parts": [{"text": user}]}],
            "generationConfig": {"responseMimeType": "application/json", "temperature": 0.2},
        }
        async with httpx.AsyncClient(timeout=self.timeout) as c:
            model = await self._resolve_model(c)
            r = await _post_with_retry(c, f"{GEMINI_BASE}/models/{model}:generateContent", json=body, headers={"x-goog-api-key": self.key})
            if r.status_code == 404 and self.model:
                # The configured model was retired: discover a current one and try again.
                self.model = None
                model = await self._resolve_model(c)
                r = await _post_with_retry(c, f"{GEMINI_BASE}/models/{model}:generateContent", json=body, headers={"x-goog-api-key": self.key})
        if r.status_code != 200:
            raise ProviderError(f"Gemini returned {r.status_code}")
        data = r.json()
        try:
            text = data["candidates"][0]["content"]["parts"][0]["text"]
        except (KeyError, IndexError) as e:
            raise ProviderError("Gemini returned no text") from e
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
            return GeminiProvider(s)
        case "groq":
            return OpenAICompatibleProvider("groq", "https://api.groq.com/openai/v1", s.groq_api_key, s.groq_model, s.ai_timeout_seconds)
        case "openrouter":
            return OpenAICompatibleProvider("openrouter", "https://openrouter.ai/api/v1", s.openrouter_api_key, s.openrouter_model, s.ai_timeout_seconds)
        case "ollama":
            return OllamaProvider(s)
        case _:
            return None
