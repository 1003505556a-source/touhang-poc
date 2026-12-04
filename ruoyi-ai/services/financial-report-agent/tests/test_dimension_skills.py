from __future__ import annotations

import json
import unittest
from pathlib import Path

from fund_agent.skill import SkillBundle


PROJECT_ROOT = Path(__file__).resolve().parents[1]
ORCHESTRATOR_ROOT = PROJECT_ROOT / "skills" / "financial-report-analysis"
EXPECTED_CORE_SKILLS = [
    "financial-report-core-conclusion",
    "financial-report-profitability",
    "financial-report-operating-efficiency",
    "financial-report-cash-structure",
    "financial-report-solvency",
    "financial-report-roe",
    "financial-report-risk-assessment",
]


class DimensionSkillsTest(unittest.TestCase):
    def setUp(self) -> None:
        self.bundle = SkillBundle.load(ORCHESTRATOR_ROOT)

    def test_loads_independent_skills_in_registry_order(self) -> None:
        expected = json.loads(
            (ORCHESTRATOR_ROOT / "references" / "dimension-skills.json").read_text(
                encoding="utf-8"
            )
        )
        self.assertEqual(expected, [item.name for item in self.bundle.dimension_skills])
        self.assertEqual(
            list(range(1, len(expected) + 1)),
            [item.config["order"] for item in self.bundle.dimension_skills],
        )
        self.assertEqual(len(expected), len(self.bundle.dimensions))
        self.assertEqual(EXPECTED_CORE_SKILLS, self.bundle.core_skill_names)
        self.assertEqual(EXPECTED_CORE_SKILLS, expected[:7])

    def test_every_skill_has_contract_config_and_ui_metadata(self) -> None:
        for skill in self.bundle.dimension_skills:
            with self.subTest(skill=skill.name):
                self.assertIn("## 执行契约", skill.instructions)
                self.assertIn("## 输出校验", skill.instructions)
                self.assertTrue(skill.config["title"])
                self.assertTrue(skill.config["purpose"])
                self.assertTrue(skill.config["page_keywords"])
                ui_metadata = skill.root / "agents" / "openai.yaml"
                self.assertTrue(ui_metadata.is_file())
                self.assertIn(f"${skill.name}", ui_metadata.read_text(encoding="utf-8"))

    def test_prompt_contains_each_skill_once_and_structured_configuration(self) -> None:
        prompt = self.bundle.dimension_skill_prompts()
        self.assertNotIn("description: Analyze enterprise", prompt)
        for skill in self.bundle.dimension_skills:
            with self.subTest(skill=skill.name):
                self.assertEqual(1, prompt.count(f"（${skill.name}）"))
                self.assertIn(json.dumps(skill.config, ensure_ascii=False, indent=2), prompt)

    def test_report_template_contains_all_registered_dimension_sections(self) -> None:
        headings = [
            line for line in self.bundle.report_template.splitlines()
            if line.startswith("## ") and "数据质量" not in line
        ]
        self.assertEqual(len(self.bundle.dimension_skills), len(headings))
        for dimension, heading in zip(self.bundle.dimensions, headings):
            self.assertIn(dimension["title"], heading)

    def test_metadata_marks_exactly_seven_core_skills(self) -> None:
        metadata = self.bundle.dimension_skill_metadata()
        self.assertEqual(EXPECTED_CORE_SKILLS, [item["name"] for item in metadata if item["core"]])
        self.assertTrue(all(not item["core"] for item in metadata[7:]))

    def test_routes_profitability_question_to_profitability_skill(self) -> None:
        selected = self.bundle.select_for_instruction("他的整体盈利能力是多少？")
        self.assertEqual(
            ["financial-report-profitability"],
            [item.name for item in selected],
        )

    def test_generic_analysis_request_keeps_all_skills(self) -> None:
        selected = self.bundle.select_for_instruction("请全面分析这份财报")
        self.assertEqual(self.bundle.dimension_skills, selected)

    def test_roe_core_skill_defines_dupont_formulas(self) -> None:
        by_name = {item.name: item for item in self.bundle.dimension_skills}
        roe = by_name["financial-report-roe"]
        self.assertIn("杜邦三因子拆解计算器", roe.config["tools"])
        self.assertIn("杜邦ROE", "".join(roe.config["formulas"]))

    def test_core_scorecard_contract_tracks_current_live_weights(self) -> None:
        by_name = {item.name: item for item in self.bundle.dimension_skills}
        core = by_name["financial-report-core-conclusion"]
        weights = core.config["评分权重"]
        contract = core.scorecard_contract()

        self.assertAlmostEqual(10.0, sum(float(value) for value in weights.values()))
        self.assertIn("分项得分表（强制输出）", contract)
        self.assertIn("不得省略、合并、改名或沿用旧权重", contract)
        for key, weight in weights.items():
            with self.subTest(key=key):
                marker = f"| {key} | {float(weight):g} |"
                self.assertEqual(1, contract.count(marker))
        self.assertIn("| **合计** | **10** |", contract)

    def test_core_skill_forbids_internal_abbreviations_in_visible_output(self) -> None:
        by_name = {item.name: item for item in self.bundle.dimension_skills}
        core = by_name["financial-report-core-conclusion"]
        rules = core.config["输出语言规范"]

        self.assertTrue(rules["仅使用中文指标全称"])
        self.assertIn("不设置字母代号", rules["判断条件表达"])
        self.assertIn("不得展示英文字母简写", rules["禁止事项"])
        self.assertIn("直接使用中文指标全称", core.instructions)

    def test_additional_calculation_skills_define_formulas_and_warning_rules(self) -> None:
        by_name = {item.name: item for item in self.bundle.dimension_skills}
        core = by_name["financial-report-core-conclusion"]
        revenue_quality = by_name["financial-report-revenue-quality-concentration"]
        capital_allocation = by_name["financial-report-capital-allocation-growth"]

        # 费用管控和资产质量作为核心结论的评分维度保留，不再注册为独立分析 Skill。
        self.assertIn("费用管控弹性", core.config["评分权重"])
        self.assertIn("资产质量与估值", core.config["评分权重"])
        self.assertNotIn("financial-report-asset-quality-valuation", by_name)
        self.assertIn("客户集中度计算器", revenue_quality.config["tools"])
        self.assertIn("前五大客户集中度", "".join(revenue_quality.config["formulas"]))
        self.assertIn("资本产出效率计算器", capital_allocation.config["tools"])
        self.assertIn("自由现金流代理值", "".join(capital_allocation.config["formulas"]))


if __name__ == "__main__":
    unittest.main()
