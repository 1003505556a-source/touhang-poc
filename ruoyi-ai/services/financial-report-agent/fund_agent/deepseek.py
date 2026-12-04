from __future__ import annotations

import json
import socket
import urllib.error
import urllib.request
from typing import Any, Dict, Iterable, Iterator, List

from .config import Settings
from .domain import LLMResult


class DeepSeekError(RuntimeError):
    pass


class DeepSeekClient:
    def __init__(self, settings: Settings):
        self.settings = settings

    @property
    def endpoint(self) -> str:
        return f"{self.settings.deepseek_base_url.rstrip('/')}/chat/completions"

    def _request(self, payload: Dict[str, Any]) -> urllib.response.addinfourl:
        if not self.settings.deepseek_api_key:
            raise DeepSeekError("未配置 DEEPSEEK_API_KEY，请在 .env 中填写后重试。")
        request = urllib.request.Request(
            self.endpoint,
            data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
            headers={
                "Authorization": f"Bearer {self.settings.deepseek_api_key}",
                "Content-Type": "application/json",
                "Accept": "application/json, text/event-stream",
                "User-Agent": "industrial-fund-agent/0.1",
            },
            method="POST",
        )
        try:
            return urllib.request.urlopen(request, timeout=self.settings.deepseek_timeout_seconds)
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", errors="replace")[:1200]
            if exc.code == 402 or "Insufficient Balance" in detail:
                raise DeepSeekError("DeepSeek 账户余额不足，请充值或更换有余额的 API Key 后重试。") from exc
            if exc.code in {401, 403}:
                raise DeepSeekError("DeepSeek API Key 无效或无访问权限，请检查 .env 配置。") from exc
            raise DeepSeekError(f"DeepSeek API 返回 HTTP {exc.code}：{detail}") from exc
        except (urllib.error.URLError, socket.timeout, TimeoutError) as exc:
            raise DeepSeekError(f"无法连接 DeepSeek API：{exc}") from exc

    def complete(
        self,
        messages: List[Dict[str, str]],
        *,
        thinking: bool = False,
        max_tokens: int = 4096,
        temperature: float = 0.2,
    ) -> LLMResult:
        payload: Dict[str, Any] = {
            "model": self.settings.deepseek_model,
            "messages": messages,
            "stream": False,
            "temperature": temperature,
            "max_tokens": max_tokens,
            "thinking": {"type": "enabled" if thinking else "disabled"},
        }
        if thinking:
            payload["reasoning_effort"] = "high"
        with self._request(payload) as response:
            body = json.loads(response.read().decode("utf-8"))
        try:
            message = body["choices"][0]["message"]
            content = message.get("content") or ""
        except (KeyError, IndexError, TypeError) as exc:
            raise DeepSeekError("DeepSeek API 返回了无法解析的响应。") from exc
        usage = {key: int(value) for key, value in (body.get("usage") or {}).items() if isinstance(value, int)}
        return LLMResult(
            content=content,
            model=body.get("model", self.settings.deepseek_model),
            usage=usage,
            request_id=body.get("id"),
        )

    def stream(
        self,
        messages: List[Dict[str, str]],
        *,
        thinking: bool = False,
        max_tokens: int = 4096,
        temperature: float = 0.2,
    ) -> Iterator[Dict[str, Any]]:
        payload: Dict[str, Any] = {
            "model": self.settings.deepseek_model,
            "messages": messages,
            "stream": True,
            "stream_options": {"include_usage": True},
            "temperature": temperature,
            "max_tokens": max_tokens,
            "thinking": {"type": "enabled" if thinking else "disabled"},
        }
        if thinking:
            payload["reasoning_effort"] = "high"
        with self._request(payload) as response:
            for raw_line in response:
                line = raw_line.decode("utf-8", errors="replace").strip()
                if not line.startswith("data:"):
                    continue
                data = line[5:].strip()
                if not data or data == "[DONE]":
                    continue
                try:
                    chunk = json.loads(data)
                except json.JSONDecodeError:
                    continue
                choices = chunk.get("choices") or []
                if choices:
                    delta = choices[0].get("delta") or {}
                    content = delta.get("content")
                    if content:
                        yield {"type": "token", "content": content}
                usage = chunk.get("usage")
                if usage:
                    yield {"type": "usage", "usage": usage, "model": chunk.get("model")}
