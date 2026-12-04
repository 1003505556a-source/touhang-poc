from __future__ import annotations

import cgi
import json
import mimetypes
import re
import shutil
import tempfile
import uuid
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Dict, Optional
from urllib.parse import parse_qs, quote, urlparse

from .agent import FinancialReportAgent, NotFinancialReportError
from .config import Settings
from .deepseek import DeepSeekError
from .model_gateway import ModelGatewayClient, ModelGatewayError
from .parsers import DocumentParseError, PDFParser
from .pdf_report import FinancialReportPdfBuilder
from .prompt_management import PromptManager
from .storage import Storage
from .skill_management import SkillManager


class Application:
    def __init__(self, settings: Settings):
        self.settings = settings
        settings.ensure_directories()
        self.storage = Storage(settings.database_path)
        self.skill_manager = SkillManager(settings.skill_dir)
        self.prompt_manager = PromptManager(settings.prompt_dir)
        self.model_gateway = ModelGatewayClient(settings)
        self.agent = FinancialReportAgent(
            settings,
            self.storage,
            prompt_manager=self.prompt_manager,
            model_gateway=self.model_gateway,
        )
        self.pdf_builder = FinancialReportPdfBuilder()


class AgentHTTPServer(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, address: tuple, handler: type, app: Application):
        super().__init__(address, handler)
        self.app = app


