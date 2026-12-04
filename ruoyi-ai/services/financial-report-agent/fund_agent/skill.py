from __future__ import annotations

import json
import math
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from .domain import Classification, ParsedDocument


SCORE_DIMENSION_LABELS = {
    "profitability": "盈利能力",
    "operating_efficiency": "资产运营效率",
    "cash_quality_and_structure": "现金流与财务结构",
    "solvency": "偿债能力",
    "roe_quality": "净资产收益率杜邦分析",
    "risk": "分级风险提示",
    "expense_control": "费用管控弹性",
    "asset_quality": "资产质量与估值",
}


@dataclass(frozen=True)
class DimensionSkill:
    name: str
    root: Path
    instructions: str
    config: Dict[str, Any]

    @classmethod
    def load(cls, root: Path, expected_name: str) -> "DimensionSkill":
        config_path = root / "references" / "dimension.json"
        instructions_path = root / "SKILL.md"
        if not instructions_path.is_file() or not config_path.is_file():
            raise ValueError(f"维度 Skill 不完整: {expected_name}")
        config = json.loads(config_path.read_text(encoding="utf-8"))
        configured_name = str(config.get("skill_name") or "").strip()
        if configured_name != expected_name or root.name != expected_name:
            raise ValueError(f"维度 Skill 名称不一致: {expected_name}")
        return cls(
            name=expected_name,
            root=root,
            instructions=instructions_path.read_text(encoding="utf-8"),
            config=config,
        )

    def prompt_block(self) -> str:
        config = json.dumps(self.config, ensure_ascii=False, indent=2)
        return (
            f"## 独立 Agent Skill {self.config['order']}：{self.config['title']}"
            f"（${self.name}）\n\n{self.runtime_instructions()}\n\n结构化执行配置：\n{config}"
        )

    def runtime_instructions(self) -> str:
        """Strip Codex discovery frontmatter before sending a Skill to the model."""
        text = self.instructions.strip()
        if text.startswith("---"):
            parts = text.split("---", 2)
            if len(parts) == 3:
                return parts[2].strip()
        return text

    def scorecard_contract(self) -> str:
        """Build a mandatory score table from the Skill's current live weights."""
        weights = self.config.get("评分权重")
        if not isinstance(weights, dict) or not weights:
            # Backward compatibility for older Skill configurations.
            weights = self.config.get("score_weights")
        if not isinstance(weights, dict) or not weights:
            return ""
        rows: List[str] = []
        total_weight = 0.0
        configured_labels = self.config.get("score_weight_labels")
        labels = configured_labels if isinstance(configured_labels, dict) else {}
        for key, raw_weight in weights.items():
            if isinstance(raw_weight, bool) or not isinstance(raw_weight, (int, float)):
                raise ValueError(f"评分权重必须为数字: {key}")
            weight = float(raw_weight)
            if not math.isfinite(weight) or weight <= 0:
                raise ValueError(f"评分权重必须大于0: {key}")
            total_weight += weight
            label = str(labels.get(key) or SCORE_DIMENSION_LABELS.get(key) or key)
            rows.append(f"| {label} | {weight:g} | {{0—10或无法评分}} | {{加权贡献}} | {{依据与扣分原因}} |")
        return "\n".join(
            [
                "### 分项得分表（强制输出）",
                "",
                "必须逐行输出下表中的全部评分维度，不得省略、合并、改名或沿用旧权重：",
                "",
                "| 评分维度 | 配置权重 | 原始评分 | 加权贡献 | 主要依据/扣分原因 |",
                "| --- | ---: | ---: | ---: | --- |",
                *rows,
                f"| **合计** | **{total_weight:g}** | — | **{{综合财务得分}}/10** | {{可用权重覆盖率与置信度}} |",
                "",
                "计算规则：加权贡献=原始评分/10×配置权重；综合财务得分="
                "有效维度加权贡献合计/有效维度权重合计×10。",
                "数据不足的维度必须保留该行，原始评分写“无法评分”，加权贡献写“—”，"
                "并从有效权重中剔除；不得按满分处理。",
                "表格合计、正文中的综合财务得分和全文末尾总分必须完全一致。",
            ]
        )


