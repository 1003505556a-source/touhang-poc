from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest

from fund_agent.domain import DocumentPage, LLMResult
from fund_agent.vision import PDFVisionAnalyzer


class FakeGateway:
    def __init__(self, content: str = "【视觉图表】营业收入同比增长 12%"):
        self.content = content
        self.calls = []

    def complete(self, model, messages, **kwargs):
        self.calls.append((model, messages, kwargs))
        return LLMResult(content=self.content, model=model)


def settings(**overrides):
    values = dict(
        enable_vision=True,
        qwen_api_key="test-key",
        vision_model="qwen-vision-test",
        vision_max_pages=3,
        vision_render_dpi=144,
        vision_max_image_bytes=4 * 1024 * 1024,
    )
    values.update(overrides)
    return SimpleNamespace(**values)


class StubVisionAnalyzer(PDFVisionAnalyzer):
    def _embedded_image_pages(self, path):
        return {3, 4}


class PDFVisionAnalyzerTest(unittest.TestCase):
    def test_prioritizes_sparse_and_chart_pages_and_respects_limit(self):
        analyzer = StubVisionAnalyzer(settings())
        pages = [
            DocumentPage(1, "封面"),
            DocumentPage(2, "本页展示营业收入趋势和同比变化"),
            DocumentPage(3, "普通正文" * 30),
            DocumentPage(4, "另一页普通正文" * 30),
        ]

        self.assertEqual([1, 2, 3], analyzer.select_pages(Path("report.pdf"), pages))

    def test_builds_multimodal_message_with_image_data_url(self):
        gateway = FakeGateway()
        analyzer = PDFVisionAnalyzer(settings(), gateway)
        with TemporaryDirectory() as tmp:
            image = Path(tmp) / "page.jpg"
            image.write_bytes(b"jpeg-content")
            result = analyzer._analyze_page(image, DocumentPage(8, "营业收入 100 万元"))

        self.assertIn("营业收入", result)
        _, messages, options = gateway.calls[0]
        self.assertEqual("image_url", messages[0]["content"][1]["type"])
        self.assertTrue(messages[0]["content"][1]["image_url"]["url"].startswith("data:image/jpeg;base64,"))
        self.assertFalse(options["thinking"])

    def test_skips_vision_when_qwen_key_is_missing(self):
        analyzer = PDFVisionAnalyzer(settings(qwen_api_key=""), FakeGateway())
        pages = [DocumentPage(1, "文本")]
        warnings = []

        result = analyzer.enrich(Path("missing.pdf"), pages, warnings)

        self.assertIs(result, pages)
        self.assertTrue(any("QWEN_API_KEY" in warning for warning in warnings))


if __name__ == "__main__":
    unittest.main()