class RequestHandler(BaseHTTPRequestHandler):
    server_version = "IndustrialFundAgent/0.1"

    @property
    def app(self) -> Application:
        return self.server.app  # type: ignore[attr-defined]

    def log_message(self, format: str, *args: Any) -> None:
        # Keep request logging concise and never include request bodies or API keys.
        super().log_message(format, *args)

    def do_OPTIONS(self) -> None:
        self.send_response(HTTPStatus.NO_CONTENT)
        self.send_header("Allow", "GET, POST, PUT, DELETE, OPTIONS")
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path
        try:
            if path == "/api/health":
                self._json(
                    {
                        "status": "ok",
                        "model": self.app.settings.default_chat_model,
                        "available_models": self.app.model_gateway.available_models(),
                        "api_key_configured": bool(self.app.model_gateway.available_models()),
                        "max_upload_mb": self.app.settings.max_upload_bytes // 1024 // 1024,
                        "max_pdf_pages": self.app.settings.max_pdf_pages,
                        "max_dimension_pages": self.app.settings.max_dimension_pages,
                        "max_dimension_chars": self.app.settings.max_dimension_chars,
                        "dimension_skill_count": len(self.app.agent.skill.dimension_skills),
                        "dimension_skills": self.app.agent.skill.dimension_skill_metadata(),
                    }
                )
                return
            if path == "/api/dimensions":
                self._json(
                    {
                        "skills": self.app.agent.skill.dimension_skill_metadata(),
                        "dimensions": self.app.agent.skill.dimensions,
                    }
                )
                return
            if path == "/api/admin/financial-report-skills":
                self._json({"items": self.app.skill_manager.list()})
                return
            if path == "/api/admin/financial-report-prompts":
                self._json({"items": self.app.prompt_manager.list()})
                return
            prompt_match = re.fullmatch(
                r"/api/admin/financial-report-prompts/([a-z0-9-]+)", path
            )
            if prompt_match:
                self._json(self.app.prompt_manager.get(prompt_match.group(1)))
                return
            skill_match = re.fullmatch(
                r"/api/admin/financial-report-skills/(financial-report-[a-z0-9-]+)", path
            )
            if skill_match:
                self._json(self.app.skill_manager.get(skill_match.group(1)))
                return
            if path == "/api/conversations":
                query = parse_qs(parsed.query).get("q", [""])[0]
                self._json({"items": self.app.storage.list_conversations(query)})
                return
            if path == "/api/uploads/latest":
                conversation_id = parse_qs(parsed.query).get("conversation_id", [""])[0]
                if not re.fullmatch(r"ruoyi-\d+", conversation_id):
                    raise ValueError("缺少有效的会话 ID。")
                self._json(self.app.storage.latest_financial_upload(conversation_id) or {})
                return
            if path == "/api/documents/latest":
                conversation_id = parse_qs(parsed.query).get("conversation_id", [""])[0]
                if not re.fullmatch(r"ruoyi-\d+", conversation_id):
                    raise ValueError("缺少有效的会话 ID。")
                upload = self.app.storage.latest_upload(conversation_id)
                self._json(self._public_upload(upload) if upload else {})
                return
            context_match = re.fullmatch(r"/api/documents/([a-f0-9]{32})/context", path)
            if context_match:
                question = parse_qs(parsed.query).get("q", [""])[0]
                self._json(self.app.agent.document_context(context_match.group(1), question))
                return
            document_match = re.fullmatch(r"/api/documents/([a-f0-9]{32})", path)
            if document_match:
                upload = self.app.storage.get_upload(document_match.group(1))
                if not upload:
                    self._error(HTTPStatus.NOT_FOUND, "文档不存在。")
                else:
                    self._json(self._public_upload(upload))
                return
            conversation_match = re.fullmatch(r"/api/conversations/([a-f0-9]{32})", path)
            if conversation_match:
                item = self.app.storage.get_conversation(conversation_match.group(1))
                if not item:
                    self._error(HTTPStatus.NOT_FOUND, "对话不存在。")
                else:
                    self._json(item)
                return
            report_match = re.fullmatch(r"/api/reports/([a-f0-9]{32})/download", path)
            if report_match:
                self._download_report(report_match.group(1))
                return
            report_pdf_match = re.fullmatch(r"/api/reports/([a-f0-9]{32})/download/pdf", path)
            if report_pdf_match:
                self._download_report_pdf(report_pdf_match.group(1))
                return
            self._serve_static(path)
        except Exception as exc:
            self._handle_error(exc)

    def do_POST(self) -> None:
        path = urlparse(self.path).path
        try:
            if path in {"/chat/completions", "/compatible-mode/v1/chat/completions"}:
                payload = self._read_json(max_bytes=80 * 1024 * 1024)
                self._openai_compatible_proxy(payload)
                return
            if path == "/api/conversations":
                payload = self._read_json()
                self._json(self.app.storage.create_conversation(str(payload.get("title") or "新对话")), HTTPStatus.CREATED)
                return
            if path in {"/api/files", "/api/documents"}:
                self._upload_file()
                return
            if path == "/api/prospectus/parse":
                self._parse_prospectus()
                return
            if path == "/api/documents/intent":
                payload = self._read_json()
                upload_id = self._valid_upload_id(payload)
                message = str(payload.get("message") or "").strip()
                if not message:
                    raise ValueError("咨询内容不能为空。")
                self._json(self.app.agent.classify_intent(
                    upload_id,
                    message,
                    str(payload.get("model_name") or "").strip(),
                    str(payload.get("override") or "").strip(),
                ))
                return
            if path == "/api/chat/stream":
                payload = self._read_json()
                message = str(payload.get("message") or "").strip()
                if not message:
                    raise ValueError("消息不能为空。")
                conversation_id = self.app.storage.ensure_conversation(payload.get("conversation_id"))
                self._sse_headers()
                self._sse("meta", {"conversation_id": conversation_id})
                for event in self.app.agent.chat_stream(conversation_id, message):
                    self._sse(event["type"], event)
                return
            if path == "/api/model/chat/stream":
                payload = self._read_json(max_bytes=80 * 1024 * 1024)
                self._model_chat_stream(payload)
                return
            if path == "/api/model/chat":
                payload = self._read_json(max_bytes=80 * 1024 * 1024)
                self._model_chat(payload)
                return
            if path == "/api/analyze/stream":
                payload = self._read_json()
                upload_id = str(payload.get("upload_id") or "")
                if not re.fullmatch(r"[a-f0-9]{32}", upload_id):
                    raise ValueError("缺少有效的上传文件 ID。")
                instruction = str(payload.get("instruction") or "").strip()
                self._sse_headers()
                for event in self.app.agent.analysis_stream(upload_id, instruction):
                    self._sse(event["type"], event)
                return
            if path == "/api/analyze/prepare":
                payload = self._read_json()
                upload_id = self._valid_upload_id(payload)
                instruction = str(payload.get("instruction") or "").strip()
                self._json(self.app.agent.prepare_analysis(upload_id, instruction))
                return
            if path == "/api/analyze/finalize":
                payload = self._read_json(max_bytes=32 * 1024 * 1024)
                upload_id = self._valid_upload_id(payload)
                result = self.app.agent.finalize_analysis(
                    upload_id,
                    str(payload.get("instruction") or "").strip(),
                    str(payload.get("content") or ""),
                    str(payload.get("model") or ""),
                    payload.get("usage") if isinstance(payload.get("usage"), dict) else {},
                    payload.get("metadata") if isinstance(payload.get("metadata"), dict) else {},
                )
                self._json(result, HTTPStatus.CREATED)
                return
            if path == "/api/admin/financial-report-skills":
                payload = self._read_json(max_bytes=4 * 1024 * 1024)
                result, bundle = self.app.skill_manager.create(payload)
                self.app.agent.skill = bundle
                self._json(result, HTTPStatus.CREATED)
                return
            if path == "/api/admin/financial-report-prompts":
                payload = self._read_json(max_bytes=2 * 1024 * 1024)
                self._json(self.app.prompt_manager.create(payload), HTTPStatus.CREATED)
                return
            self._error(HTTPStatus.NOT_FOUND, "接口不存在。")
        except Exception as exc:
            if self.headers_sent_for_sse():
                try:
                    self._sse("error", {"message": self._public_error(exc)})
                except (BrokenPipeError, ConnectionResetError):
                    pass
            else:
                self._handle_error(exc)

    def do_PUT(self) -> None:
        path = urlparse(self.path).path
        try:
            prompt_match = re.fullmatch(
                r"/api/admin/financial-report-prompts/([a-z0-9-]+)", path
            )
            if prompt_match:
                payload = self._read_json(max_bytes=2 * 1024 * 1024)
                self._json(self.app.prompt_manager.update(prompt_match.group(1), payload))
                return
            skill_match = re.fullmatch(
                r"/api/admin/financial-report-skills/(financial-report-[a-z0-9-]+)", path
            )
            if not skill_match:
                self._error(HTTPStatus.NOT_FOUND, "接口不存在。")
                return
            payload = self._read_json(max_bytes=4 * 1024 * 1024)
            result, bundle = self.app.skill_manager.update(skill_match.group(1), payload)
            self.app.agent.skill = bundle
            self._json(result)
        except Exception as exc:
            self._handle_error(exc)

    def do_DELETE(self) -> None:
        path = urlparse(self.path).path
        try:
            document_match = re.fullmatch(r"/api/documents/([a-f0-9]{32})", path)
            if document_match:
                stored_path = self.app.storage.delete_upload(document_match.group(1))
                if not stored_path:
                    self._error(HTTPStatus.NOT_FOUND, "文档不存在。")
                    return
                Path(stored_path).unlink(missing_ok=True)
                self._json({"deleted": document_match.group(1)})
                return
            prompt_match = re.fullmatch(
                r"/api/admin/financial-report-prompts/([a-z0-9-]+)", path
            )
            if prompt_match:
                self.app.prompt_manager.delete(prompt_match.group(1))
                self._json({"deleted": prompt_match.group(1)})
                return
            skill_match = re.fullmatch(
                r"/api/admin/financial-report-skills/(financial-report-[a-z0-9-]+)", path
            )
            if not skill_match:
                self._error(HTTPStatus.NOT_FOUND, "接口不存在。")
                return
            bundle = self.app.skill_manager.delete(skill_match.group(1))
            self.app.agent.skill = bundle
            self._json({"deleted": skill_match.group(1)})
        except Exception as exc:
            self._handle_error(exc)

    def headers_sent_for_sse(self) -> bool:
        return getattr(self, "_is_sse", False)

    def _read_json(self, max_bytes: int = 2 * 1024 * 1024) -> Dict[str, Any]:
        transfer_encoding = self.headers.get("Transfer-Encoding", "")
        if "chunked" in {item.strip().lower() for item in transfer_encoding.split(",")}:
            body = self._read_chunked_body(max_bytes)
        else:
            length = int(self.headers.get("Content-Length", "0") or 0)
            if length <= 0 or length > max_bytes:
                raise ValueError("请求体为空或过大。")
            body = self.rfile.read(length)
        try:
            return json.loads(body.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ValueError("请求 JSON 格式无效。") from exc

    def _model_request(self, payload: Dict[str, Any]) -> tuple:
        model = str(payload.get("model") or self.app.settings.default_chat_model).strip()
        messages = payload.get("messages")
        if not isinstance(messages, list) or not messages:
            raise ValueError("模型请求缺少 messages。")
        normalized = [item for item in messages if isinstance(item, dict)]
        if not normalized:
            raise ValueError("模型请求没有有效消息。")
        thinking = bool(payload.get("thinking", False))
        max_tokens = max(256, min(int(payload.get("max_tokens") or 4096), 16_384))
        temperature = max(0.0, min(float(payload.get("temperature") or 0.2), 2.0))
        return model, normalized, thinking, max_tokens, temperature

    def _model_chat_stream(self, payload: Dict[str, Any]) -> None:
        model, messages, thinking, max_tokens, temperature = self._model_request(payload)
        resolved_model = self.app.model_gateway.resolve(model).model
        self._sse_headers()
        self._sse("meta", {"model": resolved_model})
        usage: Dict[str, Any] = {}
        for event in self.app.model_gateway.stream(
            model, messages, thinking=thinking,
            max_tokens=max_tokens, temperature=temperature,
        ):
            if event["type"] == "usage":
                usage = event.get("usage") or {}
                resolved_model = event.get("model") or resolved_model
            else:
                self._sse(event["type"], event)
        self._sse("done", {"type": "done", "model": resolved_model, "usage": usage})

    def _model_chat(self, payload: Dict[str, Any]) -> None:
        model, messages, thinking, max_tokens, temperature = self._model_request(payload)
        result = self.app.model_gateway.complete(
            model, messages, thinking=thinking,
            max_tokens=max_tokens, temperature=temperature,
        )
        self._json(
            {
                "content": result.content,
                "model": result.model,
                "usage": result.usage,
                "request_id": result.request_id,
            }
        )

    def _openai_compatible_proxy(self, payload: Dict[str, Any]) -> None:
        """Expose a local OpenAI-compatible endpoint for existing Java agents."""
        with self.app.model_gateway.proxy(payload) as upstream:
            content_type = upstream.headers.get("Content-Type", "application/json; charset=utf-8")
            if bool(payload.get("stream")):
                self.send_response(HTTPStatus.OK)
                self.send_header("Content-Type", content_type)
                self.send_header("Cache-Control", "no-cache, no-transform")
                self.send_header("X-Accel-Buffering", "no")
                self.send_header("Connection", "close")
                self.end_headers()
                while True:
                    block = upstream.read(16 * 1024)
                    if not block:
                        break
                    self.wfile.write(block)
                    self.wfile.flush()
                self.close_connection = True
                return
            body = upstream.read()
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

    @staticmethod
    def _valid_upload_id(payload: Dict[str, Any]) -> str:
        upload_id = str(payload.get("upload_id") or "")
        if not re.fullmatch(r"[a-f0-9]{32}", upload_id):
            raise ValueError("缺少有效的上传文件 ID。")
        return upload_id

    def _read_chunked_body(self, max_bytes: int) -> bytes:
        body = bytearray()
        while True:
            size_line = self.rfile.readline(128)
            if not size_line:
                raise ValueError("chunked 请求体不完整。")
            try:
                chunk_size = int(size_line.split(b";", 1)[0].strip(), 16)
            except ValueError as exc:
                raise ValueError("chunked 请求体格式无效。") from exc
            if chunk_size == 0:
                # Consume optional trailer headers and the terminating empty line.
                while True:
                    trailer = self.rfile.readline(8192)
                    if trailer in {b"", b"\r\n", b"\n"}:
                        return bytes(body)
            if chunk_size < 0 or len(body) + chunk_size > max_bytes:
                raise ValueError("请求体为空或过大。")
            chunk = self.rfile.read(chunk_size)
            if len(chunk) != chunk_size or self.rfile.read(2) != b"\r\n":
                raise ValueError("chunked 请求体不完整。")
            body.extend(chunk)

    def _parse_prospectus(self) -> None:
        length = int(self.headers.get("Content-Length", "0"))
        suffix = self.headers.get("X-Document-Suffix", "").lower()
        if suffix not in PDFParser.SUPPORTED_SUFFIXES:
            raise DocumentParseError("材料格式须为 PDF、DOC 或 DOCX。")
        if not 0 < length <= self.app.settings.max_upload_bytes:
            raise DocumentParseError("材料为空或超过解析大小上限。")
        with tempfile.TemporaryDirectory(prefix="prospectus-") as directory:
            target = Path(directory) / f"material{suffix}"
            with target.open("wb") as output:
                remaining = length
                while remaining:
                    chunk = self.rfile.read(min(remaining, 1024 * 1024))
                    if not chunk:
                        raise DocumentParseError("材料传输不完整。")
                    output.write(chunk)
                    remaining -= len(chunk)
            document = PDFParser(self.app.settings).parse_for_classification(target)
            self._json({"pages": [
                {"location": f"第 {page.number} 页", "text": page.text, "method": page.source}
                for page in document.pages if page.text.strip()
            ]})

    def _upload_file(self) -> None:
        content_length = int(self.headers.get("Content-Length", "0") or 0)
        overhead = 2 * 1024 * 1024
        if content_length <= 0 or content_length > self.app.settings.max_upload_bytes + overhead:
            raise DocumentParseError("上传内容为空或超过 100MB 上限。")
        content_type, options = cgi.parse_header(self.headers.get("Content-Type", ""))
        if content_type != "multipart/form-data" or "boundary" not in options:
            raise ValueError("请使用 multipart/form-data 上传文件。")
        form = cgi.FieldStorage(
            fp=self.rfile,
            headers=self.headers,
            environ={
                "REQUEST_METHOD": "POST",
                "CONTENT_TYPE": self.headers.get("Content-Type", ""),
                "CONTENT_LENGTH": str(content_length),
            },
        )
        if "file" not in form:
            raise ValueError("未找到上传文件。")
        field = form["file"]
        if isinstance(field, list):
            field = field[0]
        original_name = Path(field.filename or "upload.pdf").name
        suffix = Path(original_name).suffix.lower()
        if suffix not in {".pdf", ".doc", ".docx"}:
            raise DocumentParseError("AI 财报分析仅支持 PDF、DOC 和 DOCX 文件。")
        conversation_id = self.app.storage.ensure_conversation(form.getfirst("conversation_id"), original_name.rsplit(".", 1)[0])
        target = self.app.settings.upload_dir / f"{uuid.uuid4().hex}{suffix}"
        written = 0
        try:
            with target.open("wb") as output:
                while True:
                    block = field.file.read(1024 * 1024)
                    if not block:
                        break
                    written += len(block)
                    if written > self.app.settings.max_upload_bytes:
                        raise DocumentParseError("文件超过 100MB 上限。")
                    output.write(block)
            result = self.app.agent.ingest(target, original_name, conversation_id)
        except Exception:
            target.unlink(missing_ok=True)
            raise
        self._json(self._public_upload(result), HTTPStatus.CREATED)

    @staticmethod
    def _public_upload(upload: Dict[str, Any]) -> Dict[str, Any]:
        keys = [
            "id", "conversation_id", "original_name", "size_bytes",
            "page_count", "extracted_chars", "is_financial", "confidence",
            "document_type", "reasons", "warnings", "parse_status",
            "metadata", "created_at",
        ]
        return {key: upload[key] for key in keys if key in upload}

    def _download_report(self, report_id: str) -> None:
        report = self.app.storage.get_report(report_id)
        if not report:
            self._error(HTTPStatus.NOT_FOUND, "报告不存在。")
            return
        upload = self.app.storage.get_upload(report["upload_id"])
        base = Path(upload["original_name"]).stem if upload else "financial-report"
        filename = f"{base}-financial-analysis.md"
        body = report["content"].encode("utf-8")
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "text/markdown; charset=utf-8")
        self.send_header("Content-Disposition", f"attachment; filename*=UTF-8''{quote(filename)}")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _download_report_pdf(self, report_id: str) -> None:
        report = self.app.storage.get_report(report_id)
        if not report:
            self._error(HTTPStatus.NOT_FOUND, "报告不存在。")
            return
        upload = self.app.storage.get_upload(report["upload_id"])
        base = Path(upload["original_name"]).stem if upload else "financial-report"
        filename = f"{base}-财务分析报告.pdf"
        body = self.app.pdf_builder.build(report, upload)
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "application/pdf")
        self.send_header("Content-Disposition", f"attachment; filename*=UTF-8''{quote(filename)}")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _serve_static(self, path: str) -> None:
        routes = {
            "/": "index.html",
            "/chat": "index.html",
            "/styles.css": "styles.css",
            "/app.js": "app.js",
        }
        filename = routes.get(path)
        if not filename:
            self._error(HTTPStatus.NOT_FOUND, "页面不存在。")
            return
        file_path = self.app.settings.web_dir / filename
        if not file_path.exists():
            self._error(HTTPStatus.NOT_FOUND, "静态资源不存在。")
            return
        body = file_path.read_bytes()
        content_type = mimetypes.guess_type(filename)[0] or "application/octet-stream"
        if content_type.startswith("text/") or content_type in {"application/javascript"}:
            content_type += "; charset=utf-8"
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", content_type)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _sse_headers(self) -> None:
        self._is_sse = True
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Cache-Control", "no-cache, no-transform")
        self.send_header("X-Accel-Buffering", "no")
        self.end_headers()

    def _sse(self, event: str, data: Dict[str, Any]) -> None:
        payload = json.dumps(data, ensure_ascii=False, separators=(",", ":"))
        self.wfile.write(f"event: {event}\ndata: {payload}\n\n".encode("utf-8"))
        self.wfile.flush()

    def _json(self, data: Any, status: HTTPStatus = HTTPStatus.OK) -> None:
        body = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _error(self, status: HTTPStatus, message: str) -> None:
        self._json({"error": message}, status)

    def _public_error(self, exc: Exception) -> str:
        if isinstance(exc, (
            ValueError, FileNotFoundError, DocumentParseError,
            NotFinancialReportError, DeepSeekError, ModelGatewayError,
        )):
            return str(exc)
        return "服务处理失败，请查看终端日志。"

    def _handle_error(self, exc: Exception) -> None:
        if isinstance(exc, (ValueError, DocumentParseError, NotFinancialReportError)):
            self._error(HTTPStatus.BAD_REQUEST, str(exc))
        elif isinstance(exc, FileNotFoundError):
            self._error(HTTPStatus.NOT_FOUND, str(exc))
        elif isinstance(exc, (DeepSeekError, ModelGatewayError)):
            self._error(HTTPStatus.BAD_GATEWAY, str(exc))
        elif isinstance(exc, (BrokenPipeError, ConnectionResetError)):
            return
        else:
            self.log_error("Unhandled error: %r", exc)
            self._error(HTTPStatus.INTERNAL_SERVER_ERROR, "服务处理失败，请查看终端日志。")


def create_server(settings: Optional[Settings] = None) -> AgentHTTPServer:
    effective = settings or Settings.load()
    app = Application(effective)
    return AgentHTTPServer((effective.host, effective.port), RequestHandler, app)


def serve(settings: Optional[Settings] = None) -> None:
    server = create_server(settings)
    host, port = server.server_address[:2]
    print(f"产业基金智能体已启动：http://{host}:{port}/chat")
    print("按 Ctrl+C 停止服务。")
    try:
        server.serve_forever(poll_interval=0.25)
    except KeyboardInterrupt:
        print("\n正在停止服务…")
    finally:
        server.server_close()
