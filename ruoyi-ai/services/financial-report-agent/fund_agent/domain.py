from __future__ import annotations

from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any, Dict, List, Optional


@dataclass
class DocumentPage:
    number: int
    text: str
    source: str = "text"


@dataclass
class ParsedDocument:
    path: Path
    original_name: str
    page_count: int
    pages: List[DocumentPage]
    sha256: str
    size_bytes: int
    warnings: List[str] = field(default_factory=list)

    @property
    def full_text(self) -> str:
        return "\n\n".join(f"[第{page.number}页]\n{page.text}" for page in self.pages if page.text.strip())

    @property
    def extracted_chars(self) -> int:
        return sum(len(page.text) for page in self.pages)


@dataclass
class Classification:
    is_financial_report: bool
    confidence: float
    document_type: str
    reasons: List[str]
    matched_signals: List[str]
    needs_ocr: bool = False

    def to_dict(self) -> Dict[str, Any]:
        return asdict(self)


@dataclass
class LLMResult:
    content: str
    model: str
    usage: Dict[str, int] = field(default_factory=dict)
    request_id: Optional[str] = None

