from __future__ import annotations

import json
import os
import re
import threading
import uuid
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, List, Optional


class PromptManagementError(ValueError):
    pass


class PromptManager:
    """File-backed registry for financial-report analysis and intent prompts."""

    _ID_PATTERN = re.compile(r"[a-z0-9]+(?:-[a-z0-9]+)*")
    ANALYSIS = "ANALYSIS"
    INTENT_ROUTER = "INTENT_ROUTER"
    _PROMPT_TYPES = {ANALYSIS, INTENT_ROUTER}
    _DEFAULT_INTENT_PROMPT = """你是聊天文档意图路由器。根据用户当前问题和已解析文档摘要，只返回一个 JSON 对象，不要输出 Markdown。

intent 只能是：
- FINANCIAL_ANALYSIS：要求生成财务报表分析、盈利能力/偿债能力/现金流/风险等财务专项分析。
- DOCUMENT_QA：只针对文档内容提问、摘要、查找或解释，不要求财报专业分析。
- GENERAL_CHAT：问题与当前文档无关。
- CLARIFY：表达含糊，无法可靠判断。

返回：{\"intent\":\"...\",\"confidence\":0.0,\"reason\":\"简短理由\"}
不要因为上传了财务类文件就自动选择 FINANCIAL_ANALYSIS；必须以用户本轮表达为准。
"""

    def __init__(self, root: Path):
        self.root = root
        self.index_path = root / "index.json"
        self._lock = threading.RLock()

    def list(self) -> List[Dict[str, Any]]:
        with self._lock:
            index = self._index()
            active = index["active_prompt_ids"]
            return [self._detail(item, active) for item in index["prompts"]]

    def get(self, prompt_id: str) -> Dict[str, Any]:
        with self._lock:
            index = self._index()
            item = self._find(index, prompt_id)
            return self._detail(item, index["active_prompt_ids"])

    def active_content(self, prompt_type: str = ANALYSIS) -> str:
        active = self.active(prompt_type)
        return str(active.get("content") or "") if active else ""

    def active(self, prompt_type: str = ANALYSIS) -> Optional[Dict[str, Any]]:
        with self._lock:
            index = self._index()
            normalized_type = self._valid_type(prompt_type)
            active_id = str(index["active_prompt_ids"].get(normalized_type) or "")
            if not active_id:
                return None
            return self._detail(self._find(index, active_id), index["active_prompt_ids"])

    def create(self, payload: Dict[str, Any]) -> Dict[str, Any]:
        with self._lock:
            index = self._index()
            prompt_id = self._valid_id(payload.get("promptId"))
            if any(item["prompt_id"] == prompt_id for item in index["prompts"]):
                raise PromptManagementError("Prompt 编码已存在。")
            name, description, content = self._normalize(payload)
            prompt_type = self._valid_type(payload.get("promptType") or self.ANALYSIS)
            now = self._now()
            item = {
                "prompt_id": prompt_id,
                "name": name,
                "description": description,
                "prompt_type": prompt_type,
                "file": f"{prompt_id}.md",
                "created_at": now,
                "updated_at": now,
            }
            self._atomic_write_text(self.root / item["file"], content + "\n")
            index["prompts"].append(item)
            if bool(payload.get("enabled")):
                index["active_prompt_ids"][prompt_type] = prompt_id
            self._write_index(index)
            return self._detail(item, index["active_prompt_ids"])

    def update(self, prompt_id: str, payload: Dict[str, Any]) -> Dict[str, Any]:
        with self._lock:
            index = self._index()
            item = self._find(index, prompt_id)
            if payload.get("promptId") not in {None, "", prompt_id}:
                raise PromptManagementError("Prompt 编码不允许在修改时变更。")
            name, description, content = self._normalize(payload)
            prompt_type = self._valid_type(payload.get("promptType") or item.get("prompt_type") or self.ANALYSIS)
            if prompt_type != item.get("prompt_type", self.ANALYSIS):
                raise PromptManagementError("Prompt 类型不允许在修改时变更。")
            enabled = bool(payload.get("enabled"))
            item.update(
                {
                    "name": name,
                    "description": description,
                    "prompt_type": prompt_type,
                    "updated_at": self._now(),
                }
            )
            self._atomic_write_text(self.root / item["file"], content + "\n")
            if enabled:
                index["active_prompt_ids"][prompt_type] = prompt_id
            elif index["active_prompt_ids"].get(prompt_type) == prompt_id:
                index["active_prompt_ids"][prompt_type] = ""
            self._write_index(index)
            return self._detail(item, index["active_prompt_ids"])

    def delete(self, prompt_id: str) -> None:
        with self._lock:
            index = self._index()
            item = self._find(index, prompt_id)
            prompt_type = item.get("prompt_type", self.ANALYSIS)
            same_type = [row for row in index["prompts"] if row.get("prompt_type", self.ANALYSIS) == prompt_type]
            if len(same_type) <= 1:
                raise PromptManagementError("每种类型至少需要保留一条 Prompt。")
            candidate = self.root / str(item["file"])
            if candidate.is_symlink():
                raise PromptManagementError("Prompt 文件不安全，拒绝删除。")
            target = candidate.resolve()
            expected_parent = self.root.resolve()
            if target.parent != expected_parent or not target.is_file():
                raise PromptManagementError("Prompt 文件不安全，拒绝删除。")
            index["prompts"] = [row for row in index["prompts"] if row["prompt_id"] != prompt_id]
            if index["active_prompt_ids"].get(prompt_type) == prompt_id:
                replacement = next(
                    row for row in index["prompts"]
                    if row.get("prompt_type", self.ANALYSIS) == prompt_type
                )
                index["active_prompt_ids"][prompt_type] = replacement["prompt_id"]
            backup = expected_parent / f".{target.name}.deleted-{uuid.uuid4().hex}"
            os.replace(target, backup)
            try:
                self._write_index(index)
            except Exception:
                os.replace(backup, target)
                raise
            backup.unlink()

    def _index(self) -> Dict[str, Any]:
        try:
            value = json.loads(self.index_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            raise PromptManagementError("财报 Prompt 清单无法读取。") from exc
        prompts = value.get("prompts")
        if not isinstance(prompts, list) or not prompts:
            raise PromptManagementError("财报 Prompt 清单为空。")
        legacy_active_present = "active_prompt_id" in value
        legacy_active = str(value.pop("active_prompt_id", "") or "")
        active_ids = value.get("active_prompt_ids")
        if not isinstance(active_ids, dict):
            active_ids = {}
        for item in prompts:
            self._valid_id(item.get("prompt_id"))
            item["prompt_type"] = self._valid_type(item.get("prompt_type") or self.ANALYSIS)
        changed = False
        if not any(item["prompt_type"] == self.INTENT_ROUTER for item in prompts):
            now = self._now()
            intent_item = {
                "prompt_id": "financial-report-intent-router",
                "name": "财报文档意图路由",
                "description": "判断用户需要财报分析、普通文档问答还是一般对话。",
                "prompt_type": self.INTENT_ROUTER,
                "file": "financial-report-intent-router.md",
                "created_at": now,
                "updated_at": now,
            }
            self._atomic_write_text(
                self.root / intent_item["file"], self._DEFAULT_INTENT_PROMPT
            )
            prompts.append(intent_item)
            active_ids[self.INTENT_ROUTER] = intent_item["prompt_id"]
            changed = True
        if legacy_active_present and self.ANALYSIS not in active_ids:
            active_ids[self.ANALYSIS] = legacy_active
            changed = True
        for prompt_type in self._PROMPT_TYPES:
            # 缺少键表示旧索引需要迁移；显式空字符串表示管理员主动停用，必须保留。
            if prompt_type not in active_ids:
                replacement = next(
                    (row for row in prompts if row["prompt_type"] == prompt_type), None
                )
                active_ids[prompt_type] = replacement["prompt_id"] if replacement else ""
                changed = True
            active_id = str(active_ids.get(prompt_type) or "")
            if active_id and not any(
                row["prompt_id"] == active_id and row["prompt_type"] == prompt_type
                for row in prompts
            ):
                raise PromptManagementError(f"{prompt_type} 启用 Prompt 不存在。")
        value["active_prompt_ids"] = active_ids
        if changed:
            self._write_index(value)
        return value

    def _find(self, index: Dict[str, Any], prompt_id: str) -> Dict[str, Any]:
        valid = self._valid_id(prompt_id)
        for item in index["prompts"]:
            if item["prompt_id"] == valid:
                return item
        raise FileNotFoundError("Prompt 不存在。")

    def _detail(self, item: Dict[str, Any], active_ids: Dict[str, str]) -> Dict[str, Any]:
        path = (self.root / str(item["file"])).resolve()
        if path.parent != self.root.resolve() or not path.is_file():
            raise PromptManagementError("Prompt 内容文件不存在或路径不安全。")
        return {
            "promptId": item["prompt_id"],
            "name": item["name"],
            "description": item.get("description") or "",
            "content": path.read_text(encoding="utf-8"),
            "promptType": item.get("prompt_type", self.ANALYSIS),
            "enabled": item["prompt_id"] == active_ids.get(item.get("prompt_type", self.ANALYSIS)),
            "createdAt": item.get("created_at") or "",
            "updatedAt": item.get("updated_at") or "",
        }

    def _normalize(self, payload: Dict[str, Any]) -> tuple[str, str, str]:
        name = str(payload.get("name") or "").strip()
        description = str(payload.get("description") or "").strip()
        content = str(payload.get("content") or "").strip()
        if not name:
            raise PromptManagementError("Prompt 名称不能为空。")
        if not content:
            raise PromptManagementError("Prompt 内容不能为空。")
        if len(name) > 200 or len(description) > 2000 or len(content) > 500_000:
            raise PromptManagementError("Prompt 字段长度超过限制。")
        return name, description, content

    def _valid_id(self, value: Any) -> str:
        prompt_id = str(value or "").strip()
        if not self._ID_PATTERN.fullmatch(prompt_id):
            raise PromptManagementError("Prompt 编码只能包含小写字母、数字和连字符。")
        return prompt_id

    def _valid_type(self, value: Any) -> str:
        prompt_type = str(value or "").strip().upper()
        if prompt_type not in self._PROMPT_TYPES:
            raise PromptManagementError("Prompt 类型只能是 ANALYSIS 或 INTENT_ROUTER。")
        return prompt_type

    def _write_index(self, value: Dict[str, Any]) -> None:
        self._atomic_write_text(
            self.index_path, json.dumps(value, ensure_ascii=False, indent=2) + "\n"
        )

    @staticmethod
    def _atomic_write_text(path: Path, content: str) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        temp = path.with_name(f".{path.name}.{uuid.uuid4().hex}.tmp")
        temp.write_text(content, encoding="utf-8")
        os.replace(temp, path)

    @staticmethod
    def _now() -> str:
        return datetime.now().strftime("%Y-%m-%d %H:%M:%S")
