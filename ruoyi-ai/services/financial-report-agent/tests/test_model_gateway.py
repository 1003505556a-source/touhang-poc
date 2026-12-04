from types import SimpleNamespace
import unittest

from fund_agent.model_gateway import ModelGatewayClient


class ModelGatewayRoutingTest(unittest.TestCase):
    def setUp(self) -> None:
        self.gateway = ModelGatewayClient(SimpleNamespace(
            default_chat_model="qwen3.5-122b-a10b",
            qwen_model="qwen3.5-122b-a10b",
            qwen_api_key="qwen-key",
            qwen_base_url="https://dashscope.example/v1",
            qwen_timeout_seconds=300,
            deepseek_model="deepseek-v4-flash",
            deepseek_api_key="deepseek-key",
            deepseek_base_url="https://deepseek.example/v1",
            deepseek_timeout_seconds=240,
        ))

    def test_preserves_selected_qwen_model(self) -> None:
        endpoint = self.gateway.resolve("qwen3.5-27b")

        self.assertEqual("qwen", endpoint.provider)
        self.assertEqual("qwen3.5-27b", endpoint.model)

    def test_preserves_selected_deepseek_model(self) -> None:
        endpoint = self.gateway.resolve("deepseek-chat")

        self.assertEqual("deepseek", endpoint.provider)
        self.assertEqual("deepseek-chat", endpoint.model)

    def test_uses_default_model_only_when_request_is_blank(self) -> None:
        endpoint = self.gateway.resolve("")

        self.assertEqual("qwen3.5-122b-a10b", endpoint.model)


if __name__ == "__main__":
    unittest.main()
