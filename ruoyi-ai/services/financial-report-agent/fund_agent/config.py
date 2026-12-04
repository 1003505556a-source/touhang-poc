from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path
from typing import Dict


PROJECT_ROOT = Path(__file__).resolve().parents[1]


def _load_dotenv(path: Path) -> Dict[str, str]:
    values: Dict[str, str] = {}
    if not path.exists():
        return values
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip().strip('"').strip("'")
    return values


def _as_bool(value: str) -> bool:
    return value.strip().lower() in {"1", "true", "yes", "on"}


@dataclass(frozen=True)
class Settings:
    project_root: Path
    data_dir: Path
    upload_dir: Path
    database_path: Path
    web_dir: Path
    skill_dir: Path
    prompt_dir: Path
    default_chat_model: str
    qwen_api_key: str
    qwen_base_url: str
    qwen_model: str
    qwen_timeout_seconds: int
    deepseek_api_key: str
    deepseek_base_url: str
    deepseek_model: str
    deepseek_timeout_seconds: int
    host: str
    port: int
    max_upload_bytes: int
    max_pdf_pages: int
    max_analysis_chars: int
    max_analysis_pages: int
    max_dimension_chars: int
    max_dimension_pages: int
    enable_ocr: bool
    ocr_max_pages: int
    enable_vision: bool
    vision_model: str
    vision_max_pages: int
    vision_render_dpi: int
    vision_max_image_bytes: int

    @classmethod
    def load(cls, root: Path = PROJECT_ROOT) -> "Settings":
        file_values = _load_dotenv(root / ".env")

        def value(name: str, default: str) -> str:
            return os.environ.get(name, file_values.get(name, default))

        data_dir = root / "data"
        return cls(
            project_root=root,
            data_dir=data_dir,
            upload_dir=data_dir / "uploads",
            database_path=data_dir / "agent.db",
            web_dir=root / "web",
            skill_dir=root / "skills" / "financial-report-analysis",
            prompt_dir=root / "prompts" / "financial-report",
            default_chat_model=value("DEFAULT_CHAT_MODEL", "qwen3.5-122b-a10b"),
            qwen_api_key=value("QWEN_API_KEY", ""),
            qwen_base_url=value(
                "QWEN_BASE_URL",
                "https://dashscope.aliyuncs.com/compatible-mode/v1",
            ),
            qwen_model=value("QWEN_MODEL", "qwen3.5-122b-a10b"),
            qwen_timeout_seconds=int(value("QWEN_TIMEOUT_SECONDS", "300")),
            deepseek_api_key=value("DEEPSEEK_API_KEY", ""),
            deepseek_base_url=value("DEEPSEEK_BASE_URL", "https://api.deepseek.com"),
            deepseek_model=value("DEEPSEEK_MODEL", "deepseek-v4-flash"),
            deepseek_timeout_seconds=int(value("DEEPSEEK_TIMEOUT_SECONDS", "240")),
            host=value("APP_HOST", "127.0.0.1"),
            port=int(value("APP_PORT", "8000")),
            max_upload_bytes=int(value("MAX_UPLOAD_BYTES", str(100 * 1024 * 1024))),
            max_pdf_pages=int(value("MAX_PDF_PAGES", "300")),
            # 为九个维度 Skill、知识库证据和报告输出预留上下文。中文财报
            # 接近“一字一 token”，证据过长会让模型首个 token 延迟数分钟。
            max_analysis_chars=int(value("MAX_ANALYSIS_CHARS", "45000")),
            max_analysis_pages=int(value("MAX_ANALYSIS_PAGES", "28")),
            # RuoYi 使用分维度并行执行时，每个 Skill 只携带本维度的证据。
            max_dimension_chars=int(value("MAX_DIMENSION_CHARS", "10000")),
            max_dimension_pages=int(value("MAX_DIMENSION_PAGES", "6")),
            enable_ocr=_as_bool(value("ENABLE_OCR", "true")),
            ocr_max_pages=int(value("OCR_MAX_PAGES", "300")),
            enable_vision=_as_bool(value("ENABLE_VISION", "true")),
            vision_model=value("VISION_MODEL", value("QWEN_MODEL", "qwen3.5-122b-a10b")),
            vision_max_pages=int(value("VISION_MAX_PAGES", "10")),
            vision_render_dpi=int(value("VISION_RENDER_DPI", "144")),
            vision_max_image_bytes=int(value("VISION_MAX_IMAGE_BYTES", str(4 * 1024 * 1024))),
        )

    def ensure_directories(self) -> None:
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.upload_dir.mkdir(parents=True, exist_ok=True)
