from __future__ import annotations

import json
import sqlite3
import threading
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional


def _now() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


class Storage:
    def __init__(self, database_path: Path):
        self.database_path = database_path
        self._write_lock = threading.Lock()
        self._initialize()

    def _connect(self) -> sqlite3.Connection:
        connection = sqlite3.connect(str(self.database_path), timeout=30)
        connection.row_factory = sqlite3.Row
        connection.execute("PRAGMA foreign_keys = ON")
        return connection

    def _initialize(self) -> None:
        self.database_path.parent.mkdir(parents=True, exist_ok=True)
        with self._connect() as connection:
            connection.executescript(
                """
                PRAGMA journal_mode = WAL;
                CREATE TABLE IF NOT EXISTS conversations (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );
                CREATE TABLE IF NOT EXISTS messages (
                    id TEXT PRIMARY KEY,
                    conversation_id TEXT NOT NULL,
                    role TEXT NOT NULL,
                    content TEXT NOT NULL,
                    kind TEXT NOT NULL DEFAULT 'chat',
                    metadata_json TEXT NOT NULL DEFAULT '{}',
                    created_at TEXT NOT NULL,
                    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
                );
                CREATE TABLE IF NOT EXISTS uploads (
                    id TEXT PRIMARY KEY,
                    conversation_id TEXT NOT NULL,
                    original_name TEXT NOT NULL,
                    stored_path TEXT NOT NULL,
                    sha256 TEXT NOT NULL,
                    size_bytes INTEGER NOT NULL,
                    page_count INTEGER NOT NULL,
                    extracted_chars INTEGER NOT NULL,
                    is_financial INTEGER NOT NULL,
                    confidence REAL NOT NULL,
                    document_type TEXT NOT NULL,
                    reasons_json TEXT NOT NULL,
                    warnings_json TEXT NOT NULL,
                    parse_status TEXT NOT NULL DEFAULT 'READY',
                    metadata_json TEXT NOT NULL DEFAULT '{}',
                    created_at TEXT NOT NULL,
                    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE
                );
                CREATE TABLE IF NOT EXISTS reports (
                    id TEXT PRIMARY KEY,
                    conversation_id TEXT NOT NULL,
                    upload_id TEXT NOT NULL,
                    content TEXT NOT NULL,
                    metadata_json TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE,
                    FOREIGN KEY (upload_id) REFERENCES uploads(id) ON DELETE CASCADE
                );
                CREATE TABLE IF NOT EXISTS upload_pages (
                    upload_id TEXT NOT NULL,
                    page_number INTEGER NOT NULL,
                    text TEXT NOT NULL,
                    source TEXT NOT NULL,
                    PRIMARY KEY (upload_id, page_number),
                    FOREIGN KEY (upload_id) REFERENCES uploads(id) ON DELETE CASCADE
                );
                CREATE INDEX IF NOT EXISTS idx_messages_conversation ON messages(conversation_id, created_at);
                CREATE INDEX IF NOT EXISTS idx_reports_conversation ON reports(conversation_id, created_at);
                """
            )
            self._ensure_column(
                connection, "uploads", "parse_status",
                "TEXT NOT NULL DEFAULT 'READY'",
            )
            self._ensure_column(
                connection, "uploads", "metadata_json",
                "TEXT NOT NULL DEFAULT '{}'",
            )

    @staticmethod
    def _ensure_column(
        connection: sqlite3.Connection,
        table: str,
        column: str,
        definition: str,
    ) -> None:
        columns = {
            str(row["name"])
            for row in connection.execute(f"PRAGMA table_info({table})").fetchall()
        }
        if column not in columns:
            connection.execute(f"ALTER TABLE {table} ADD COLUMN {column} {definition}")

    def create_conversation(self, title: str = "新对话") -> Dict[str, Any]:
        conversation_id = uuid.uuid4().hex
        timestamp = _now()
        with self._write_lock, self._connect() as connection:
            connection.execute(
                "INSERT INTO conversations(id, title, created_at, updated_at) VALUES (?, ?, ?, ?)",
                (conversation_id, title[:80] or "新对话", timestamp, timestamp),
            )
        return {"id": conversation_id, "title": title[:80] or "新对话", "created_at": timestamp, "updated_at": timestamp}

    def ensure_conversation(self, conversation_id: Optional[str], title: str = "新对话") -> str:
        if conversation_id:
            with self._connect() as connection:
                row = connection.execute("SELECT id FROM conversations WHERE id = ?", (conversation_id,)).fetchone()
            if row:
                return conversation_id
            if conversation_id.startswith("ruoyi-") and conversation_id[6:].isdigit():
                timestamp = _now()
                with self._write_lock, self._connect() as connection:
                    connection.execute(
                        "INSERT OR IGNORE INTO conversations(id, title, created_at, updated_at) VALUES (?, ?, ?, ?)",
                        (conversation_id, title[:80] or "新对话", timestamp, timestamp),
                    )
                return conversation_id
        return self.create_conversation(title)["id"]

    def update_title_if_new(self, conversation_id: str, title: str) -> None:
        clean = " ".join(title.split())[:36]
        if not clean:
            return
        with self._write_lock, self._connect() as connection:
            connection.execute(
                "UPDATE conversations SET title = ?, updated_at = ? WHERE id = ? AND title = '新对话'",
                (clean, _now(), conversation_id),
            )

    def list_conversations(self, query: str = "") -> List[Dict[str, Any]]:
        sql = """
            SELECT c.*, COUNT(m.id) AS message_count
            FROM conversations c LEFT JOIN messages m ON m.conversation_id = c.id
        """
        params: List[Any] = []
        if query:
            sql += " WHERE c.title LIKE ?"
            params.append(f"%{query}%")
        sql += " GROUP BY c.id ORDER BY c.updated_at DESC LIMIT 100"
        with self._connect() as connection:
            return [dict(row) for row in connection.execute(sql, params).fetchall()]

    def add_message(
        self,
        conversation_id: str,
        role: str,
        content: str,
        *,
        kind: str = "chat",
        metadata: Optional[Dict[str, Any]] = None,
    ) -> Dict[str, Any]:
        message_id = uuid.uuid4().hex
        timestamp = _now()
        with self._write_lock, self._connect() as connection:
            connection.execute(
                "INSERT INTO messages VALUES (?, ?, ?, ?, ?, ?, ?)",
                (message_id, conversation_id, role, content, kind, json.dumps(metadata or {}, ensure_ascii=False), timestamp),
            )
            connection.execute("UPDATE conversations SET updated_at = ? WHERE id = ?", (timestamp, conversation_id))
        return {"id": message_id, "role": role, "content": content, "kind": kind, "metadata": metadata or {}, "created_at": timestamp}

    def recent_messages(self, conversation_id: str, limit: int = 20) -> List[Dict[str, str]]:
        with self._connect() as connection:
            rows = connection.execute(
                "SELECT role, content FROM messages WHERE conversation_id = ? ORDER BY created_at DESC LIMIT ?",
                (conversation_id, limit),
            ).fetchall()
        return [{"role": row["role"], "content": row["content"]} for row in reversed(rows) if row["role"] in {"user", "assistant"}]

    def add_upload(self, conversation_id: str, values: Dict[str, Any]) -> Dict[str, Any]:
        upload_id = uuid.uuid4().hex
        timestamp = _now()
        with self._write_lock, self._connect() as connection:
            connection.execute(
                """
                INSERT INTO uploads(
                    id, conversation_id, original_name, stored_path, sha256,
                    size_bytes, page_count, extracted_chars, is_financial,
                    confidence, document_type, reasons_json, warnings_json,
                    parse_status, metadata_json, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    upload_id,
                    conversation_id,
                    values["original_name"],
                    values["stored_path"],
                    values["sha256"],
                    values["size_bytes"],
                    values["page_count"],
                    values["extracted_chars"],
                    int(values["is_financial"]),
                    values["confidence"],
                    values["document_type"],
                    json.dumps(values.get("reasons", []), ensure_ascii=False),
                    json.dumps(values.get("warnings", []), ensure_ascii=False),
                    values.get("parse_status", "READY"),
                    json.dumps(values.get("metadata", {}), ensure_ascii=False),
                    timestamp,
                ),
            )
            connection.execute("UPDATE conversations SET updated_at = ? WHERE id = ?", (timestamp, conversation_id))
        return {"id": upload_id, "conversation_id": conversation_id, "created_at": timestamp, **values}

    def save_upload_pages(self, upload_id: str, pages: List[Any]) -> None:
        rows = [(upload_id, page.number, page.text, page.source) for page in pages]
        with self._write_lock, self._connect() as connection:
            connection.executemany(
                "INSERT OR REPLACE INTO upload_pages(upload_id, page_number, text, source) VALUES (?, ?, ?, ?)",
                rows,
            )

    def get_upload_pages(self, upload_id: str) -> List[Dict[str, Any]]:
        with self._connect() as connection:
            rows = connection.execute(
                "SELECT page_number, text, source FROM upload_pages WHERE upload_id = ? ORDER BY page_number",
                (upload_id,),
            ).fetchall()
        return [dict(row) for row in rows]

    def get_upload(self, upload_id: str) -> Optional[Dict[str, Any]]:
        with self._connect() as connection:
            row = connection.execute("SELECT * FROM uploads WHERE id = ?", (upload_id,)).fetchone()
        if not row:
            return None
        result = dict(row)
        result["is_financial"] = bool(result["is_financial"])
        result["reasons"] = json.loads(result.pop("reasons_json"))
        result["warnings"] = json.loads(result.pop("warnings_json"))
        result["metadata"] = json.loads(result.pop("metadata_json", "{}") or "{}")
        return result

    def latest_upload(self, conversation_id: str) -> Optional[Dict[str, Any]]:
        with self._connect() as connection:
            row = connection.execute(
                "SELECT id FROM uploads WHERE conversation_id = ? ORDER BY created_at DESC LIMIT 1",
                (conversation_id,),
            ).fetchone()
        return self.get_upload(str(row["id"])) if row else None

    def latest_financial_upload(self, conversation_id: str) -> Optional[Dict[str, Any]]:
        with self._connect() as connection:
            row = connection.execute(
                """
                SELECT id FROM uploads
                WHERE conversation_id = ? AND is_financial = 1
                ORDER BY created_at DESC LIMIT 1
                """,
                (conversation_id,),
            ).fetchone()
        if not row:
            return None
        upload = self.get_upload(str(row["id"]))
        if not upload:
            return None
        safe_fields = (
            "id", "conversation_id", "original_name", "size_bytes", "page_count",
            "extracted_chars", "is_financial", "confidence", "document_type",
            "reasons", "warnings", "parse_status", "metadata", "created_at",
        )
        return {key: upload[key] for key in safe_fields}

    def delete_upload(self, upload_id: str) -> Optional[str]:
        upload = self.get_upload(upload_id)
        if not upload:
            return None
        with self._write_lock, self._connect() as connection:
            connection.execute("DELETE FROM uploads WHERE id = ?", (upload_id,))
        return str(upload["stored_path"])

    def save_report(
        self,
        conversation_id: str,
        upload_id: str,
        content: str,
        metadata: Dict[str, Any],
    ) -> Dict[str, Any]:
        report_id = uuid.uuid4().hex
        timestamp = _now()
        with self._write_lock, self._connect() as connection:
            connection.execute(
                "INSERT INTO reports VALUES (?, ?, ?, ?, ?, ?)",
                (report_id, conversation_id, upload_id, content, json.dumps(metadata, ensure_ascii=False), timestamp),
            )
        return {"id": report_id, "conversation_id": conversation_id, "upload_id": upload_id, "content": content, "metadata": metadata, "created_at": timestamp}

    def get_report(self, report_id: str) -> Optional[Dict[str, Any]]:
        with self._connect() as connection:
            row = connection.execute("SELECT * FROM reports WHERE id = ?", (report_id,)).fetchone()
        if not row:
            return None
        result = dict(row)
        result["metadata"] = json.loads(result.pop("metadata_json"))
        return result

    def get_conversation(self, conversation_id: str) -> Optional[Dict[str, Any]]:
        with self._connect() as connection:
            conversation = connection.execute("SELECT * FROM conversations WHERE id = ?", (conversation_id,)).fetchone()
            if not conversation:
                return None
            messages = connection.execute(
                "SELECT * FROM messages WHERE conversation_id = ? ORDER BY created_at", (conversation_id,)
            ).fetchall()
        result = dict(conversation)
        result["messages"] = []
        for row in messages:
            message = dict(row)
            message["metadata"] = json.loads(message.pop("metadata_json"))
            result["messages"].append(message)
        return result
