from __future__ import annotations

import html
import io
import re
from datetime import datetime
from pathlib import Path
from threading import Lock
from typing import Any, Dict, Iterable, List, Optional, Sequence

from reportlab.lib import colors
from reportlab.lib.enums import TA_CENTER, TA_LEFT
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.cidfonts import UnicodeCIDFont
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import (
    HRFlowable,
    KeepTogether,
    PageBreak,
    Paragraph,
    SimpleDocTemplate,
    Spacer,
    Table,
    TableStyle,
)


_FONT_LOCK = Lock()
_FONT_READY = False
_FONT_NAME = "FinancialReportCN"


def _register_chinese_font() -> str:
    global _FONT_READY, _FONT_NAME
    with _FONT_LOCK:
        if _FONT_READY:
            return _FONT_NAME
        candidates = (
            Path("/System/Library/Fonts/Supplemental/Arial Unicode.ttf"),
            Path("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"),
            Path("/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc"),
        )
        for path in candidates:
            if not path.exists():
                continue
            try:
                pdfmetrics.registerFont(TTFont(_FONT_NAME, str(path)))
                _FONT_READY = True
                return _FONT_NAME
            except Exception:
                continue
        # ReportLab 自带的简体中文 CID 字体作为跨平台回退。
        _FONT_NAME = "STSong-Light"
        pdfmetrics.registerFont(UnicodeCIDFont(_FONT_NAME))
        _FONT_READY = True
        return _FONT_NAME


