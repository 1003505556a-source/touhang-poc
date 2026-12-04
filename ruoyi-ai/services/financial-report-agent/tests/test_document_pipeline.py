from __future__ import annotations

import shutil
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace

from fund_agent.agent import FinancialReportAgent
from fund_agent.domain import Classification, DocumentPage, LLMResult, ParsedDocument
from fund_agent.prompt_management import PromptManager
from fund_agent.storage import Storage


PROJECT_ROOT = Path(__file__).resolve().parents[1]


class CountingParser:
    def __init__(self, document: ParsedDocument):
        self.document = document
        self.calls = 0

    def parse(self, path: Path, original_name: str) -> ParsedDocument:
        self.calls += 1
        return self.document


class FakeSkill:
    def classify(self, _document: ParsedDocument) -> Classification:
        return Classification(
            is_financial_report=True,
            confidence=0.96,
            document_type="年度财务报告",
            reasons=["包含资产负债表和利润表"],
            matched_signals=["资产负债表"],
        )


class FakeIntentGateway:
    def __init__(self):
        self.calls = 0

    def complete(self, model, messages, **_kwargs):
        self.calls += 1
        return LLMResult(
            content='{"intent":"FINANCIAL_ANALYSIS","confidence":0.98,"reason":"要求盈利分析"}',
            model=model,
        )


class DocumentPipelineTest(unittest.TestCase):
    def test_upload_parses_once_and_followups_only_read_cache(self) -> None:
        with tempfile.TemporaryDirectory(prefix="document-pipeline-") as tmp:
            root = Path(tmp)
            prompt_root = root / "prompts"
            shutil.copytree(PROJECT_ROOT / "prompts" / "financial-report", prompt_root)
            storage = Storage(root / "agent.db")
            conversation_id = storage.ensure_conversation("ruoyi-123", "测试")
            source = root / "report.pdf"
            source.write_bytes(b"%PDF-test")
            document = ParsedDocument(
                path=source,
                original_name="report.pdf",
                page_count=2,
                pages=[
                    DocumentPage(1, "利润表 营业收入 100 万元", "text+vision"),
                    DocumentPage(2, "资产负债表 负债合计 30 万元", "ocr"),
                ],
                sha256="abc",
                size_bytes=source.stat().st_size,
                warnings=[],
            )
            parser = CountingParser(document)
            gateway = FakeIntentGateway()
            settings = SimpleNamespace(
                vision_model="qwen3.5-27b",
                default_chat_model="qwen3.5-27b",
                skill_dir=root / "skills",
            )
            agent = FinancialReportAgent(
                settings,
                storage,
                client=object(),
                parser=parser,
                skill=FakeSkill(),
                prompt_manager=PromptManager(prompt_root),
                model_gateway=gateway,
            )

            upload = agent.ingest(source, "report.pdf", conversation_id)
            context = agent.document_context(upload["id"], "营业收入是多少")
            intent = agent.classify_intent(
                upload["id"], "分析一下整体盈利能力", "qwen3.5-27b"
            )

            self.assertEqual(1, parser.calls)
            self.assertIn("营业收入", context["context"])
            self.assertEqual("FINANCIAL_REPORT", intent["route"])
            self.assertEqual(1, gateway.calls)
            self.assertEqual("READY", upload["parse_status"])


if __name__ == "__main__":
    unittest.main()
