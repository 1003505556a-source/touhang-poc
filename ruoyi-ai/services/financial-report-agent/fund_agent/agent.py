from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any, Dict, Iterator, List, Optional, Tuple

from .config import Settings
from .deepseek import DeepSeekClient, DeepSeekError
from .domain import DocumentPage, ParsedDocument
from .parsers import PDFParser
from .prompt_management import PromptManager
from .model_gateway import ModelGatewayClient
from .skill import DimensionSkill, SkillBundle
from .storage import Storage


class NotFinancialReportError(ValueError):
    pass


class FinancialReportAgent:
    def __init__(
        self,
        settings: Settings,
        storage: Storage,
        client: Optional[DeepSeekClient] = None,
        parser: Optional[PDFParser] = None,
        skill: Optional[SkillBundle] = None,
        prompt_manager: Optional[PromptManager] = None,
        model_gateway: Optional[ModelGatewayClient] = None,
    ):
        self.settings = settings
        self.storage = storage
        self.client = client or DeepSeekClient(settings)
        self.parser = parser or PDFParser(settings)
        self.skill = skill or SkillBundle.load(settings.skill_dir)
        self.prompt_manager = prompt_manager or PromptManager(settings.prompt_dir)
        self.model_gateway = model_gateway or ModelGatewayClient(settings)

    def _active_prompt_and_skills(
        self, instruction: str = ""
    ) -> Tuple[Optional[Dict[str, Any]], List[DimensionSkill]]:
        # Reload file-backed Skills before every report so direct configuration
        # edits cannot leave an analysis running with stale in-memory weights.
        self.skill = SkillBundle.load(self.settings.skill_dir)
        active_prompt = self.prompt_manager.active(PromptManager.ANALYSIS)
        selected_skills = self.skill.select_for_instruction(instruction)
        if not selected_skills:
            raise ValueError("当前没有可执行的财报分析 Skill。")
        return active_prompt, selected_skills

    def ingest(self, path: Path, original_name: str, conversation_id: str) -> Dict[str, Any]:
        # 上传阶段只执行一次完整多模态解析。后续意图判断、普通问答和财报
        # Skill 全部复用 upload_pages，禁止重复 OCR 或视觉模型调用。
        document = self.parser.parse(path, original_name)
        classification = self.skill.classify(document)
        visual_pages = [page.number for page in document.pages if "vision" in page.source]
        ocr_pages = [page.number for page in document.pages if "ocr" in page.source]
        visual_failures = self._visual_failure_pages(document.warnings)
        partial = bool(visual_failures) or any(
            "跳过" in warning and "视觉" in warning
            for warning in document.warnings
        )
        stored = self.storage.add_upload(
            conversation_id,
            {
                "original_name": original_name,
                "stored_path": str(path),
                "sha256": document.sha256,
                "size_bytes": document.size_bytes,
                "page_count": document.page_count,
                "extracted_chars": document.extracted_chars,
                "is_financial": classification.is_financial_report,
                "confidence": classification.confidence,
                "document_type": classification.document_type,
                "reasons": classification.reasons,
                "warnings": document.warnings,
                "parse_status": "PARTIAL" if partial else "READY",
                "metadata": {
                    "parser_version": "multimodal-v2",
                    "vision_model": self.settings.vision_model,
                    "ocr_pages": ocr_pages,
                    "vision_pages": visual_pages,
                    "vision_failed_pages": visual_failures,
                },
            },
        )
        self.storage.save_upload_pages(stored["id"], document.pages)
        self.storage.update_title_if_new(conversation_id, original_name.rsplit(".", 1)[0])
        return stored

    @staticmethod
    def _visual_failure_pages(warnings: List[str]) -> List[int]:
        result: List[int] = []
        for warning in warnings:
            if "视觉增强失败" not in warning:
                continue
            for value in re.findall(r"\d+", warning):
                number = int(value)
                if number not in result:
                    result.append(number)
        return result

    def document_context(self, upload_id: str, question: str, max_chars: int = 40_000) -> Dict[str, Any]:
        upload = self.storage.get_upload(upload_id)
        if not upload:
            raise FileNotFoundError("找不到上传文件。")
        pages = self.storage.get_upload_pages(upload_id)
        if not pages:
            raise ValueError("文档解析结果不存在，请重新解析。")
        normalized = re.sub(r"\s+", "", question or "")
        terms = {
            item for item in re.split(r"[，,。！？!?、；;：:\s]+", question or "")
            if len(item.strip()) >= 2
        }
        terms.update(
            normalized[index:index + 2]
            for index in range(max(0, len(normalized) - 1))
        )
        ranked = sorted(
            pages,
            key=lambda page: (
                -sum(str(page["text"]).count(term) for term in terms),
                int(page["page_number"]),
            ),
        )
        selected = ranked[: min(12, len(ranked))]
        selected.sort(key=lambda page: int(page["page_number"]))
        blocks: List[str] = []
        total = 0
        selected_numbers: List[int] = []
        for page in selected:
            block = (
                f"\n\n[第{page['page_number']}页｜来源：{page['source']}]\n"
                f"{str(page['text']).strip()}"
            )
            remaining = max_chars - total
            if remaining <= 0:
                break
            blocks.append(block[:remaining])
            total += min(len(block), remaining)
            selected_numbers.append(int(page["page_number"]))
        return {
            "document_id": upload_id,
            "original_name": upload["original_name"],
            "context": "".join(blocks).strip(),
            "selected_pages": selected_numbers,
            "warnings": upload.get("warnings") or [],
        }

    def classify_intent(
        self,
        upload_id: str,
        message: str,
        model_name: str,
        override: str = "",
    ) -> Dict[str, Any]:
        upload = self.storage.get_upload(upload_id)
        if not upload:
            raise FileNotFoundError("找不到上传文件。")
        active_prompt = self.prompt_manager.active(PromptManager.INTENT_ROUTER)
        intent_prompt = (
            str(active_prompt["content"])
            if active_prompt
            else PromptManager._DEFAULT_INTENT_PROMPT
        )
        allowed = {"FINANCIAL_ANALYSIS", "DOCUMENT_QA", "GENERAL_CHAT", "CLARIFY"}
        normalized_override = override.strip().upper()
        if normalized_override in allowed - {"CLARIFY"}:
            intent = normalized_override
            confidence = 1.0
            reason = "用户通过界面明确选择处理方式"
        else:
            payload = {
                "message": message.strip(),
                "document": {
                    "name": upload["original_name"],
                    "document_type": upload["document_type"],
                    "financial_eligible": bool(upload["is_financial"]),
                },
            }
            try:
                response = self.model_gateway.complete(
                    model_name or self.settings.default_chat_model,
                    [
                        {"role": "system", "content": intent_prompt},
                        {"role": "user", "content": json.dumps(payload, ensure_ascii=False)},
                    ],
                    thinking=False,
                    max_tokens=300,
                    temperature=0.0,
                )
                parsed = self._parse_intent_json(response.content)
                intent = str(parsed.get("intent") or "CLARIFY").upper()
                confidence = float(parsed.get("confidence") or 0.0)
                reason = str(parsed.get("reason") or "意图识别结果不完整")[:300]
            except Exception as exc:
                intent = "CLARIFY"
                confidence = 0.0
                reason = f"意图模型不可用：{type(exc).__name__}"
        if intent not in allowed or confidence < 0.75:
            intent = "CLARIFY"
        financial_eligible = bool(upload["is_financial"])
        clarification = ""
        if intent == "FINANCIAL_ANALYSIS" and not financial_eligible:
            route = "CLARIFY"
            clarification = "当前文档未识别到足够的财务报表数据，是否改为普通文档问答？"
        elif intent == "FINANCIAL_ANALYSIS":
            route = "FINANCIAL_REPORT"
        elif intent == "DOCUMENT_QA":
            route = "DOCUMENT_CHAT"
        elif intent == "GENERAL_CHAT":
            route = "GENERAL_CHAT"
        else:
            route = "CLARIFY"
            clarification = "您希望生成专业财报分析，还是只针对当前文档进行普通问答？"
        return {
            "intent": intent,
            "route": route,
            "confidence": max(0.0, min(confidence, 1.0)),
            "reason": reason,
            "prompt_id": active_prompt["promptId"] if active_prompt else "builtin-default",
            "prompt_updated_at": active_prompt["updatedAt"] if active_prompt else "",
            "financial_eligible": financial_eligible,
            "clarification": clarification,
        }

    @staticmethod
    def _parse_intent_json(content: str) -> Dict[str, Any]:
        text = (content or "").strip()
        text = re.sub(r"^```(?:json)?\s*|\s*```$", "", text, flags=re.IGNORECASE)
        start, end = text.find("{"), text.rfind("}")
        if start < 0 or end <= start:
            raise ValueError("意图模型未返回 JSON。")
        value = json.loads(text[start:end + 1])
        if not isinstance(value, dict):
            raise ValueError("意图模型返回格式无效。")
        return value

    def chat_stream(self, conversation_id: str, message: str) -> Iterator[Dict[str, Any]]:
        self.storage.add_message(conversation_id, "user", message)
        self.storage.update_title_if_new(conversation_id, message)
        messages: List[Dict[str, str]] = [
            {
                "role": "system",
                "content": (
                    "你是产业基金智能助手。用中文回答，重点服务投前尽调、投后风控和财务分析。"
                    "回答应专业、清晰、审慎；没有证据时明确说明，不编造数据。"
                    "若用户希望分析财报，请提示其上传 PDF 或 Word 并使用财报分析技能。"
                ),
            }
        ]
        messages.extend(self.storage.recent_messages(conversation_id, 18))
        pieces: List[str] = []
        usage: Dict[str, Any] = {}
        model = self.settings.deepseek_model
        for event in self.client.stream(messages, max_tokens=4096, temperature=0.35):
            if event["type"] == "token":
                pieces.append(event["content"])
                yield event
            elif event["type"] == "usage":
                usage = event.get("usage") or {}
                model = event.get("model") or model
        content = "".join(pieces).strip()
        saved = self.storage.add_message(
            conversation_id, "assistant", content, metadata={"model": model, "usage": usage}
        )
        yield {"type": "done", "message_id": saved["id"], "model": model, "usage": usage}

    def _prepare_analysis(self, upload_id: str, instruction: str = "") -> Tuple[Dict[str, Any], List[Dict[str, str]], Dict[str, Any]]:
        upload = self.storage.get_upload(upload_id)
        if not upload:
            raise FileNotFoundError("找不到上传文件。")
        if not upload["is_financial"]:
            reason = "；".join(upload.get("reasons") or [])
            raise NotFinancialReportError(f"该文件未被识别为财报，已停止分析。{reason}")
        cached_pages = self.storage.get_upload_pages(upload_id)
        if len(cached_pages) != upload["page_count"]:
            # 分析阶段绝不重新 OCR/视觉识别。旧数据或不完整缓存必须重新上传，
            # 从而保证每份文件只有上传阶段的一次多模态解析。
            raise ValueError("文档解析缓存不完整，请重新上传并等待解析完成。")
        document = ParsedDocument(
            path=Path(upload["stored_path"]),
            original_name=upload["original_name"],
            page_count=upload["page_count"],
            pages=[
                DocumentPage(
                    number=page["page_number"],
                    text=page["text"],
                    source=page["source"],
                )
                for page in cached_pages
            ],
            sha256=upload["sha256"],
            size_bytes=upload["size_bytes"],
            warnings=upload.get("warnings") or [],
        )
        active_prompt, selected_skills = self._active_prompt_and_skills(instruction)
        context, page_numbers = self.skill.build_analysis_context(
            document,
            self.settings.max_analysis_chars,
            self.settings.max_analysis_pages,
            dimension_skills=selected_skills,
        )
        dimension_prompts = self.skill.dimension_skill_prompts(selected_skills)
        dimension_count = len(selected_skills)
        managed_prompt = str(active_prompt["content"]) if active_prompt else ""
        managed_prompt_block = (
            f"后台当前启用的财报分析系统 Prompt：\n{managed_prompt}\n\n"
            if managed_prompt
            else ""
        )
        system_prompt = (
            f"你是产业基金 GP 的高级财务分析师。严格执行总编排 Skill 和{dimension_count}个独立维度 Skill。\n\n"
            f"{managed_prompt_block}"
            f"{self.skill.instructions}\n\n"
            f"{dimension_count}个独立维度 Agent Skill：\n"
            f"{dimension_prompts}\n\n"
            "输出模板：\n"
            f"{self.skill.report_template_for(selected_skills)}"
        )
        user_prompt = (
            f"请分析上传文件《{upload['original_name']}》。\n"
            f"文件共 {document.page_count} 页，识别类型为 {upload['document_type']}，"
            f"识别置信度 {upload['confidence']:.0%}。\n"
            f"用户补充要求：{instruction or '无'}\n\n"
            "以下内容带有真实页码标记。只能引用这些页码；重要数字后使用 `[第N页]`。"
            "若数据不足，写明“未披露/无法计算”。不要输出模板占位符。\n\n"
            f"{context}"
        )
        metadata = {
            "upload_id": upload_id,
            "conversation_id": upload["conversation_id"],
            "selected_pages": page_numbers,
            "total_pages": document.page_count,
            "classification_confidence": upload["confidence"],
            "document_type": upload["document_type"],
            "warnings": document.warnings,
            "agent_skills": self.skill.dimension_skill_metadata(selected_skills),
            "prompt": {
                "prompt_id": active_prompt["promptId"] if active_prompt else "",
                "name": active_prompt["name"] if active_prompt else "",
                "enabled": bool(active_prompt),
            },
        }
        return upload, [{"role": "system", "content": system_prompt}, {"role": "user", "content": user_prompt}], metadata

    def prepare_analysis(self, upload_id: str, instruction: str = "") -> Dict[str, Any]:
        """为 RuoYi 已选模型准备财报证据和 Agent Skill 提示词。"""
        upload, messages, metadata = self._prepare_analysis(upload_id, instruction)
        cached_pages = self.storage.get_upload_pages(upload_id)
        document = ParsedDocument(
            path=Path(upload["stored_path"]),
            original_name=upload["original_name"],
            page_count=upload["page_count"],
            pages=[
                DocumentPage(
                    number=page["page_number"],
                    text=page["text"],
                    source=page["source"],
                )
                for page in cached_pages
            ],
            sha256=upload["sha256"],
            size_bytes=upload["size_bytes"],
            warnings=upload.get("warnings") or [],
        )
        heading_names = ["一", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "十二"]
        prompt_metadata = metadata["prompt"]
        prompt_id = str(prompt_metadata.get("prompt_id") or "").strip()
        managed_prompt = ""
        if prompt_id:
            active_prompt = self.prompt_manager.get(prompt_id)
            managed_prompt = str(active_prompt["content"])
        managed_prompt_block = (
            f"后台当前启用的财报分析系统 Prompt：\n{managed_prompt}\n\n"
            if managed_prompt
            else ""
        )
        selected_names = {
            str(item["name"]) for item in metadata["agent_skills"]
        }
        selected_skills = [
            item for item in self.skill.dimension_skills if item.name in selected_names
        ]
        analysis_tasks: List[Dict[str, Any]] = []
        task_count = len(selected_skills)
        for task_order, skill in enumerate(selected_skills, start=1):
            context, selected_pages = self.skill.build_dimension_context(
                document,
                skill,
                self.settings.max_dimension_chars,
                self.settings.max_dimension_pages,
            )
            skill_order = int(skill.config["order"])
            title = str(skill.config["title"])
            heading_number = (
                heading_names[task_order - 1]
                if task_order <= len(heading_names)
                else str(task_order)
            )
            heading = f"## {heading_number}、{title}"
            section_contract = (
                f"只输出从 `{heading}` 开始的当前维度正文，不要输出其他维度。"
                "重要数字和判断后必须标注真实 `[\u7b2cN\u9875]`。"
                "正文控制在 1200 个中文字符以内，优先输出结论、关键指标和风险，不要重复证据原文。"
            )
            if task_order == 1:
                section_contract = (
                    f"先输出 `# {upload['original_name'].rsplit('.', 1)[0]} 专业财报分析`，"
                    f"再输出文件识别摘要和 `{heading}` 正文。"
                )
                if skill.name == "financial-report-core-conclusion":
                    scorecard_contract = skill.scorecard_contract()
                    section_contract += (
                        "核心结论必须包含历史核心指标、逐维度分项得分表、综合评分、"
                        "业绩质量、核心亮点、核心隐患和分析置信度，总长度控制在 1800 个中文字符以内。"
                        "分项得分表放在历史核心指标之后、投资亮点与隐患之前。"
                        "必须使用下方当前实时权重，不得沿用历史报告中的旧权重；即使篇幅紧张也不得省略分项得分表。"
                        "最终正文只使用中文指标全称和中文计算含义，不得输出英文字母简写、英文配置键或英文函数。"
                        "分项得分表只展示当前中文评分维度名称。"
                        f"\n\n{scorecard_contract}"
                    )
            if task_order == task_count:
                section_contract += (
                    "在风险矩阵和 ST 风险评级后，追加 `## 数据质量与口径说明`。"
                    if skill.name == "financial-report-risk-assessment"
                    else "在当前维度后追加 `## 数据质量与口径说明`。"
                )
            system_prompt = (
                "你是产业基金 GP 的高级财务分析师。当前只执行一个独立财报 Agent Skill。\n\n"
                f"{managed_prompt_block}"
                f"{skill.prompt_block()}\n\n输出合约：\n{section_contract}"
            )
            user_prompt = (
                f"文件：《{upload['original_name']}》，共 {document.page_count} 页，"
                f"识别类型 {upload['document_type']}，置信度 {upload['confidence']:.0%}。\n"
                f"用户要求：{instruction or '无'}\n"
                "只能使用下列证据中的数字和页码；数据不足时写“未披露/无法计算”。\n\n"
                f"{context}"
            )
            analysis_tasks.append({
                "id": skill.name,
                "title": title,
                "order": task_order,
                "skill_order": skill_order,
                "selected_pages": selected_pages,
                "messages": [
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": user_prompt},
                ],
            })
        return {
            "messages": messages,
            "analysis_tasks": analysis_tasks,
            "metadata": metadata,
            "upload": {
                "id": upload["id"],
                "conversation_id": upload["conversation_id"],
                "original_name": upload["original_name"],
                "page_count": upload["page_count"],
                "document_type": upload["document_type"],
                "confidence": upload["confidence"],
            },
        }

    def finalize_analysis(
        self,
        upload_id: str,
        instruction: str,
        content: str,
        model: str,
        usage: Optional[Dict[str, Any]] = None,
        metadata: Optional[Dict[str, Any]] = None,
    ) -> Dict[str, Any]:
        """保存由 RuoYi 模型中心调用模型后返回的最终分析报告。"""
        upload = self.storage.get_upload(upload_id)
        if not upload:
            raise FileNotFoundError("找不到上传文件。")
        if not upload["is_financial"]:
            raise NotFinancialReportError("该文件未被识别为财报，已停止分析。")
        clean_content = content.strip()
        if not clean_content:
            raise ValueError("模型未返回可用的财报分析内容。")
        clean_model = model.strip() or "RuoYi 已选模型"
        clean_usage = usage or {}
        final_metadata = dict(metadata or {})
        final_metadata.update(
            {
                "upload_id": upload_id,
                "conversation_id": upload["conversation_id"],
                "model": clean_model,
                "usage": clean_usage,
            }
        )
        user_content = instruction.strip() or f"请分析财报：{upload['original_name']}"
        self.storage.add_message(
            upload["conversation_id"], "user", user_content, metadata={"upload_id": upload_id}
        )
        report = self.storage.save_report(
            upload["conversation_id"], upload_id, clean_content, final_metadata
        )
        message = self.storage.add_message(
            upload["conversation_id"],
            "assistant",
            clean_content,
            kind="report",
            metadata={**final_metadata, "report_id": report["id"]},
        )
        return {
            "type": "done",
            "message_id": message["id"],
            "report_id": report["id"],
            "model": clean_model,
            "usage": clean_usage,
            "metadata": final_metadata,
        }

    def analysis_stream(self, upload_id: str, instruction: str = "") -> Iterator[Dict[str, Any]]:
        yield {"type": "stage", "key": "recognize", "label": "已确认财报类型与文件边界"}
        upload, messages, metadata = self._prepare_analysis(upload_id, instruction)
        yield {
            "type": "stage",
            "key": "evidence",
            "label": f"已选择 {len(metadata['selected_pages'])} 个高相关证据页",
        }
        yield {
            "type": "stage",
            "key": "skills",
            "label": f"已加载 {len(metadata['agent_skills'])} 个独立财报分析 Agent Skill",
        }
        yield {
            "type": "stage",
            "key": "reason",
            "label": f"模型正在执行{len(metadata['agent_skills'])}维财务与业务分析",
        }
        pieces: List[str] = []
        usage: Dict[str, Any] = {}
        model = self.settings.deepseek_model
        # Report generation must reserve the completion budget for visible output.
        # Some reasoning models can consume the whole max_tokens allowance as
        # hidden reasoning and return an empty report when thinking is enabled.
        for event in self.client.stream(messages, thinking=False, max_tokens=12000, temperature=0.15):
            if event["type"] == "token":
                pieces.append(event["content"])
                yield event
            elif event["type"] == "usage":
                usage = event.get("usage") or {}
                model = event.get("model") or model
        content = "".join(pieces).strip()
        if not content:
            raise DeepSeekError("DeepSeek 未生成报告正文，请稍后重试。")
        yield self.finalize_analysis(upload_id, instruction, content, model, usage, metadata)
