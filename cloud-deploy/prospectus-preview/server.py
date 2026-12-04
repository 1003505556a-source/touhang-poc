"""Loopback-only preview for the supplied Ninghai financial statements."""

import json
import logging
import re
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import quote, urlsplit

from extract import PERIODS, TABLES, WORK, extract, page_version, pages_for, version
from word import DOCX_TYPE, render


STATIC = Path(__file__).parent / "static"
HOSTS = {"localhost:5140", "127.0.0.1:5140"}
PAGES = {period: {page for table in TABLES for page in pages_for(table, period)} for period in PERIODS}
log = logging.getLogger(__name__)
lock = threading.Lock()
current = {"state": "idle", "done": 0, "total": sum(map(len, PAGES.values()))}


def run(revision, page_revision):
    def progress(done, total):
        with lock:
            current.update(done=done, total=total)

    try:
        extract(revision, page_revision, progress)
    except Exception:
        log.exception("Statement extraction failed")
        with lock:
            current.update(state="error", message="主报表解析失败。请确认本地底稿可读取后重试。")
    else:
        with lock:
            current.update(state="ready")


class Handler(BaseHTTPRequestHandler):
    def reply(self, status, content, content_type, disposition=None):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(content)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Security-Policy", "default-src 'self'; img-src 'self'; style-src 'self'; frame-ancestors 'none'")
        if disposition:
            self.send_header("Content-Disposition", disposition)
        self.end_headers()
        self.wfile.write(content)

    def json(self, content, status=200):
        self.reply(status, json.dumps(content, ensure_ascii=False).encode("utf-8"), "application/json; charset=utf-8")

    def allowed(self, write=False):
        host = self.headers.get("Host")
        if host not in HOSTS or (write and self.headers.get("Origin") not in
                                {None, f"http://{host}"}):
            self.json({"message": "请从本机预览地址访问。"}, 403)
            return False
        return True

    def do_GET(self):
        path = urlsplit(self.path).path
        if path == "/health":
            self.json({"status": "ok"})
            return
        if not self.allowed():
            return
        try:
            if path in {"/", "/app.css", "/app.js"}:
                file, mime = {
                    "/": ("index.html", "text/html"), "/app.css": ("app.css", "text/css"),
                    "/app.js": ("app.js", "text/javascript"),
                }[path]
                self.reply(200, (STATIC / file).read_bytes(), mime + "; charset=utf-8")
                return
            page_revision = page_version()
            revision = version(page_revision)
            snapshot = WORK / revision / "result.json"
            if path == "/api/state":
                with lock:
                    state = dict(current)
                if snapshot.exists() and state["state"] != "running":
                    state.update(state="ready", done=state["total"],
                                 result=json.loads(snapshot.read_text(encoding="utf-8")))
                elif state["state"] == "ready":
                    state.update(state="idle", done=0)
                self.json(state)
                return
            match = re.fullmatch(r"/api/page/(2023|2024|2025h1)/(\d{1,2})", path)
            if match:
                period, page = match[1], int(match[2])
                if page in PAGES[period]:
                    image = WORK / page_revision / f"{period}-{page}.png"
                    if image.exists():
                        self.reply(200, image.read_bytes(), "image/png")
                        return
            self.json({"message": "未找到该原文页面。"}, 404)
        except FileNotFoundError:
            self.json({"message": "请检查本地底稿目录是否完整。"}, 503)

    def do_POST(self):
        if not self.allowed(write=True):
            return
        path = urlsplit(self.path).path
        try:
            page_revision = page_version()
            revision = version(page_revision)
            if path == "/api/extract":
                with lock:
                    if current["state"] != "running":
                        current.update(state="running", done=0, message="")
                        threading.Thread(target=run, args=(revision, page_revision), daemon=True).start()
                    response = dict(current)
                self.json(response, 202)
                return
            if path == "/api/export":
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= 16384:
                    raise ValueError("复核数据大小无效。")
                request = json.loads(self.rfile.read(length))
                if not isinstance(request, dict) or revision != request.get("version"):
                    raise ValueError("底稿已更新，请刷新页面重新复核。")
                result = json.loads((WORK / revision / "result.json").read_text(encoding="utf-8"))
                document = render(result, request.get("reviews"))
                filename = quote("宁海城投募集说明书-第六章复核稿.docx")
                self.reply(200, document, DOCX_TYPE, f"attachment; filename*=UTF-8''{filename}")
                return
            self.json({"message": "接口不存在。"}, 404)
        except (ValueError, TypeError) as error:
            self.json({"message": str(error)}, 400)
        except FileNotFoundError:
            self.json({"message": "请检查底稿和模板，并先提取报表。"}, 503)
        except Exception:
            log.exception("Preview request failed")
            self.json({"message": "生成失败，请检查模板后重试。"}, 500)


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    ThreadingHTTPServer(("0.0.0.0", 8000), Handler).serve_forever()
