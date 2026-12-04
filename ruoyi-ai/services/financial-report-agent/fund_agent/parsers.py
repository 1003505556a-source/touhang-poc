from __future__ import annotations

import hashlib
import os
import re
import shutil
import subprocess
import tempfile
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from threading import BoundedSemaphore
from typing import List, Optional

from .config import Settings
from .domain import DocumentPage, ParsedDocument
from .vision import PDFVisionAnalyzer


_OCR_WORKERS = min(4, os.cpu_count() or 1, max(1, int(os.environ.get("PROSPECTUS_OCR_WORKERS", "4"))))
_OCR_SLOTS = BoundedSemaphore(_OCR_WORKERS)
_OCR_DPI = 160


class DocumentParseError(ValueError):
    pass


class PDFParser:
    """Parse PDF/Word reports and enrich pages with OCR and vision evidence."""

    SUPPORTED_SUFFIXES = {".pdf", ".doc", ".docx"}
    MAX_DOCX_ENTRIES = 5_000
    MAX_DOCX_UNCOMPRESSED_BYTES = 500 * 1024 * 1024
    MAX_DOCX_COMPRESSION_RATIO = 300

    def __init__(self, settings: Settings):
        self.settings = settings
        self.vision = PDFVisionAnalyzer(settings)

    @staticmethod
    def _find_command(name: str) -> Optional[str]:
        configured = os.environ.get(f"{name.upper()}_BIN")
        if configured and Path(configured).is_file():
            return configured
        discovered = shutil.which(name)
        if discovered:
            return discovered
        candidates = [Path("/opt/homebrew/bin") / name, Path("/usr/local/bin") / name]
        runtime_root = Path.home() / ".cache" / "codex-runtimes" / "codex-primary-runtime" / "dependencies"
        if runtime_root.exists():
            candidates.extend(runtime_root.glob(f"native/**/bin/{name}"))
            candidates.append(runtime_root / "bin" / "override" / name)
        for candidate in candidates:
            if candidate.is_file() and os.access(candidate, os.X_OK):
                return str(candidate)
        return None

    def parse(self, path: Path, original_name: Optional[str] = None) -> ParsedDocument:
        suffix = path.suffix.lower()
        if suffix in {".doc", ".docx"}:
            return self._parse_word(path, original_name)
        if suffix != ".pdf":
            raise DocumentParseError("AI 财报分析仅支持 PDF、DOC 和 DOCX 文件。")
        return self._parse_pdf(path, original_name)

    def parse_for_classification(
        self, path: Path, original_name: Optional[str] = None,
    ) -> ParsedDocument:
        """仅做本地文字/OCR解析，财报意图确认前不向视觉模型发送页面。"""
        suffix = path.suffix.lower()
        if suffix in {".doc", ".docx"}:
            return self._parse_word(path, original_name, enrich_vision=False)
        if suffix != ".pdf":
            raise DocumentParseError("AI 财报分析仅支持 PDF、DOC 和 DOCX 文件。")
        return self._parse_pdf(path, original_name, enrich_vision=False)

    def _parse_pdf(
        self,
        path: Path,
        original_name: Optional[str] = None,
        enrich_vision: bool = True,
    ) -> ParsedDocument:
        size = path.stat().st_size
        if size > self.settings.max_upload_bytes:
            raise DocumentParseError("文件超过 100MB 上限。")
        with path.open("rb") as stream:
            if stream.read(5) != b"%PDF-":
                raise DocumentParseError("文件内容不是有效的 PDF。")

        page_count = self._page_count(path)
        if page_count > self.settings.max_pdf_pages:
            raise DocumentParseError("PDF 超过 300 页上限。")
        if page_count < 1:
            raise DocumentParseError("无法识别 PDF 页数。")

        warnings: List[str] = []
        pages = self._extract_native_text(path, page_count)
        sparse_pages = [page.number for page in pages if len(page.text.strip()) < 40]
        if sparse_pages and self.settings.enable_ocr:
            pages = self._ocr_sparse_pages(path, pages, sparse_pages, warnings)
        elif sparse_pages:
            warnings.append("部分页面没有可提取文本；可启用 OCR 处理扫描页。")

        # 上传阶段完成唯一一次视觉增强，后续意图路由、普通问答和财报 Skill 只读缓存。
        if enrich_vision:
            pages = self.vision.enrich(path, pages, warnings)

        digest = hashlib.sha256()
        with path.open("rb") as stream:
            for block in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(block)

        return ParsedDocument(
            path=path,
            original_name=original_name or path.name,
            page_count=page_count,
            pages=pages,
            sha256=digest.hexdigest(),
            size_bytes=size,
            warnings=warnings,
        )

    def _parse_word(
        self,
        path: Path,
        original_name: Optional[str],
        enrich_vision: bool = True,
    ) -> ParsedDocument:
        size = path.stat().st_size
        if size > self.settings.max_upload_bytes:
            raise DocumentParseError("文件超过 100MB 上限。")
        self._validate_word_content(path)
        with tempfile.TemporaryDirectory(prefix="fund-agent-word-") as tmp:
            converted = self._convert_word_to_pdf(path, Path(tmp))
            parsed = self._parse_pdf(
                converted,
                original_name or path.name,
                enrich_vision=enrich_vision,
            )

        digest = hashlib.sha256()
        with path.open("rb") as stream:
            for block in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(block)
        pages = [
            DocumentPage(number=page.number, text=page.text, source=f"word:{page.source}")
            for page in parsed.pages
        ]
        return ParsedDocument(
            path=path,
            original_name=original_name or path.name,
            page_count=parsed.page_count,
            pages=pages,
            sha256=digest.hexdigest(),
            size_bytes=size,
            warnings=[
                (
                    "Word 已转换为 PDF 版式，并执行文字、表格、OCR 和多模态视觉解析。"
                    if enrich_vision
                    else "Word 已在本地转换为 PDF 版式，并执行文字、表格和 OCR 解析。"
                ),
                *parsed.warnings,
            ],
        )

    def _validate_word_content(self, path: Path) -> None:
        suffix = path.suffix.lower()
        if suffix == ".docx":
            if not zipfile.is_zipfile(path):
                raise DocumentParseError("文件内容不是有效的 DOCX 文档。")
            try:
                with zipfile.ZipFile(path) as archive:
                    entries = archive.infolist()
                    if len(entries) > self.MAX_DOCX_ENTRIES:
                        raise DocumentParseError("DOCX 内部文件数量异常，已拒绝解析。")
                    total_size = sum(item.file_size for item in entries)
                    compressed_size = max(1, sum(item.compress_size for item in entries))
                    if total_size > self.MAX_DOCX_UNCOMPRESSED_BYTES:
                        raise DocumentParseError("DOCX 解压后内容过大，已拒绝解析。")
                    if total_size / compressed_size > self.MAX_DOCX_COMPRESSION_RATIO:
                        raise DocumentParseError("DOCX 压缩比异常，已拒绝解析。")
                    if any(item.flag_bits & 0x1 for item in entries):
                        raise DocumentParseError("DOCX 已加密，暂不支持解析。")
                    if any(
                        Path(item.filename).is_absolute() or ".." in Path(item.filename).parts
                        for item in entries
                    ):
                        raise DocumentParseError("DOCX 内部路径异常，已拒绝解析。")
                    if "word/document.xml" not in {item.filename for item in entries}:
                        raise DocumentParseError("DOCX 中缺少 Word 正文，文档可能已损坏或加密。")
            except (OSError, zipfile.BadZipFile) as exc:
                raise DocumentParseError("DOCX 文档损坏，无法读取内容。") from exc
            return
        with path.open("rb") as stream:
            header = stream.read(8)
        ole_header = b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1"
        if header != ole_header and not header.startswith(b"{\\rtf"):
            raise DocumentParseError("文件内容不是有效的 DOC 文档。")

    def _convert_word_to_pdf(self, path: Path, directory: Path) -> Path:
        libreoffice = self._find_command("libreoffice") or self._find_command("soffice")
        if not libreoffice:
            raise DocumentParseError("服务器未安装 LibreOffice，暂时无法解析 Word 财报。")
        output_dir = directory / "output"
        profile_dir = directory / "profile"
        output_dir.mkdir(parents=True, exist_ok=True)
        profile_dir.mkdir(parents=True, exist_ok=True)
        command = [
            libreoffice,
            "--headless",
            "--nologo",
            "--nodefault",
            "--nolockcheck",
            "--nofirststartwizard",
            f"-env:UserInstallation={profile_dir.resolve().as_uri()}",
            "--convert-to",
            "pdf:writer_pdf_Export",
            "--outdir",
            str(output_dir),
            str(path),
        ]
        try:
            result = subprocess.run(
                command, capture_output=True, timeout=180, check=False,
            )
        except (OSError, subprocess.TimeoutExpired) as exc:
            raise DocumentParseError("Word 转换超时或 LibreOffice 无法启动。") from exc
        candidates = sorted(output_dir.glob("*.pdf"))
        if result.returncode != 0 or not candidates:
            detail = (result.stderr or result.stdout).decode("utf-8", errors="replace").strip()[:300]
            message = "Word 转换失败，请确认文档未损坏、未加密。"
            if detail:
                message += f" {detail}"
            raise DocumentParseError(message)
        return candidates[0]

    def _page_count(self, path: Path) -> int:
        pdfinfo = self._find_command("pdfinfo")
        if pdfinfo:
            result = subprocess.run(
                [pdfinfo, str(path)], capture_output=True, text=True, timeout=30, check=False
            )
            match = re.search(r"^Pages:\s+(\d+)", result.stdout, re.MULTILINE)
            if match:
                return int(match.group(1))
        try:
            from pypdf import PdfReader  # type: ignore

            return len(PdfReader(str(path)).pages)
        except Exception as exc:
            raise DocumentParseError("需要安装 Poppler（pdfinfo/pdftotext）或 pypdf 才能解析 PDF。") from exc

    def _extract_native_text(self, path: Path, page_count: int) -> List[DocumentPage]:
        texts: List[str] = []
        pdftotext = self._find_command("pdftotext")
        if pdftotext:
            result = subprocess.run(
                [pdftotext, "-layout", "-enc", "UTF-8", str(path), "-"],
                capture_output=True,
                timeout=120,
                check=False,
            )
            if result.returncode == 0:
                texts = result.stdout.decode("utf-8", errors="replace").split("\f")
        # Poppler can return success but no Chinese text when a CMap pack is missing.
        # Compare it with pypdf and keep whichever extraction contains more evidence.
        try:
            from pypdf import PdfReader  # type: ignore

            pypdf_texts = [(page.extract_text() or "") for page in PdfReader(str(path)).pages]
            if sum(len(item.strip()) for item in pypdf_texts) > sum(len(item.strip()) for item in texts):
                texts = pypdf_texts
        except Exception:
            pass
        texts = texts[:page_count]
        texts.extend([""] * (page_count - len(texts)))
        return [DocumentPage(number=index + 1, text=texts[index].strip()) for index in range(page_count)]

    def _ocr_sparse_pages(
        self,
        path: Path,
        pages: List[DocumentPage],
        sparse_pages: List[int],
        warnings: List[str],
    ) -> List[DocumentPage]:
        pdftoppm = self._find_command("pdftoppm")
        tesseract = self._find_command("tesseract")
        if not pdftoppm or not tesseract:
            warnings.append("检测到扫描页，但系统未安装 pdftoppm/tesseract，已保留可提取文本。")
            return pages
        language_probe = subprocess.run(
            [tesseract, "--list-langs"], capture_output=True, text=True, timeout=15, check=False
        )
        available_languages = set(language_probe.stdout.splitlines())
        ocr_language = "chi_sim+eng" if "chi_sim" in available_languages else "eng"
        if "chi_sim" not in available_languages:
            warnings.append("Tesseract 未安装简体中文 chi_sim 语言包，中文扫描页识别效果会受限。")
        targets = sparse_pages[: self.settings.ocr_max_pages]
        if len(targets) < len(sparse_pages):
            warnings.append(f"扫描页较多，本次仅 OCR 前 {len(targets)} 页。")
        page_map = {page.number: page for page in pages}
        # The pool already parallelizes pages. Bound Tesseract's own OpenMP workers
        # to avoid oversubscribing the host when multiple scanned reports arrive.
        ocr_env = dict(os.environ)
        ocr_env.setdefault("OMP_THREAD_LIMIT", "1")
        with tempfile.TemporaryDirectory(prefix="fund-agent-ocr-") as tmp:
            tmp_dir = Path(tmp)

            def ocr_page(number: int) -> tuple[int, str]:
                prefix = tmp_dir / f"page-{number}"
                image_path = prefix.with_suffix(".ppm")
                # Poppler emits the same RGB pixels without spending time compressing PNG.
                # PPM does not carry resolution metadata, so pass the render DPI explicitly.
                with _OCR_SLOTS:
                    try:
                        render = subprocess.run(
                            [pdftoppm, "-f", str(number), "-l", str(number), "-r", str(_OCR_DPI),
                             "-singlefile", str(path), str(prefix)],
                            capture_output=True,
                            timeout=90,
                            check=False,
                        )
                        if render.returncode != 0 or not image_path.exists():
                            return number, ""
                        ocr = subprocess.run(
                            [tesseract, str(image_path), "stdout", "-l", ocr_language, "--dpi", str(_OCR_DPI)],
                            env=ocr_env,
                            capture_output=True,
                            timeout=120,
                            check=False,
                        )
                        return number, ocr.stdout.decode("utf-8", errors="replace").strip()
                    except subprocess.TimeoutExpired:
                        return number, ""
                    finally:
                        image_path.unlink(missing_ok=True)

            # The process-wide slots cap CPU and temporary images across simultaneous reports.
            worker_count = min(_OCR_WORKERS, len(targets))
            if not worker_count:
                return pages
            with ThreadPoolExecutor(max_workers=worker_count) as executor:
                for number, text in executor.map(ocr_page, targets):
                    if not text:
                        continue
                    if len(text) > len(page_map[number].text):
                        page_map[number] = DocumentPage(number=number, text=text, source="ocr")
        return [page_map[index] for index in sorted(page_map)]
