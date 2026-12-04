from __future__ import annotations

import json
import socket
import urllib.error
import urllib.request
from dataclasses import dataclass
from typing import Any, Dict, Iterator, List

from .config import Settings
from .domain import LLMResult


class ModelGatewayError(RuntimeError):
    pass


@dataclass(frozen=True)
class ModelEndpoint:
    provider: str
    model: str
    api_key: str
    base_url: str
    timeout_seconds: int

    @property
    def endpoint(self) -> str:
        base = self.base_url.rstrip("/")
        return base if base.endswith("/chat/completions") else f"{base}/chat/completions"


class ModelGatewayClient:
    """OpenAI-compatible model gateway shared by RuoYi chat and report analysis."""

    def __init__(self, settings: Settings):
        self.settings = settings

    def available_models(self) -> List[str]:
        models: List[str] = []
        if self.settings.qwen_api_key:
            models.append(self.settings.qwen_model)
        if self.settings.deepseek_api_key:
            models.append(self.settings.deepseek_model)
        return models

    def resolve(self, requested_model: str) -> ModelEndpoint:
        requested = (requested_model or self.settings.default_chat_model).strip()
        normalized = requested.lower()
        if normalized == self.settings.qwen_model.lower() or normalized.startswith("qwen"):
            endpoint = ModelEndpoint(
                # QWEN_MODEL 只作为未指定模型时的默认值；聊天窗口明确选择
                # qwen3.5-27b 等模型后，必须把该名称原样转发给供应商。
                "qwen", requested, self.settings.qwen_api_key,
                self.settings.qwen_base_url, self.settings.qwen_timeout_seconds,
            )
        elif "deepseek" in normalized:
            endpoint = ModelEndpoint(
                # 同理，不能把 deepseek-chat 强制覆盖成 DEEPSEEK_MODEL。
                "deepseek", requested, self.settings.deepseek_api_key,
                self.settings.deepseek_base_url, self.settings.deepseek_timeout_seconds,
            )
        else:
            raise ModelGatewayError(f"Python 模型服务不支持所选模型：{requested}")
        if not endpoint.api_key:
            env_name = "QWEN_API_KEY" if endpoint.provider == "qwen" else "DEEPSEEK_API_KEY"
            raise ModelGatewayError(f"未配置 {env_name}，请先配置 Python 服务环境变量。")
        return endpoint

    def _payload(
        self,
        endpoint: ModelEndpoint,
        messages: List[Dict[str, Any]],
        *,
        stream: bool,
        thinking: bool,
        max_tokens: int,
        temperature: float,
    ) -> Dict[str, Any]:
        payload: Dict[str, Any] = {
            "model": endpoint.model,
            "messages": messages,
            "stream": stream,
            "temperature": temperature,
            "max_tokens": max_tokens,
        }
        if stream:
            payload["stream_options"] = {"include_usage": True}
        if endpoint.provider == "qwen":
            payload["enable_thinking"] = thinking
        else:
            payload["thinking"] = {"type": "enabled" if thinking else "disabled"}
            if thinking:
                payload["reasoning_effort"] = "high"
        return payload

    def _request(self, endpoint: ModelEndpoint, payload: Dict[str, Any]):
        request = urllib.request.Request(
            endpoint.endpoint,
            data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
            headers={
                "Authorization": f"Bearer {endpoint.api_key}",
                "Content-Type": "application/json",
                "Accept": "application/json, text/event-stream",
                "User-Agent": "ruoyi-python-model-gateway/1.0",
            },
            method="POST",
        )
        try:
            return urllib.request.urlopen(request, timeout=endpoint.timeout_seconds)
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", errors="replace")[:1200]
            if exc.code in {401, 403}:
                raise ModelGatewayError(f"{endpoint.provider.upper()} API Key 无效或无访问权限。") from exc
            if exc.code == 402 or "Insufficient Balance" in detail:
                raise ModelGatewayError(f"{endpoint.provider.upper()} 账户余额不足。") from exc
            raise ModelGatewayError(
                f"{endpoint.provider.upper()} API 返回 HTTP {exc.code}：{detail}"
            ) from exc
        except (urllib.error.URLError, socket.timeout, TimeoutError) as exc:
            raise ModelGatewayError(f"无法连接 {endpoint.provider.upper()} API：{exc}") from exc

    def proxy(self, payload: Dict[str, Any]):
        """Forward a standard OpenAI Chat Completions body to the selected provider.

        Keeping tool definitions and tool-call messages untouched allows RuoYi's
        existing Supervisor/Agent workflow to keep working through Python.
        """
        forwarded = dict(payload)
        endpoint = self.resolve(str(forwarded.get("model") or ""))
        forwarded["model"] = endpoint.model
        if endpoint.provider == "qwen":
            forwarded.setdefault("enable_thinking", False)
            forwarded.pop("thinking", None)
        else:
            forwarded.setdefault("thinking", {"type": "disabled"})
            forwarded.pop("enable_thinking", None)
        return self._request(endpoint, forwarded)

    def complete(
        self,
        model: str,
        messages: List[Dict[str, Any]],
        *,
        thinking: bool = False,
        max_tokens: int = 4096,
        temperature: float = 0.2,
    ) -> LLMResult:
        endpoint = self.resolve(model)
        payload = self._payload(
            endpoint, messages, stream=False, thinking=thinking,
            max_tokens=max_tokens, temperature=temperature,
        )
        with self._request(endpoint, payload) as response:
            body = json.loads(response.read().decode("utf-8"))
        try:
            content = body["choices"][0]["message"].get("content") or ""
        except (KeyError, IndexError, TypeError) as exc:
            raise ModelGatewayError("模型 API 返回了无法解析的响应。") from exc
        usage = {
            key: int(value) for key, value in (body.get("usage") or {}).items()
            if isinstance(value, int)
        }
        return LLMResult(
            content=content,
            model=body.get("model", endpoint.model),
            usage=usage,
            request_id=body.get("id"),
        )

    def stream(
        self,
        model: str,
        messages: List[Dict[str, Any]],
        *,
        thinking: bool = False,
        max_tokens: int = 4096,
        temperature: float = 0.2,
    ) -> Iterator[Dict[str, Any]]:
        endpoint = self.resolve(model)
        payload = self._payload(
            endpoint, messages, stream=True, thinking=thinking,
            max_tokens=max_tokens, temperature=temperature,
        )
        with self._request(endpoint, payload) as response:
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
                    reasoning = delta.get("reasoning_content")
                    if reasoning:
                        yield {"type": "reasoning", "content": reasoning}
                    content = delta.get("content")
                    if content:
                        yield {"type": "token", "content": content}
                usage = chunk.get("usage")
                if usage:
                    yield {
                        "type": "usage", "usage": usage,
                        "model": chunk.get("model") or endpoint.model,
                    }