class FinancialReportPdfBuilder:
    """将智能体生成的 Markdown 报告排版为可下载的中文 PDF。"""

    NAVY = colors.HexColor("#172B4D")
    BLUE = colors.HexColor("#2563EB")
    LIGHT_BLUE = colors.HexColor("#EAF2FF")
    TEXT = colors.HexColor("#26364A")
    MUTED = colors.HexColor("#6B778C")
    BORDER = colors.HexColor("#D9E2F2")
    PAPER = colors.HexColor("#F7F9FC")

    def __init__(self) -> None:
        self.font_name = _register_chinese_font()
        self.styles = self._build_styles()

    def build(self, report: Dict[str, Any], upload: Optional[Dict[str, Any]]) -> bytes:
        buffer = io.BytesIO()
        source_name = (upload or {}).get("original_name") or "财务报告"
        metadata = report.get("metadata") or {}
        title = f"{Path(source_name).stem}财务分析报告"
        model_name = str(metadata.get("model") or "RuoYi 已选模型")
        created_at = self._display_time(report.get("created_at"))

        document = SimpleDocTemplate(
            buffer,
            pagesize=A4,
            rightMargin=18 * mm,
            leftMargin=18 * mm,
            topMargin=21 * mm,
            bottomMargin=18 * mm,
            title=title,
            author="产业基金 AI 智能体",
            subject="AI 财报分析报告",
        )
        story: List[Any] = []
        story.extend(self._cover(title, source_name, model_name, created_at, metadata))
        story.append(PageBreak())
        story.extend(self._markdown_flowables(str(report.get("content") or ""), title))
        if len(story) == 1:
            story.append(Paragraph("暂无可输出的分析内容。", self.styles["body"]))

        document.build(
            story,
            onFirstPage=lambda canvas, doc: self._decorate_page(canvas, doc, title, model_name, True),
            onLaterPages=lambda canvas, doc: self._decorate_page(canvas, doc, title, model_name, False),
        )
        return buffer.getvalue()

    def _build_styles(self) -> Dict[str, ParagraphStyle]:
        base = getSampleStyleSheet()
        common = {
            "fontName": self.font_name,
            "textColor": self.TEXT,
            "wordWrap": "CJK",
            "splitLongWords": True,
        }
        return {
            "cover_title": ParagraphStyle(
                "CoverTitle", parent=base["Title"], fontSize=25, leading=36,
                alignment=TA_LEFT, spaceAfter=10 * mm, textColor=self.NAVY,
                **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "cover_label": ParagraphStyle(
                "CoverLabel", parent=base["BodyText"], fontSize=9, leading=15,
                textColor=self.MUTED, **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "cover_value": ParagraphStyle(
                "CoverValue", parent=base["BodyText"], fontSize=11, leading=18,
                textColor=self.TEXT, **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "h1": ParagraphStyle(
                "H1", parent=base["Heading1"], fontSize=18, leading=26,
                spaceBefore=3 * mm, spaceAfter=5 * mm, textColor=self.NAVY, keepWithNext=True,
                **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "h2": ParagraphStyle(
                "H2", parent=base["Heading2"], fontSize=14, leading=21,
                spaceBefore=5 * mm, spaceAfter=3 * mm, textColor=self.BLUE, keepWithNext=True,
                borderWidth=0, borderPadding=0,
                **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "h3": ParagraphStyle(
                "H3", parent=base["Heading3"], fontSize=11.5, leading=18,
                spaceBefore=3.5 * mm, spaceAfter=2 * mm, textColor=self.NAVY, keepWithNext=True,
                **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "body": ParagraphStyle(
                "BodyCN", parent=base["BodyText"], fontSize=9.5, leading=16,
                alignment=TA_LEFT, spaceAfter=2.5 * mm, **common,
            ),
            "formula": ParagraphStyle(
                "FormulaCN", parent=base["BodyText"], fontSize=9.3, leading=16,
                alignment=TA_LEFT, textColor=self.NAVY,
                **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "bullet": ParagraphStyle(
                "BulletCN", parent=base["BodyText"], fontSize=9.3, leading=15.5,
                leftIndent=5 * mm, firstLineIndent=-3.2 * mm, spaceAfter=1.2 * mm,
                bulletIndent=1 * mm, **common,
            ),
            "subheading": ParagraphStyle(
                "SubheadingCN", parent=base["BodyText"], fontSize=9.8, leading=16,
                spaceBefore=1.5 * mm, spaceAfter=1.5 * mm, keepWithNext=True,
                textColor=self.NAVY, **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "quote": ParagraphStyle(
                "QuoteCN", parent=base["BodyText"], fontSize=9, leading=15,
                leftIndent=5 * mm, rightIndent=3 * mm, borderColor=self.BLUE,
                borderWidth=0, borderPadding=5, backColor=self.LIGHT_BLUE,
                textColor=self.MUTED,
                **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "table_header": ParagraphStyle(
                "TableHeader", parent=base["BodyText"], fontSize=8, leading=11,
                alignment=TA_CENTER, textColor=colors.white,
                **{key: value for key, value in common.items() if key != "textColor"},
            ),
            "table_cell": ParagraphStyle(
                "TableCell", parent=base["BodyText"], fontSize=7.7, leading=11,
                alignment=TA_LEFT, **common,
            ),
        }

    def _cover(
        self,
        title: str,
        source_name: str,
        model_name: str,
        created_at: str,
        metadata: Dict[str, Any],
    ) -> List[Any]:
        total_pages = metadata.get("total_pages") or "—"
        document_type = metadata.get("document_type") or "企业财报"
        confidence = metadata.get("classification_confidence")
        confidence_text = f"{float(confidence):.0%}" if isinstance(confidence, (int, float)) else "—"
        selected_pages = metadata.get("selected_pages") or []
        evidence_text = f"{len(selected_pages)} 页" if isinstance(selected_pages, Sequence) else "—"

        label = self.styles["cover_label"]
        value = self.styles["cover_value"]
        rows = [
            [Paragraph("原始文件", label), Paragraph(self._inline(source_name), value)],
            [Paragraph("分析模型", label), Paragraph(self._inline(model_name), value)],
            [Paragraph("报告类型", label), Paragraph(self._inline(str(document_type)), value)],
            [Paragraph("文件页数", label), Paragraph(str(total_pages), value)],
            [Paragraph("识别置信度", label), Paragraph(confidence_text, value)],
            [Paragraph("高相关证据", label), Paragraph(evidence_text, value)],
            [Paragraph("生成时间", label), Paragraph(created_at, value)],
        ]
        info = Table(rows, colWidths=[34 * mm, 105 * mm], hAlign="LEFT")
        info.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, -1), colors.white),
            ("BOX", (0, 0), (-1, -1), 0.7, self.BORDER),
            ("INNERGRID", (0, 0), (-1, -1), 0.35, self.BORDER),
            ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
            ("LEFTPADDING", (0, 0), (-1, -1), 9),
            ("RIGHTPADDING", (0, 0), (-1, -1), 9),
            ("TOPPADDING", (0, 0), (-1, -1), 8),
            ("BOTTOMPADDING", (0, 0), (-1, -1), 8),
        ]))
        return [
            Spacer(1, 42 * mm),
            Paragraph("产业基金 AI 智能体", self.styles["cover_label"]),
            Spacer(1, 3 * mm),
            Paragraph(self._inline(title), self.styles["cover_title"]),
            HRFlowable(width="26%", thickness=3, color=self.BLUE, spaceAfter=12 * mm, hAlign="LEFT"),
            info,
            Spacer(1, 15 * mm),
            Paragraph(
                "本报告由 AI 根据上传财报及产业基金多维分析框架生成。重要投资判断应结合原始披露文件、审计意见、行业尽调和人工复核。",
                self.styles["quote"],
            ),
        ]

    def _markdown_flowables(self, markdown: str, document_title: str) -> List[Any]:
        lines = markdown.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        result: List[Any] = []
        paragraph_lines: List[str] = []
        index = 0
        skipped_first_title = False

        def flush_paragraph() -> None:
            if not paragraph_lines:
                return
            text = "<br/>".join(self._inline(line.strip()) for line in paragraph_lines if line.strip())
            standalone_label = len(paragraph_lines) == 1 and bool(
                re.fullmatch(r"\*\*[^*]{1,40}\*\*", paragraph_lines[0].strip())
            )
            paragraph_lines.clear()
            if text:
                result.append(Paragraph(text, self.styles["subheading" if standalone_label else "body"]))

        while index < len(lines):
            raw = lines[index].rstrip()
            stripped = raw.strip()
            if not stripped:
                flush_paragraph()
                index += 1
                continue

            math_block = self._read_math_block(lines, index)
            if math_block is not None:
                flush_paragraph()
                formula, index = math_block
                result.extend(self._formula_flowables(formula))
                continue

            if stripped.startswith("|") and index + 1 < len(lines) and self._is_table_separator(lines[index + 1]):
                flush_paragraph()
                table_lines = [stripped]
                index += 2  # 跳过 Markdown 的 --- 分隔行。
                while index < len(lines) and lines[index].strip().startswith("|"):
                    table_lines.append(lines[index].strip())
                    index += 1
                result.extend(self._table_flowables(table_lines))
                continue

            heading = re.match(r"^(#{1,4})\s+(.+)$", stripped)
            if heading:
                flush_paragraph()
                level = min(len(heading.group(1)), 3)
                heading_text = heading.group(2).strip()
                if level == 1 and not skipped_first_title:
                    skipped_first_title = True
                    index += 1
                    continue
                style_key = f"h{level}"
                heading_block: List[Any] = []
                if level == 2:
                    heading_block.append(HRFlowable(width="100%", thickness=0.6, color=self.BORDER, spaceAfter=2 * mm))
                heading_block.append(Paragraph(self._inline(heading_text), self.styles[style_key]))
                heading_group = KeepTogether(heading_block)
                heading_group.keepWithNext = True
                result.append(heading_group)
                index += 1
                continue

            if re.fullmatch(r"-{3,}|\*{3,}", stripped):
                flush_paragraph()
                result.append(HRFlowable(width="100%", thickness=0.7, color=self.BORDER, spaceBefore=2 * mm, spaceAfter=3 * mm))
                index += 1
                continue

            quote_match = re.match(r"^>\s?(.*)$", stripped)
            if quote_match:
                flush_paragraph()
                quote_lines = [quote_match.group(1)]
                index += 1
                while index < len(lines):
                    follow = re.match(r"^>\s?(.*)$", lines[index].strip())
                    if not follow:
                        break
                    quote_lines.append(follow.group(1))
                    index += 1
                result.append(Paragraph("<br/>".join(self._inline(item) for item in quote_lines), self.styles["quote"]))
                result.append(Spacer(1, 2 * mm))
                continue

            bullet = re.match(r"^[-*+]\s+(.+)$", stripped)
            ordered = re.match(r"^(\d+)[.)、]\s*(.+)$", stripped)
            if bullet or ordered:
                flush_paragraph()
                if bullet:
                    marker, content = "●", bullet.group(1)
                else:
                    marker, content = f"{ordered.group(1)}.", ordered.group(2)
                short_section = bool(ordered and len(content) <= 24 and not re.search(r"[。；：:]", content))
                style = self.styles["subheading" if short_section else "bullet"]
                result.append(Paragraph(f"{marker}&nbsp;&nbsp;{self._inline(content)}", style))
                index += 1
                continue

            paragraph_lines.append(stripped)
            index += 1

        flush_paragraph()
        return result

    def _read_math_block(self, lines: Sequence[str], index: int) -> Optional[tuple[str, int]]:
        stripped = lines[index].strip()
        if stripped.startswith(r"\[") and stripped.endswith(r"\]") and len(stripped) > 4:
            return stripped[2:-2].strip(), index + 1
        if stripped.startswith("$$") and stripped.endswith("$$") and len(stripped) > 4:
            return stripped[2:-2].strip(), index + 1

        closer: Optional[str] = None
        if stripped == r"\[":
            closer = r"\]"
        elif stripped == "$$":
            closer = "$$"
        elif stripped == "[" and self._looks_like_math(lines, index + 1):
            # 某些 Markdown 清洗器会吞掉公式分隔符的反斜杠。
            closer = "]"
        if closer is None:
            return None

        formula_lines: List[str] = []
        cursor = index + 1
        while cursor < len(lines):
            candidate = lines[cursor].strip()
            if candidate == closer:
                return " ".join(formula_lines).strip(), cursor + 1
            formula_lines.append(candidate)
            cursor += 1
        return None

    @staticmethod
    def _looks_like_math(lines: Sequence[str], index: int) -> bool:
        preview = " ".join(line.strip() for line in lines[index:index + 4])
        return bool(re.search(r"\\(?:frac|times|div|cdot|sqrt|text|mathrm)", preview))

    def _formula_flowables(self, latex: str) -> List[Any]:
        readable = self._latex_to_text(latex)
        if not readable:
            return []
        content = Paragraph(f"<b>计算公式</b>&nbsp;&nbsp;{self._inline(readable)}", self.styles["formula"])
        available_width = A4[0] - 36 * mm
        card = Table([[content]], colWidths=[available_width], hAlign="LEFT")
        card.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, -1), self.LIGHT_BLUE),
            ("BOX", (0, 0), (-1, -1), 0.6, self.BORDER),
            ("LINEBEFORE", (0, 0), (0, -1), 2.2, self.BLUE),
            ("LEFTPADDING", (0, 0), (-1, -1), 10),
            ("RIGHTPADDING", (0, 0), (-1, -1), 10),
            ("TOPPADDING", (0, 0), (-1, -1), 8),
            ("BOTTOMPADDING", (0, 0), (-1, -1), 8),
            ("VALIGN", (0, 0), (-1, -1), "MIDDLE"),
        ]))
        return [card, Spacer(1, 3 * mm)]

    @staticmethod
    def _latex_to_text(latex: str) -> str:
        text = latex.strip()
        text = re.sub(r"\\begin\{(?:aligned|array|equation\*?)\}", "", text)
        text = re.sub(r"\\end\{(?:aligned|array|equation\*?)\}", "", text)
        for _ in range(8):
            converted = re.sub(
                r"\\frac\s*\{([^{}]*)\}\s*\{([^{}]*)\}",
                lambda match: f"({match.group(1)}) ÷ ({match.group(2)})",
                text,
            )
            if converted == text:
                break
            text = converted
        text = re.sub(r"\\(?:text|mathrm|operatorname)\{([^{}]*)\}", r"\1", text)
        replacements = {
            r"\times": " × ",
            r"\cdot": " × ",
            r"\div": " ÷ ",
            r"\approx": " ≈ ",
            r"\leq": " ≤ ",
            r"\geq": " ≥ ",
            r"\%": "%",
            r"\left": "",
            r"\right": "",
            r"\,": " ",
            r"\;": " ",
            r"\quad": " ",
            r"\\": "；",
        }
        for source, target in replacements.items():
            text = text.replace(source, target)
        text = text.replace("{", "").replace("}", "")
        text = re.sub(r"\\([A-Za-z]+)", r"\1", text)
        return re.sub(r"\s+", " ", text).strip()

    def _table_flowables(self, lines: Iterable[str]) -> List[Any]:
        rows = [self._split_table_row(line) for line in lines]
        if not rows:
            return []
        column_count = max(len(row) for row in rows)
        normalized = [row + [""] * (column_count - len(row)) for row in rows]
        data: List[List[Paragraph]] = []
        for row_index, row in enumerate(normalized):
            style = self.styles["table_header" if row_index == 0 else "table_cell"]
            data.append([Paragraph(self._inline(cell), style) for cell in row])
        available_width = A4[0] - 36 * mm
        table = Table(data, colWidths=[available_width / column_count] * column_count, repeatRows=1, hAlign="LEFT")
        table.setStyle(TableStyle([
            ("BACKGROUND", (0, 0), (-1, 0), self.NAVY),
            ("TEXTCOLOR", (0, 0), (-1, 0), colors.white),
            ("BACKGROUND", (0, 1), (-1, -1), colors.white),
            ("ROWBACKGROUNDS", (0, 1), (-1, -1), [colors.white, self.PAPER]),
            ("BOX", (0, 0), (-1, -1), 0.6, self.BORDER),
            ("INNERGRID", (0, 0), (-1, -1), 0.35, self.BORDER),
            ("VALIGN", (0, 0), (-1, -1), "TOP"),
            ("LEFTPADDING", (0, 0), (-1, -1), 5),
            ("RIGHTPADDING", (0, 0), (-1, -1), 5),
            ("TOPPADDING", (0, 0), (-1, -1), 5),
            ("BOTTOMPADDING", (0, 0), (-1, -1), 5),
        ]))
        return [table, Spacer(1, 3 * mm)]

    @staticmethod
    def _split_table_row(line: str) -> List[str]:
        return [cell.strip() for cell in line.strip().strip("|").split("|")]

    @staticmethod
    def _is_table_separator(line: str) -> bool:
        cells = FinancialReportPdfBuilder._split_table_row(line)
        return bool(cells) and all(re.fullmatch(r":?-{3,}:?", cell.replace(" ", "")) for cell in cells)

    def _inline(self, value: str) -> str:
        text = html.escape(str(value), quote=False)
        text = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", text)
        text = re.sub(r"(?<!\*)\*([^*]+?)\*(?!\*)", r"<i>\1</i>", text)
        text = re.sub(r"`([^`]+)`", r"<font face='Courier'>\1</font>", text)
        text = re.sub(r"\[(第\s*\d+\s*页)\]", r"<font color='#2563EB'>[\1]</font>", text)
        return text

    def _decorate_page(self, canvas: Any, document: Any, title: str, model_name: str, cover: bool) -> None:
        width, height = A4
        canvas.saveState()
        canvas.setFillColor(self.NAVY if cover else colors.white)
        if cover:
            canvas.rect(0, height - 14 * mm, width, 14 * mm, fill=1, stroke=0)
            canvas.setFillColor(self.BLUE)
            canvas.rect(0, 0, width, 7 * mm, fill=1, stroke=0)
        else:
            canvas.setStrokeColor(self.BORDER)
            canvas.setLineWidth(0.5)
            canvas.line(18 * mm, height - 13 * mm, width - 18 * mm, height - 13 * mm)
            canvas.setFont(self.font_name, 7.5)
            canvas.setFillColor(self.MUTED)
            canvas.drawString(18 * mm, height - 10 * mm, title[:44])
            canvas.drawRightString(width - 18 * mm, height - 10 * mm, f"分析模型：{model_name[:30]}")
        canvas.setFont(self.font_name, 7.5)
        canvas.setFillColor(colors.white if cover else self.MUTED)
        footer_y = 3.2 * mm if cover else 8 * mm
        canvas.drawString(18 * mm, footer_y, "产业基金 AI 智能体 · AI 生成内容需人工复核")
        canvas.drawRightString(width - 18 * mm, footer_y, f"第 {document.page} 页")
        canvas.restoreState()

    @staticmethod
    def _display_time(value: Any) -> str:
        if not value:
            return datetime.now().astimezone().strftime("%Y-%m-%d %H:%M")
        text = str(value)
        try:
            return datetime.fromisoformat(text.replace("Z", "+00:00")).astimezone().strftime("%Y-%m-%d %H:%M")
        except ValueError:
            return text
