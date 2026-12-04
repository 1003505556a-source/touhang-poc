---
name: draft-cn-bond-chapter-six
description: Draft, refresh, review, and validate Chapter 6 “发行人主要财务状况/企业主要财务情况” of a Chinese non-financial enterprise debt financing instrument prospectus from a prior prospectus and newly supplied audit reports, interim statements, PDF scans, DOCX files, and Excel working papers. Use for PPN/定向募集说明书 and public CP/MTN/SCP continuation or first-issue workflows that require period roll-forward, audit opinion and accounting-policy disclosure, consolidated and parent statements, financial analysis, interest-bearing debt, related parties, contingencies, restricted assets, field-level sourcing, and cross-table reconciliation.
---

# 撰写债务融资工具募集说明书第六章

## 原则

把上期募集说明书只当作结构、措辞和历史数据的参考。把本期审计报告、最近一期财务报表及经核验的专项底稿作为本期事实来源。不得把上期年度、日期、意见类型、主体名称、金额或原因直接滚入新稿。

对每个披露数字保留“文件—页码/工作表—行列/表名—期间—口径—单位—原值—换算值”的证据链。证据缺失、冲突或 OCR 不确定时标记待补，不得猜测或用旧值替代。

## 必读参考

按任务加载以下文件：

- 开始任何项目先读 [workflow-and-gates.md](references/workflow-and-gates.md) 与 [source-and-period-rules.md](references/source-and-period-rules.md)。
- 设计目录或判断固定/条件内容时读 [chapter-structure.md](references/chapter-structure.md)。
- 生成或核对表格时读 [table-rules.md](references/table-rules.md)。该文件覆盖上期第六章全部 65 张编号表及首次执行准则过渡表。
- 撰写分析段落和计算指标时读 [narrative-and-formulas.md](references/narrative-and-formulas.md)。
- 判断法规、会计准则或 PPN/公开发行期间要求时读 [regulatory-baseline.md](references/regulatory-baseline.md)，并重新访问其中官方入口确认是否更新。
- 交付前读 [quality-checks.md](references/quality-checks.md)。

## 执行流程

1. **识别发行类型和基准日。** 确认公开或定向、首次或续发、完整募集说明书或补充募集说明书、募集说明书拟签署日。未确认时从文件名、上期模板和注册文件判断；无法判断则同时列出两套期间要求并停止生成最终稿。
2. **盘点材料。** 建立文件清单，识别 DOCX、可检索 PDF、扫描 PDF、Excel、外部官方规则和缺失文件。扫描页必须 OCR；抽取后保留页码和图像复核点。
3. **抽取上期结构。** 可运行 `scripts/extract_docx_chapter.py` 提取第六章的段落与表格顺序。只复用当前规则仍要求且本期事实仍适用的槽位。
4. **确定报告期。** 先明确拟签署日、发行类型和目标报告期，逐期检查正式底稿覆盖。发现官网已披露更新年度或中期时，记录公告并提示补件，项目确认适用期间后再纳入。不能把报告出具年份写成财务所属年度，也不能以模板年份替代本期。
5. **建立事实台账。** 先取三张主表，再取附注明细和专项底稿。为每个事实记录合并/母公司口径、期末/发生额口径、审计状态和单位。对扫描数字做跨期与算术复核。
6. **执行适用性判断。** 逐项判断会计政策过渡表、合并范围变化表、明细表、重大变动分析、非标准审计意见、预计亏损、或有事项和重大事项是否适用。条件不满足时删表并重排表号；不要保留空表。
7. **生成章节。** 先写开头口径声明和第一节，再写历史三表、财务分析、有息债务、关联交易、或有事项、受限资产及其他重大事项。维持上期文风，但原因说明必须来自本期证据。
8. **勾稽和审阅。** 执行会计等式、跨年、跨表、明细与总额、单位换算、百分比、表号、日期和全文一致性检查。对无法闭合的差异输出异常，不得用手工平差掩盖。
9. **形成交付。** 输出第六章正文、证据台账、缺失/冲突清单和校验报告。若用户要求 DOCX，沿用上期文档样式并按文档处理规范逐页渲染检查。

## 工具

- `scripts/extract_docx_chapter.py`：按正则提取 DOCX 中有序段落与表格。
- `scripts/ocr_pdf_pages.py`：对选定扫描 PDF 页执行 OCR。表格细字可用 `--pages 1 --dpi 288 --clip .08 .285 .91 .34 --positions`，按实际页面修改裁切范围；保留原页及识别位置供人工核对。需 PyMuPDF 和 RapidOCR。
- `scripts/inspect_xlsx.py`：只读盘点 Excel 工作表、维度、表头、公式错误和重复行候选。
- `scripts/validate_manifest.py`：校验证据台账字段、期间、单位和来源完整性。
- `scripts/audit_draft.py`：检查草稿中的占位符、陈旧年份、必需标题、表号连续性及数值证据覆盖。

## 不得自动完成的事项

- 本期底稿缺页、难以辨读或缺少所需期间时，按《来源优先级与期间规则》查询官方披露。撰写端仅使用已经导入项目的证据，搜索标题、摘要和引用到的历史示例不能直接入稿。
- 不依据上期说明书推断本期“无诉讼、无担保、无理财、无会计变更”。“无”也必须有本期审计附注或发行人书面确认。
- 不把附表明细求和凌驾于审计报告总额；明细有重复、合计行或公式错误时先清洗并报告差异。
- 不把面值、账面余额、摊余成本、借款金额、借款余额、担保余额混为同一口径。
- 不在报告期中期数据与全年数据之间直接计算同比/环比，除非分母期间可比并明确说明。