@dataclass(frozen=True)
class SkillBundle:
    root: Path
    instructions: str
    dimension_skills: List[DimensionSkill]
    core_skill_names: List[str]
    recognition: Dict[str, Any]
    report_template: str

    @classmethod
    def load(cls, root: Path) -> "SkillBundle":
        skill_names = json.loads(
            (root / "references" / "dimension-skills.json").read_text(encoding="utf-8")
        )
        core_skill_names = json.loads(
            (root / "references" / "core-skills.json").read_text(encoding="utf-8")
        )
        if not isinstance(skill_names, list) or not skill_names:
            raise ValueError("财报维度 Skill 清单为空。")
        if not isinstance(core_skill_names, list) or len(core_skill_names) != 7:
            raise ValueError("财报核心 Skill 清单必须包含 7 项。")
        if skill_names[: len(core_skill_names)] != core_skill_names:
            raise ValueError("7 个核心 Skill 必须按需求顺序位于编排清单最前。")
        dimension_skills = [
            DimensionSkill.load(root.parent / str(name), str(name)) for name in skill_names
        ]
        orders = [int(item.config.get("order", 0)) for item in dimension_skills]
        if orders != list(range(1, len(dimension_skills) + 1)):
            raise ValueError("财报维度 Skill 顺序必须从 1 连续编号。")
        if len({item.name for item in dimension_skills}) != len(dimension_skills):
            raise ValueError("财报维度 Skill 清单存在重复项。")
        return cls(
            root=root,
            instructions=(root / "SKILL.md").read_text(encoding="utf-8"),
            dimension_skills=dimension_skills,
            core_skill_names=[str(name) for name in core_skill_names],
            recognition=json.loads((root / "references" / "recognition-rules.json").read_text(encoding="utf-8")),
            # Dimensions are editable at runtime. Building the outline from the
            # active ordered bundle keeps all analysis paths in sync with CRUD.
            report_template=cls._build_report_template(dimension_skills),
        )

    @staticmethod
    def _build_report_template(dimension_skills: List[DimensionSkill]) -> str:
        numerals = ["一", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "十二"]
        sections = [
            "# {公司名称} {报告期} 专业财报分析",
            "",
            "> 文件识别：{文档类型} · 识别置信度 {识别置信度} · 分析覆盖 {引用页数}/{总页数} 页",
        ]
        for index, skill in enumerate(dimension_skills):
            number = numerals[index] if index < len(numerals) else str(index + 1)
            sections.extend(
                [
                    "",
                    f"## {number}、{skill.config['title']}",
                    "",
                    str(skill.config.get("purpose") or "严格执行当前独立 Agent Skill 的分析契约。"),
                ]
            )
        sections.extend(
            [
                "",
                "## 数据质量与口径说明",
                "",
                "列明单位、合并/母公司口径、OCR 页、缺失数据、冲突数据与不能验证的事项。",
            ]
        )
        return "\n".join(sections)

    @property
    def dimensions(self) -> List[Dict[str, Any]]:
        return [item.config for item in self.dimension_skills]

    def dimension_skill_prompts(
        self, dimension_skills: Optional[List[DimensionSkill]] = None
    ) -> str:
        selected = dimension_skills if dimension_skills is not None else self.dimension_skills
        return "\n\n---\n\n".join(item.prompt_block() for item in selected)

    def dimension_skill_metadata(
        self, dimension_skills: Optional[List[DimensionSkill]] = None
    ) -> List[Dict[str, Any]]:
        selected = dimension_skills if dimension_skills is not None else self.dimension_skills
        return [
            {
                "name": item.name,
                "title": item.config["title"],
                "order": item.config["order"],
                "core": item.name in self.core_skill_names,
            }
            for item in selected
        ]

    def report_template_for(self, dimension_skills: List[DimensionSkill]) -> str:
        return self._build_report_template(dimension_skills)

    def select_for_instruction(self, instruction: str) -> List[DimensionSkill]:
        """Route a focused user question to the matching dimension Skills.

        A generic report request keeps the full ordered bundle. A question that
        explicitly mentions a dimension title or one of its configured trigger
        keywords only executes the matched dimensions.
        """
        normalized = re.sub(r"[\s，,。！？!?、；;：:]", "", instruction or "").lower()
        if not normalized:
            return list(self.dimension_skills)

        full_report_intents = (
            "全面分析",
            "完整分析",
            "综合分析财报",
            "生成财报分析报告",
            "分析整份财报",
        )
        if any(intent in normalized for intent in full_report_intents):
            return list(self.dimension_skills)

        selected: List[DimensionSkill] = []
        for skill in self.dimension_skills:
            terms = [
                str(skill.config.get("title") or ""),
                *[str(item) for item in skill.config.get("trigger_keywords", [])],
            ]
            if any(
                (term_normalized := re.sub(r"[\s，,。！？!?、；;：:]", "", term).lower())
                and term_normalized in normalized
                for term in terms
            ):
                selected.append(skill)
        return selected or list(self.dimension_skills)

    def build_dimension_context(
        self,
        document: ParsedDocument,
        skill: DimensionSkill,
        max_chars: int,
        max_pages: int,
    ) -> Tuple[str, List[int]]:
        """Select a compact, dimension-specific evidence packet for one child Skill."""
        keywords = list(skill.config.get("page_keywords", []))
        scored: List[Tuple[int, int, str]] = []
        for page in document.pages:
            compact = re.sub(r"\s+", "", page.text)
            score = sum(1 for word in keywords if word in compact)
            if page.number == 1:
                score += 1
            scored.append((score, page.number, page.text))
        scored.sort(key=lambda item: (-item[0], item[1]))
        return self._bounded_context(scored, max_chars, max_pages)

    @staticmethod
    def _bounded_context(
        scored: List[Tuple[int, int, str]],
        max_chars: int,
        max_pages: int,
    ) -> Tuple[str, List[int]]:
        chosen: List[Tuple[int, str]] = []
        used = 0
        for score, number, page_text in scored:
            if len(chosen) >= max(1, max_pages):
                break
            if not page_text.strip() or (score <= 0 and chosen):
                continue
            block_size = len(page_text) + 24
            if used + block_size > max_chars and chosen:
                continue
            if block_size > max_chars:
                page_text = page_text[: max(0, max_chars - 24)]
                block_size = len(page_text) + 24
            chosen.append((number, page_text))
            used += block_size
            if used >= max_chars:
                break
        chosen.sort(key=lambda item: item[0])
        return "\n\n".join(
            f"[第{number}页]\n{page_text}" for number, page_text in chosen
        ), [number for number, _ in chosen]

    def classify(self, document: ParsedDocument) -> Classification:
        sample = document.full_text[:180000]
        normalized = re.sub(r"\s+", "", sample).lower()
        filename = document.original_name.lower()
        matched: List[str] = []
        score = 0.0

        for signal in self.recognition["strong_signals"]:
            if signal.lower() in normalized:
                matched.append(signal)
                score += 1.8
        for signal in self.recognition["supporting_signals"]:
            if signal.lower() in normalized:
                matched.append(signal)
                score += 0.55
        filename_matches = [item for item in self.recognition["filename_signals"] if item.lower() in filename]
        score += min(2.0, len(filename_matches) * 1.0)
        matched.extend(filename_matches)
        penalty_matches = [item for item in self.recognition["negative_signals"] if item.lower() in normalized]
        score -= min(3.0, len(penalty_matches) * 0.8)

        statement_hits = sum(1 for name in ["资产负债表", "利润表", "现金流量表"] if name in normalized)
        if statement_hits >= 2:
            score += 2.2
        has_financial_metrics = sum(
            1 for item in ["营业收入", "净利润", "总资产", "经营活动产生的现金流量"] if item in normalized
        ) >= 2
        needs_ocr = document.extracted_chars < max(500, document.page_count * 45)
        threshold = float(self.recognition.get("acceptance_score", 5.0))
        is_report = (score >= threshold and (statement_hits >= 1 or has_financial_metrics)) or (
            needs_ocr and score >= threshold + 1.0
        )
        confidence = 1.0 / (1.0 + math.exp(-0.72 * (score - threshold)))
        confidence = round(max(0.03, min(0.99, confidence)), 2)

        reasons: List[str] = []
        if is_report:
            reasons.append(f"命中 {len(set(matched))} 个财报特征，综合识别得分 {score:.1f}。")
            if statement_hits:
                reasons.append(f"识别到 {statement_hits} 张核心财务报表。")
        else:
            reasons.append(f"财报特征不足，综合识别得分 {score:.1f}，低于阈值 {threshold:.1f}。")
            if penalty_matches:
                reasons.append("文档更接近业务材料或方案文档，而非企业财务报告。")
        if needs_ocr:
            reasons.append("可提取文本偏少，文件可能包含扫描页；识别置信度受限。")

        document_type = "企业财务报告" if is_report else "非财报文件"
        if is_report and "审计报告" in normalized:
            document_type = "审计/年度财务报告"
        return Classification(
            is_financial_report=is_report,
            confidence=confidence,
            document_type=document_type,
            reasons=reasons,
            matched_signals=sorted(set(matched))[:20],
            needs_ocr=needs_ocr,
        )

    def build_analysis_context(
        self,
        document: ParsedDocument,
        max_chars: int,
        max_pages: int = 36,
        dimension_skills: Optional[List[DimensionSkill]] = None,
    ) -> Tuple[str, List[int]]:
        selected = dimension_skills if dimension_skills is not None else self.dimension_skills
        dimensions = [item.config for item in selected]
        keywords: List[str] = []
        for dimension in dimensions:
            keywords.extend(dimension.get("page_keywords", []))
        scored = []
        for page in document.pages:
            compact = re.sub(r"\s+", "", page.text)
            score = sum(1 for word in keywords if word in compact)
            if page.number <= 5:
                score += 3
            scored.append((score, page.number, page.text, compact))
        scored.sort(key=lambda item: (-item[0], item[1]))

        # 先为每个独立维度保留高相关页，再用全局相关度补齐。这样即使
        # 压缩了证据预算，也不会只剩下利润表而丢掉偿债或风险页。
        page_by_number = {number: (score, text, compact) for score, number, text, compact in scored}
        priority_numbers: List[int] = []

        def add_priority(number: int) -> None:
            if number not in priority_numbers:
                priority_numbers.append(number)

        for number in sorted(page_by_number):
            if number <= 3:
                add_priority(number)
        for dimension in dimensions:
            dimension_keywords = dimension.get("page_keywords", [])
            dimension_pages = sorted(
                (
                    (sum(1 for word in dimension_keywords if word in compact), number)
                    for number, (_, _, compact) in page_by_number.items()
                ),
                key=lambda item: (-item[0], item[1]),
            )
            for dimension_score, number in dimension_pages[:2]:
                if dimension_score > 0:
                    add_priority(number)
        for _, number, _, _ in scored:
            add_priority(number)

        chosen: List[Tuple[int, str]] = []
        ordered_scored: List[Tuple[int, int, str]] = []
        for number in priority_numbers:
            score, page_text, _ = page_by_number[number]
            ordered_scored.append((score, number, page_text))
        return self._bounded_context(ordered_scored, max_chars, max_pages)
