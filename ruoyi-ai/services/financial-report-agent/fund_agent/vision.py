from __future__ import annotations

import base64
import os
import shutil
import subprocess
import tempfile
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Set

from .config import Settings
from .domain import DocumentPage
from .model_gateway import ModelGatewayClient, ModelGatewayError


class PDFVisionAnalyzer:
    """按需使用视觉模型补充 PDF 中图表、图片与复杂版面的证据。

    视觉识别属于可选增强步骤。渲染或模型失败时必须保留本地文字/OCR
    结果，不能让整个文件解析失败。
    """

    CHART_KEYWORDS = (
        "趋势", "同比", "环比", "占比", "图表", "柱状图", "折线图", "饼图",
        "资产负债表", "利润表", "现金流量表", "财务报表", "营业收入", "净利润",
        "毛利率", "现金流", "资产负债率", "主要财务指标", "存货", "应收账款",
    )

    def __init__(
        self,
        settings: Settings,
        client: Optional[ModelGatewayClient] = None,
    ):
        self.settings = settings
        self.client = client or ModelGatewayClient(settings)

    @staticmethod
    def _find_command(name: str) -> Optional[str]:
        configured = os.environ.get(f"{name.upper()}_BIN")
        if configured and Path(configured).is_file():
            return configured
        discovered = shutil.which(name)
        if discovered:
            return discovered
        candidates = [Path("/opt/homebrew/bin") / name, Path("/usr/local/bin") / name]
        runtime_root = (
            Path.home()
            / ".cache"
            / "codex-runtimes"
            / "codex-primary-runtime"
            / "dependencies"
        )
        if runtime_root.exists():
            candidates.extend(runtime_root.glob(f"native/**/bin/{name}"))
            candidates.append(runtime_root / "bin" / "override" / name)
        for candidate in candidates:
            if candidate.is_file():
                return str(candidate)
        return None

    def _embedded_image_pages(self, path: Path) -> Set[int]:
        pdfimages = self._find_command("pdfimages")
        if not pdfimages:
            return set()
        try:
            result = subprocess.run(
                [pdfimages, "-list", str(path)],
                capture_output=True,
                text=True,
                timeout=60,
                check=False,
            )
        except (OSError, subprocess.TimeoutExpired):
            return set()
        if result.returncode != 0:
            return set()
        pages: Set[int] = set()
        for raw in result.stdout.splitlines():
            parts = raw.split()
            if (
                len(parts) < 6
                or not parts[0].isdigit()
                or not parts[3].isdigit()
                or not parts[4].isdigit()
            ):
                continue
            width, height = int(parts[3]), int(parts[4])
            # 排除页眉 Logo、图标和小装饰，只分析足以承载信息的图片。
            if width * height >= 120_000 and min(width, height) >= 180:
                pages.add(int(parts[0]))
        return pages

    def select_pages(self, path: Path, pages: Sequence[DocumentPage]) -> List[int]:
        sparse = [page.number for page in pages if len(page.text.strip()) < 80]
        charts = [
            page.number
            for page in pages
            if any(keyword in page.text for keyword in self.CHART_KEYWORDS)
        ]
        images = sorted(self._embedded_image_pages(path))
        # 稀疏/扫描页和财务图表页优先，嵌图页其次；首页用于识别封面及报告类型。
        ordered = sparse + charts + images + ([1] if pages else [])
        selected: List[int] = []
        for number in ordered:
            if number not in selected:
                selected.append(number)
            if len(selected) >= max(1, self.settings.vision_max_pages):
                break
        return selected

    def _render_page(
        self,
        path: Path,
        page_number: int,
        directory: Path,
    ) -> Optional[Path]:
        pdftoppm = self._find_command("pdftoppm")
        if not pdftoppm:
            return None
        for dpi in dict.fromkeys((self.settings.vision_render_dpi, 108, 96, 84)):
            target = directory / f"page-{page_number}-{dpi}"
            output = target.with_suffix(".jpg")
            output.unlink(missing_ok=True)
            try:
                result = subprocess.run(
                    [
                        pdftoppm,
                        "-f", str(page_number),
                        "-l", str(page_number),
                        "-r", str(max(72, dpi)),
                        "-jpeg", "-jpegopt", "quality=82", "-singlefile",
                        str(path), str(target),
                    ],
                    capture_output=True,
                    timeout=90,
                    check=False,
                )
            except (OSError, subprocess.TimeoutExpired):
                continue
            if (
                result.returncode == 0
                and output.exists()
                and output.stat().st_size <= self.settings.vision_max_image_bytes
            ):
                return output
        return None

    def _analyze_page(self, image: Path, page: DocumentPage) -> str:
        encoded = base64.b64encode(image.read_bytes()).decode("ascii")
        prompt = (
            f"你正在读取上传文档的第 {page.number} 页。请只补充图片中可核验、而文字层可能丢失的内容。\n"
            "重点读取：复杂表格的行列关系与单位、柱状图/折线图/饼图的年份和数值、图例、坐标轴、"
            "流程图、趋势、印章或结论。严禁猜测模糊数字；看不清时写‘无法可靠识别’。\n"
            "使用简洁中文，按【视觉表格】【视觉图表】【视觉图片】分类输出；"
            "没有新增证据时只输出 NO_VISUAL_EVIDENCE。\n\n"
            f"本页已提取文字（仅作定位参考）：\n{page.text[:2500]}"
        )
        result = self.client.complete(
            self.settings.vision_model,
            [{
                "role": "user",
                "content": [
                    {"type": "text", "text": prompt},
                    {
                        "type": "image_url",
                        "image_url": {
                            "url": f"data:image/jpeg;base64,{encoded}",
                            "detail": "high",
                        },
                    },
                ],
            }],
            thinking=False,
            max_tokens=1800,
            temperature=0.0,
        )
        content = result.content.strip()
        return "" if not content or "NO_VISUAL_EVIDENCE" in content else content

    def enrich(
        self,
        path: Path,
        pages: List[DocumentPage],
        warnings: List[str],
    ) -> List[DocumentPage]:
        if not self.settings.enable_vision or not pages:
            return pages
        if self.settings.vision_max_pages <= 0:
            return pages
        if not self.settings.qwen_api_key:
            warnings.append("未配置 QWEN_API_KEY，已跳过文档多模态视觉识别。")
            return pages
        selected = self.select_pages(path, pages)
        if not selected:
            return pages
        page_map: Dict[int, DocumentPage] = {page.number: page for page in pages}
        enriched = 0
        failures: List[int] = []
        model_error = ""
        with tempfile.TemporaryDirectory(prefix="fund-agent-vision-") as tmp:
            directory = Path(tmp)
            for number in selected:
                page = page_map.get(number)
                if not page:
                    continue
                image = self._render_page(path, number, directory)
                if not image:
                    failures.append(number)
                    continue
                try:
                    visual = self._analyze_page(image, page)
                except ModelGatewayError as exc:
                    failures.append(number)
                    model_error = self._bounded_message(exc)
                    break
                except (OSError, ValueError, subprocess.SubprocessError):
                    failures.append(number)
                    continue
                if visual:
                    page.text = f"{page.text}\n\n[多模态视觉识别]\n{visual}".strip()
                    page.source = f"{page.source}+vision"
                    enriched += 1
        if enriched:
            warnings.append(f"已对 {enriched} 页图表、图片或复杂版面执行多模态视觉增强。")
        if model_error:
            warnings.append(f"视觉模型不可用，已保留文字/OCR 结果继续处理：{model_error}")
        elif failures:
            preview = "、".join(str(item) for item in failures[:8])
            warnings.append(f"第 {preview} 页视觉增强失败，已保留文字/OCR 结果。")
        return pages

    @staticmethod
    def _bounded_message(exc: Exception) -> str:
        message = str(exc).strip() or exc.__class__.__name__
        return message[:300]
