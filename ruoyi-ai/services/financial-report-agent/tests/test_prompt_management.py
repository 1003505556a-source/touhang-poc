from __future__ import annotations

import shutil
import tempfile
import unittest
from pathlib import Path

from fund_agent.prompt_management import PromptManagementError, PromptManager


PROJECT_ROOT = Path(__file__).resolve().parents[1]
SOURCE_PROMPTS = PROJECT_ROOT / "prompts" / "financial-report"
class PromptManagementTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory(prefix="financial-prompt-test-")
        self.prompt_root = Path(self.temp.name) / "financial-report"
        shutil.copytree(SOURCE_PROMPTS, self.prompt_root)
        self.manager = PromptManager(self.prompt_root)

    def tearDown(self) -> None:
        self.temp.cleanup()

    def test_seed_prompt_is_global_policy_without_skill_binding(self) -> None:
        prompts = self.manager.list()
        self.assertEqual(2, len(prompts))
        analysis = next(item for item in prompts if item["promptType"] == "ANALYSIS")
        intent = next(item for item in prompts if item["promptType"] == "INTENT_ROUTER")
        self.assertTrue(analysis["enabled"])
        self.assertTrue(intent["enabled"])
        self.assertNotIn("skillNames", analysis)
        self.assertIn("Prompt 只控制全局角色", self.manager.active_content())
        self.assertNotIn("# 自定义分析维度执行指令", self.manager.active_content())
        intent_content = self.manager.active("INTENT_ROUTER")["content"]
        self.assertIn("给我做财务分析", intent_content)
        self.assertIn("这是财务报表吗", intent_content)

    def test_crud_and_active_prompt_switch(self) -> None:
        created = self.manager.create(
            {
                "promptId": "test-prompt",
                "name": "测试 Prompt",
                "description": "测试",
                "content": "# 测试内容",
                "enabled": True,
            }
        )
        self.assertTrue(created["enabled"])
        self.assertNotIn("skillNames", created)
        self.assertEqual("# 测试内容\n", self.manager.active_content())

        updated = self.manager.update(
            "test-prompt",
            {
                "promptId": "test-prompt",
                "name": "更新 Prompt",
                "description": "更新",
                "content": "# 更新内容",
                "enabled": True,
            },
        )
        self.assertEqual("更新 Prompt", updated["name"])
        self.assertEqual("# 更新内容\n", self.manager.active_content())

        self.manager.update(
            "gp-nine-dimension-standard",
            {
                "promptId": "gp-nine-dimension-standard",
                "name": "默认 Prompt",
                "description": "默认",
                "content": "# 默认内容",
                "enabled": True,
            },
        )
        self.manager.delete("test-prompt")
        self.assertEqual(2, len(self.manager.list()))

    def test_can_disable_and_reenable_the_active_prompt(self) -> None:
        current = self.manager.get("gp-nine-dimension-standard")
        current["enabled"] = False
        disabled = self.manager.update(current["promptId"], current)
        self.assertFalse(disabled["enabled"])
        self.assertIsNone(self.manager.active())
        self.assertEqual("", self.manager.active_content())

        current["enabled"] = True
        enabled = self.manager.update(current["promptId"], current)
        self.assertTrue(enabled["enabled"])
        self.assertEqual(current["content"], self.manager.active_content())

    def test_legacy_skill_binding_field_is_ignored(self) -> None:
        created = self.manager.create(
            {
                "promptId": "legacy-binding",
                "name": "兼容旧请求",
                "description": "测试",
                "content": "# 测试",
                "enabled": False,
                "skillNames": ["financial-report-not-found"],
            }
        )
        self.assertNotIn("skillNames", created)

    def test_prompt_types_switch_independently(self) -> None:
        original_analysis = self.manager.active("ANALYSIS")["promptId"]
        created = self.manager.create(
            {
                "promptId": "alternate-intent-router",
                "promptType": "INTENT_ROUTER",
                "name": "备用意图路由",
                "description": "测试",
                "content": "只返回 JSON",
                "enabled": True,
            }
        )
        self.assertTrue(created["enabled"])
        self.assertEqual("alternate-intent-router", self.manager.active("INTENT_ROUTER")["promptId"])
        self.assertEqual(original_analysis, self.manager.active("ANALYSIS")["promptId"])


if __name__ == "__main__":
    unittest.main()
