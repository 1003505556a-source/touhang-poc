import hashlib
import zipfile
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest

from fund_agent.domain import DocumentPage, ParsedDocument
from fund_agent.parsers import DocumentParseError, PDFParser


class StubWordParser(PDFParser):
    def _convert_word_to_pdf(self, path: Path, directory: Path) -> Path:
        converted = directory / "converted.pdf"
        converted.write_bytes(b"%PDF-stub")
        return converted

    def _parse_pdf(
        self, path: Path, original_name=None, enrich_vision: bool = True,
    ) -> ParsedDocument:
        return ParsedDocument(
            path=path,
            original_name=original_name or path.name,
            page_count=2,
            pages=[
                DocumentPage(1, "营业收入 100 万元", "text"),
                DocumentPage(
                    2,
                    "【视觉图表】收入同比增长" if enrich_vision else "收入同比增长",
                    "text+vision" if enrich_vision else "text",
                ),
            ],
            sha256="converted-hash",
            size_bytes=path.stat().st_size,
            warnings=["已执行视觉增强"],
        )


def settings():
    return SimpleNamespace(max_upload_bytes=100 * 1024 * 1024)


class WordParserTest(unittest.TestCase):
    def test_docx_conversion_preserves_original_metadata_and_pages(self):
        with TemporaryDirectory() as tmp:
            document = Path(tmp) / "年度财报.docx"
            with zipfile.ZipFile(document, "w") as archive:
                archive.writestr("word/document.xml", "<w:document/>")
            original_bytes = document.read_bytes()

            parsed = StubWordParser(settings()).parse(document, document.name)

        self.assertEqual(document, parsed.path)
        self.assertEqual("年度财报.docx", parsed.original_name)
        self.assertEqual(hashlib.sha256(original_bytes).hexdigest(), parsed.sha256)
        self.assertEqual(len(original_bytes), parsed.size_bytes)
        self.assertEqual(2, parsed.page_count)
        self.assertEqual("word:text", parsed.pages[0].source)
        self.assertEqual("word:text+vision", parsed.pages[1].source)
        self.assertTrue(any("Word 已转换为 PDF" in item for item in parsed.warnings))

    def test_rejects_fake_docx_before_conversion(self):
        with TemporaryDirectory() as tmp:
            document = Path(tmp) / "fake.docx"
            document.write_bytes(b"not-a-docx")

            with self.assertRaisesRegex(DocumentParseError, "不是有效的 DOCX"):
                StubWordParser(settings()).parse(document, document.name)

    def test_classification_parse_does_not_enable_vision(self):
        with TemporaryDirectory() as tmp:
            document = Path(tmp) / "普通文档.docx"
            with zipfile.ZipFile(document, "w") as archive:
                archive.writestr("word/document.xml", "<w:document/>")

            parsed = StubWordParser(settings()).parse_for_classification(
                document, document.name,
            )

        self.assertEqual("word:text", parsed.pages[1].source)
        self.assertFalse(any("多模态视觉" in item for item in parsed.warnings))

    def test_rejects_docx_with_excessive_uncompressed_size(self):
        with TemporaryDirectory() as tmp:
            document = Path(tmp) / "zip-bomb.docx"
            with zipfile.ZipFile(document, "w", compression=zipfile.ZIP_DEFLATED) as archive:
                archive.writestr("word/document.xml", b"0" * (2 * 1024 * 1024))
            parser = StubWordParser(settings())
            parser.MAX_DOCX_UNCOMPRESSED_BYTES = 1024 * 1024

            with self.assertRaisesRegex(DocumentParseError, "解压后内容过大"):
                parser.parse(document, document.name)


if __name__ == "__main__":
    unittest.main()
