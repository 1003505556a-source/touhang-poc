---
name: draft-cn-bond-chapter-two-risk
description: Draft, refresh, review, and validate Chapter 2 “风险提示及说明” of Chinese non-financial enterprise debt financing instrument prospectuses from a prior prospectus and current audit reports, interim statements, debt/guarantee/restricted-asset/project working papers, issuer confirmations, and official rules. Use for PPN/定向募集说明书 and public CP/MTN/SCP workflows that require instrument investment risks, issuer financial/operating/management/policy risks, product-specific risks, evidence-triggered inclusion, current-period quantification, materiality ranking, stale-risk removal, and cross-chapter reconciliation.
---

# 撰写第二章风险提示及说明

## 核心原则

把上期募集说明书作为风险候选库、章节结构和文风参考，不把它当作本期事实来源。每个本期风险必须同时回答：发生风险的事实是什么、证据来自哪里、风险如何传导、可能产生什么不利后果、截至什么日期仍然成立。

遵循重要性原则，先筛选再撰写。不得为了“章节完整”保留已经消失、缺乏证据或仅适用于旧期间的风险；不得因为风险名称在旧稿中不存在就漏掉本期新增的重大风险。

所有可量化风险均采用最新已审计年度和最新一期数据。无法量化时进行针对性定性描述，并说明证据边界。仅能披露已经采取且有证据的应对措施，不得编造未来安排来弱化风险。

## 必读参考

- 开始项目先读 [workflow-and-gates.md](references/workflow-and-gates.md) 与 [chapter-structure.md](references/chapter-structure.md)。
- 建立候选风险库和决定是否披露时读 [risk-taxonomy-and-triggers.md](references/risk-taxonomy-and-triggers.md)。
- 逐字段取数时读 [evidence-and-field-rules.md](references/evidence-and-field-rules.md)。
- 判断监管口径与产品特有风险时读 [regulatory-baseline.md](references/regulatory-baseline.md)，并重新访问官方入口确认是否更新。
- 生成段落时读 [drafting-rules.md](references/drafting-rules.md)。
- 使用本次宁海城投材料时读 [poc-findings.md](references/poc-findings.md)。
- 交付前读 [quality-checks.md](references/quality-checks.md)。

## 执行流程

1. **确认任务边界。** 明确公开或定向、工具品种、基础或续发募集说明书、有无担保/增信/含权条款、拟签署日、财务报告期和本次只生成第二章还是联动重要提示。
2. **盘点输入。** 标记上期说明书、审计报告、最新一期报表、债务及到期分布、担保和受限资产、项目与业务、诉讼处罚和合规、关联方、评级/市场、发行条款、募集资金用途、发行人确认、官方政策等证据角色。
3. **抽取旧稿。** 运行 `scripts/extract_docx_chapter.py` 提取旧第二章，拆成风险名称、旧数据、旧期间、风险原因、后果、旧措施。旧数据和旧结论全部标为待更新。
4. **建立候选库。** 以监管分类、旧稿、最新底稿异常、跨章节重大事项和产品条款五路并集生成候选风险，不得只从旧稿复制。
5. **建立证据台账。** 每个候选风险按 `evidence-and-field-rules.md` 记录指标、期间、口径、来源定位、趋势、阈值、反向证据、状态和目标段落。运行 `scripts/validate_risk_manifest.py`。
6. **执行披露判断。** 将候选风险标为 `INCLUDE`、`CONDITIONAL`、`OMIT` 或 `BLOCKED_MISSING_EVIDENCE`。`INCLUDE` 必须有本期事实和后果链；`OMIT` 必须有不适用理由；缺关键资料不得擅自归入 `OMIT`。
7. **排序与去重。** 每类按重要性排序。合并同一根因、相同指标或相同后果的风险；对外担保通常放财务风险，子公司治理放管理风险，避免同一事实重复铺陈。
8. **撰写。** 固定生成投资风险；发行人风险按适用性生成财务、经营、管理、政策和特有风险。每段采用“事实—量化—变化/集中度—传导—不利后果—已采取措施（如有）”结构。
9. **跨章核对。** 与第一章重要提示、第五章业务、第六章财务和有息债务、第七章资信及违约记录、发行条款和增信安排逐项一致。
10. **终检。** 运行 `scripts/audit_risk_draft.py`，再完成 `quality-checks.md`。关键数值、风险状态、政策有效性或产品条款缺失时只交付演示稿和问题清单。

## 输出

- 可直接并入募集说明书的第二章正文；
- `risk-evidence-manifest.json`：逐风险、逐指标、逐来源证据台账；
- `risk-decision-matrix.md`：候选风险的纳入、条件纳入、剔除及理由；
- `risk-issues.md`：资料缺口、冲突、低置信 OCR、需发行人/主承销商确认事项；
- `risk-validation.json`：结构、证据覆盖、期间、数字、旧模板残留和跨章一致性结果。

## 禁止事项

- 不用旧稿数字、旧政策、旧疫情风险或旧项目状态直接生成本期终稿。
- 不把风险名称本身当作披露内容；必须写出具体事实与可能后果。
- 不把“政府客户信用较高”“已采取措施”等表述当作抵消风险的通用句。
- 不仅凭单年余额较大就下结论；同时考察趋势、占比、期限、集中度、回款/变现能力和偿债匹配。
- 不用审计期末数据描述签署日债券余额、担保状态或受限资产状态，除非取得滚动更新或明确限定时点。
- 不用市场导出代替审计数据，也不用审计附注代替签署日市场与条款事实。
- 不把监管政策全文堆入风险段；只写政策变化与发行人具体业务、融资或现金流之间的影响链。
- 不因底稿没有提到诉讼、违约、处罚或安全事故就自动写“无”。否定性结论需要发行人确认或权威查询证据。
