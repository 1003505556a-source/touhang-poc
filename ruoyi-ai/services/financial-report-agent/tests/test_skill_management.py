from __future__ import annotations

import shutil
import tempfile
import unittest
from pathlib import Path

from fund_agent.skill_management import SkillManager


PROJECT_ROOT = Path(__file__).resolve().parents[1]
SOURCE_SKILLS = PROJECT_ROOT / "skills"


class SkillManagementTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory(prefix="financial-skill-test-")
        self.skills_root = Path(self.temp.name) / "skills"
        shutil.copytree(SOURCE_SKILLS, self.skills_root)
        self.manager = SkillManager(self.skills_root / "financial-report-analysis")

    def tearDown(self) -> None:
        self.temp.cleanup()

    def test_crud_reorders_and_reloads_runtime_bundle(self) -> None:
        original = self.manager.list()
        payload = {
            "skillName": "financial-report-test-dimension",
            "title": "测试维度",
            "order": 8,
            "purpose": "验证文件型 Skill 管理与运行时热加载。",
            "pageKeywords": ["测试指标", "营业收入"],
            "instructions": "# 测试 Skill\n\n## 执行契约\n\n执行测试。\n",
            "config": {"metrics": ["测试指标"]},
        }
        created, bundle = self.manager.create(payload)
        self.assertEqual(8, created["order"])
        self.assertFalse(created["core"])
        self.assertTrue(created["deletable"])
        self.assertTrue(created["instructions"].startswith("---\nname: financial-report-test-dimension"))
        self.assertEqual(len(original) + 1, len(bundle.dimension_skills))
        self.assertEqual("financial-report-test-dimension", bundle.dimension_skills[7].name)
        self.assertIn("## 八、测试维度", bundle.report_template)

        payload.update({"title": "更新后的测试维度", "order": 10})
        updated, bundle = self.manager.update(payload["skillName"], payload)
        self.assertEqual(10, updated["order"])
        self.assertEqual("更新后的测试维度", bundle.dimension_skills[9].config["title"])

        bundle = self.manager.delete(payload["skillName"])
        self.assertEqual(len(original), len(bundle.dimension_skills))
        self.assertFalse((self.skills_root / payload["skillName"]).exists())
        self.assertEqual(
            list(range(1, len(original) + 1)),
            [item["order"] for item in self.manager.list()],
        )

    def test_core_skills_are_fixed_in_requirement_order_and_cannot_be_deleted(self) -> None:
        expected = [
            "financial-report-core-conclusion",
            "financial-report-profitability",
            "financial-report-operating-efficiency",
            "financial-report-cash-structure",
            "financial-report-solvency",
            "financial-report-roe",
            "financial-report-risk-assessment",
        ]
        rows = self.manager.list()
        self.assertEqual(expected, [row["skillName"] for row in rows[:7]])
        self.assertTrue(all(row["core"] and not row["deletable"] for row in rows[:7]))
        with self.assertRaisesRegex(ValueError, "核心 Skill 不允许删除"):
            self.manager.delete("financial-report-roe")

    def test_core_skill_can_be_modified_but_not_reordered(self) -> None:
        current = self.manager.get("financial-report-roe")
        payload = {
            "skillName": current["skillName"],
            "title": "ROE杜邦分析（已修改）",
            "order": current["order"],
            "purpose": current["purpose"],
            "pageKeywords": current["pageKeywords"],
            "instructions": current["instructions"],
            "config": current["config"],
        }
        updated, _ = self.manager.update(current["skillName"], payload)
        self.assertEqual("ROE杜邦分析（已修改）", updated["title"])
        payload["order"] = 7
        with self.assertRaisesRegex(ValueError, "执行顺序固定为 6"):
            self.manager.update(current["skillName"], payload)

    def test_rejects_unmanaged_or_invalid_skill_names(self) -> None:
        with self.assertRaises(ValueError):
            self.manager.get("../financial-report-profitability")
        with self.assertRaises(FileNotFoundError):
            self.manager.get("financial-report-not-found")


if __name__ == "__main__":
    unittest.main()
