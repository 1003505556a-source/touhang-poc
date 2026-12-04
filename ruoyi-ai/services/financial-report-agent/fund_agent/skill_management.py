from __future__ import annotations

import json
import os
import re
import shutil
import threading
import uuid
from pathlib import Path
from typing import Any, Dict, List, Tuple

from .skill import SkillBundle


class SkillManagementError(ValueError):
    pass


class SkillManager:
    """Manage the file-backed financial-report dimension Skills."""

    _NAME_PATTERN = re.compile(r"financial-report-[a-z0-9]+(?:-[a-z0-9]+)*")

    def __init__(self, orchestrator_root: Path):
        self.orchestrator_root = orchestrator_root
        self.skills_root = orchestrator_root.parent
        self.index_path = orchestrator_root / "references" / "dimension-skills.json"
        self.core_index_path = orchestrator_root / "references" / "core-skills.json"
        self._lock = threading.RLock()

    def list(self) -> List[Dict[str, Any]]:
        with self._lock:
            return [self._detail(name) for name in self._names()]

    def names(self) -> List[str]:
        with self._lock:
            return list(self._names())

    def get(self, name: str) -> Dict[str, Any]:
        with self._lock:
            self._require_managed_name(name)
            return self._detail(name)

    def create(self, payload: Dict[str, Any]) -> Tuple[Dict[str, Any], SkillBundle]:
        with self._lock:
            name = self._valid_name(payload.get("skillName"))
            names = self._names()
            if name in names or self._skill_root(name).exists():
                raise SkillManagementError("Skill 编码已存在。")
            title, purpose, instructions, config, requested_order = self._normalize_payload(
                payload, name, len(names) + 1
            )
            core_count = len(self._core_names())
            insert_at = max(core_count, min(requested_order - 1, len(names)))
            names.insert(insert_at, name)
            target = self._skill_root(name)
            target.mkdir(parents=False, exist_ok=False)
            try:
                (target / "references").mkdir()
                (target / "agents").mkdir()
                self._atomic_write_text(target / "SKILL.md", instructions)
                self._atomic_write_json(target / "references" / "dimension.json", config)
                self._atomic_write_text(
                    target / "agents" / "openai.yaml",
                    self._openai_metadata(name, title, purpose),
                )
                self._write_ordered_bundle(names)
                bundle = SkillBundle.load(self.orchestrator_root)
            except Exception:
                if target.exists() and not target.is_symlink():
                    shutil.rmtree(target)
                raise
            return self._detail(name), bundle

    def update(self, name: str, payload: Dict[str, Any]) -> Tuple[Dict[str, Any], SkillBundle]:
        with self._lock:
            self._require_managed_name(name)
            names = self._names()
            current = self._detail(name)
            merged = dict(payload)
            merged["skillName"] = name
            merged.setdefault("instructions", current["instructions"])
            merged.setdefault("config", current["config"])
            title, purpose, instructions, config, requested_order = self._normalize_payload(
                merged, name, int(current["order"])
            )
            core_names = self._core_names()
            names.remove(name)
            if name in core_names:
                fixed_order = core_names.index(name) + 1
                if requested_order != fixed_order:
                    raise SkillManagementError(f"核心 Skill 执行顺序固定为 {fixed_order}，不允许调整。")
                names.insert(fixed_order - 1, name)
            else:
                insert_at = max(len(core_names), min(requested_order - 1, len(names)))
                names.insert(insert_at, name)
            root = self._skill_root(name)
            self._atomic_write_text(root / "SKILL.md", instructions)
            self._atomic_write_json(root / "references" / "dimension.json", config)
            self._atomic_write_text(
                root / "agents" / "openai.yaml",
                self._openai_metadata(name, title, purpose),
            )
            self._write_ordered_bundle(names)
            bundle = SkillBundle.load(self.orchestrator_root)
            return self._detail(name), bundle

    def delete(self, name: str) -> SkillBundle:
        with self._lock:
            self._require_managed_name(name)
            if name in self._core_names():
                raise SkillManagementError("核心 Skill 不允许删除，只能修改。")
            names = self._names()
            if len(names) <= 1:
                raise SkillManagementError("至少需要保留一个财报分析 Skill。")
            candidate = self._skill_root(name)
            if candidate.is_symlink():
                raise SkillManagementError("Skill 目录不安全，拒绝删除。")
            target = candidate.resolve()
            expected_parent = self.skills_root.resolve()
            if target.parent != expected_parent or not target.is_dir():
                raise SkillManagementError("Skill 目录不安全，拒绝删除。")
            names.remove(name)
            backup = expected_parent / f".{name}.deleted-{uuid.uuid4().hex}"
            os.replace(target, backup)
            try:
                self._write_ordered_bundle(names)
                bundle = SkillBundle.load(self.orchestrator_root)
            except Exception:
                os.replace(backup, target)
                raise
            shutil.rmtree(backup)
            return bundle

    def _names(self) -> List[str]:
        try:
            value = json.loads(self.index_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            raise SkillManagementError("财报 Skill 清单无法读取。") from exc
        if not isinstance(value, list) or not value:
            raise SkillManagementError("财报 Skill 清单为空。")
        names = [self._valid_name(item) for item in value]
        core_names = self._core_names()
        if names[: len(core_names)] != core_names:
            raise SkillManagementError("7 个核心 Skill 必须按需求顺序位于编排清单最前。")
        return names

    def _core_names(self) -> List[str]:
        try:
            value = json.loads(self.core_index_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            raise SkillManagementError("财报核心 Skill 清单无法读取。") from exc
        if not isinstance(value, list) or len(value) != 7:
            raise SkillManagementError("财报核心 Skill 清单必须包含 7 项。")
        names = [self._valid_name(item) for item in value]
        if len(set(names)) != 7:
            raise SkillManagementError("财报核心 Skill 清单存在重复项。")
        return names

    def _detail(self, name: str) -> Dict[str, Any]:
        root = self._skill_root(name)
        config_path = root / "references" / "dimension.json"
        instructions_path = root / "SKILL.md"
        if not config_path.is_file() or not instructions_path.is_file():
            raise SkillManagementError(f"Skill 文件不完整：{name}")
        config = json.loads(config_path.read_text(encoding="utf-8"))
        core = name in self._core_names()
        return {
            "skillName": name,
            "title": str(config.get("title") or ""),
            "order": int(config.get("order") or 0),
            "purpose": str(config.get("purpose") or ""),
            "pageKeywords": list(config.get("page_keywords") or []),
            "instructions": instructions_path.read_text(encoding="utf-8"),
            "config": config,
            "core": core,
            "deletable": not core,
        }

    def _normalize_payload(
        self, payload: Dict[str, Any], name: str, default_order: int
    ) -> Tuple[str, str, str, Dict[str, Any], int]:
        title = str(payload.get("title") or "").strip()
        purpose = str(payload.get("purpose") or "").strip()
        instructions = str(payload.get("instructions") or "").strip()
        if not title:
            raise SkillManagementError("Skill 名称不能为空。")
        if not purpose:
            raise SkillManagementError("Skill 分析目标不能为空。")
        if not instructions:
            raise SkillManagementError("Skill 执行说明不能为空。")
        if not instructions.startswith("---"):
            instructions = (
                "---\n"
                f"name: {name}\n"
                f"description: {json.dumps(purpose, ensure_ascii=False)}\n"
                "---\n\n"
                f"{instructions}"
            )
        try:
            requested_order = int(payload.get("order") or default_order)
        except (TypeError, ValueError) as exc:
            raise SkillManagementError("Skill 排序必须是整数。") from exc
        if requested_order < 1 or requested_order > 100:
            raise SkillManagementError("Skill 排序必须在 1 到 100 之间。")
        raw_config = payload.get("config")
        config = dict(raw_config) if isinstance(raw_config, dict) else {}
        raw_keywords = payload.get("pageKeywords", config.get("page_keywords", []))
        if not isinstance(raw_keywords, list):
            raise SkillManagementError("证据页关键词必须是字符串数组。")
        keywords = list(dict.fromkeys(str(item).strip() for item in raw_keywords if str(item).strip()))
        if not keywords:
            raise SkillManagementError("至少需要配置一个证据页关键词。")
        config.update(
            {
                "skill_name": name,
                "order": requested_order,
                "id": str(config.get("id") or name.removeprefix("financial-report-")),
                "title": title,
                "purpose": purpose,
                "page_keywords": keywords,
            }
        )
        return title, purpose, instructions + "\n", config, requested_order

    def _write_ordered_bundle(self, names: List[str]) -> None:
        core_names = self._core_names()
        optional_names = [name for name in names if name not in core_names]
        if any(name not in names for name in core_names):
            raise SkillManagementError("7 个核心 Skill 不允许缺失。")
        names = core_names + optional_names
        for order, name in enumerate(names, start=1):
            path = self._skill_root(name) / "references" / "dimension.json"
            config = json.loads(path.read_text(encoding="utf-8"))
            config["order"] = order
            config["skill_name"] = name
            self._atomic_write_json(path, config)
        self._atomic_write_json(self.index_path, names)

    def _require_managed_name(self, name: str) -> None:
        valid = self._valid_name(name)
        if valid not in self._names():
            raise FileNotFoundError("Skill 不存在或不属于财报分析编排。")

    def _skill_root(self, name: str) -> Path:
        return self.skills_root / self._valid_name(name)

    def _valid_name(self, value: Any) -> str:
        name = str(value or "").strip()
        if not self._NAME_PATTERN.fullmatch(name) or name == "financial-report-analysis":
            raise SkillManagementError("Skill 编码必须以 financial-report- 开头，并且只能包含小写字母、数字和连字符。")
        return name

    @staticmethod
    def _atomic_write_json(path: Path, value: Any) -> None:
        SkillManager._atomic_write_text(
            path, json.dumps(value, ensure_ascii=False, indent=2) + "\n"
        )

    @staticmethod
    def _atomic_write_text(path: Path, content: str) -> None:
        temp = path.with_name(f".{path.name}.{uuid.uuid4().hex}.tmp")
        temp.write_text(content, encoding="utf-8")
        os.replace(temp, path)

    @staticmethod
    def _openai_metadata(name: str, title: str, purpose: str) -> str:
        display = json.dumps(f"财报{title}", ensure_ascii=False)
        description = json.dumps(purpose[:120], ensure_ascii=False)
        prompt = json.dumps(f"Use ${name} to execute this financial-report analysis dimension.")
        return (
            "interface:\n"
            f"  display_name: {display}\n"
            f"  short_description: {description}\n"
            f"  default_prompt: {prompt}\n"
        )
