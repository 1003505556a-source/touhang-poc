---
name: draft-cn-bond-chapter-five-business
description: Draft, refresh, review, and validate Chapter 5 “企业/发行人基本情况” of Chinese non-financial enterprise debt financing instrument prospectuses from a prior prospectus and current registration records, audit reports, interim statements, articles, ownership and subsidiary schedules, governance materials, project ledgers, operating data, official statistics, and industry sources. Use for PPN/定向募集说明书 and public CP/MTN/SCP workflows that require issuer identity, history and major asset restructurings, ownership and actual control, independence, equity investments, governance and management, business scope, revenue/cost/gross-profit/gross-margin segment tables, objective operating analysis, projects, regional economy, industry position, field-level sourcing, period roll-forward, and cross-chapter reconciliation.
---

# 撰写第五章企业基本情况

## 核心原则

把上期募集说明书作为结构、历史事实线索和文风参考，不把它当作本期现状证明。对不随时间自然失效的历史事件可以复用，但须用本期工商档案、审计报告、公司章程或发行人确认核实没有遗漏后续变更。

区分三类事实：历史事实、报告期数据、签署日状态。历史沿革按事件发生日写；业务数据按财务报告期写；法定代表人、股东、注册资本、住所、董监高、子公司、项目状态等按募集说明书签署日前最新证据写。不得用旧稿状态替代签署日状态。

主营业务四张表先统一底层台账再生成。逐期满足收入减成本等于毛利润、毛利润除收入等于毛利率、板块合计等于审计附注营业收入和营业成本。客观分析只解释已验证的规模、占比、趋势和毛利变化；原因必须来自业务底稿或发行人确认，不得凭数字猜测。

## 必读参考

- 开始任务先读 [workflow-and-gates.md](references/workflow-and-gates.md) 与 [chapter-structure.md](references/chapter-structure.md)。
- 基本信息、历史、股权、子公司、治理及董监高取值时读 [corporate-fields.md](references/corporate-fields.md)。
- 生成四张业务表时读 [business-tables.md](references/business-tables.md)。
- 撰写业务板块和客观分析时读 [business-analysis.md](references/business-analysis.md)。
- 撰写项目、区域、行业和竞争优势时读 [projects-region-industry.md](references/projects-region-industry.md)。
- 判断资料来源和联网查询边界时读 [source-and-currentness.md](references/source-and-currentness.md)。
- 判断现行披露要求时读 [regulatory-baseline.md](references/regulatory-baseline.md)，并重新访问官方入口确认更新。
- 使用本次宁海城投材料时读 [poc-findings.md](references/poc-findings.md)。
- 交付前读 [quality-checks.md](references/quality-checks.md)。

## 执行流程

1. **确认边界。** 明确公开/定向、完整/补充募集说明书、首次/续发、报告期、最近一期、拟签署日和第五章所采用的标题版本。
2. **盘点材料。** 分类登记上期募集说明书、登记档案、章程及变更文件、审计和中期报表、合并范围、子公司和参股公司、组织治理、董监高、业务与项目台账、政府批复、官方统计和行业来源。
3. **抽取旧稿。** 运行 `scripts/extract_docx_chapter.py`，建立标题清单、历史事件清单、表格清单和旧期间/旧状态清单。结构可继承，事实逐项重核。
4. **建立事实台账。** 每个字段记录值、时点/期间、合并范围、来源文件、定位、抽取方式、置信度和复核状态。同一事实跨章节复用同一 `fact_id`。
5. **更新公司事项。** 依次核验基本信息、历史沿革和重组、控股股东和实际控制人、独立性、权益投资、治理和内控、董监高及违法违规情况。缺签署日证明时输出缺口，不写“无变化”或“不存在”。
6. **统一业务映射。** 将各期审计附注科目映射到稳定板块；记录名称变更、合并/拆分、新增/终止和主营/其他业务口径。不可比时保留原始科目并披露原因，不强行拼接。
7. **生成四张表。** 运行 `scripts/build_business_tables.py` 生成营业收入、营业成本、毛利润、营业毛利率表，并执行逐行、逐期、总额及占比勾稽。
8. **撰写分析。** 按 [business-analysis.md](references/business-analysis.md) 筛选重大变化和主要板块。变化原因必须绑定证据；没有原因证据时只陈述变化并列入问题清单。
9. **更新板块与项目。** 对收入或毛利润占比达到监管阈值的板块披露业务模式、上下游、区域、关键指标和行业地位。更新在建/拟建项目、批复、已投、进度和资金来源。
10. **更新区域与行业。** 仅用有日期和口径的政府统计、主管部门或权威行业资料；不得复制旧年份宏观数据或无来源的优势表述。
11. **执行闸门。** 运行 `scripts/validate_chapter_five_manifest.py` 和 `scripts/audit_chapter_five_draft.py`，再完成质量检查。关键公司状态、重大重组、四表或主要板块证据不完整时只交付演示稿和缺口清单。

## 输出

- 可直接并入募集说明书的第五章正文和动态编号表格；
- `chapter-five-evidence-manifest.json`：公司、人员、业务、项目和行业逐字段证据台账；
- `business-segment-tables.json` 或 Markdown 四表；
- `chapter-five-issues.md`：缺失、冲突、不可比口径、低置信 OCR、需发行人/主承销商确认事项；
- `chapter-five-validation.json`：结构、时点、四表公式、总额、占比、跨章一致性和旧模板残留结果。

## 禁止事项

- 不从普通商业网站、搜索摘要或旧稿单独确认工商、股权、重组、人员、处罚和项目状态。
- 不因历史事件看似不变而跳过后续变更核验。
- 不把审计附注中的“收入”自动当成募集说明书“主营业务收入”；必须保留主营/其他及全口径层级。
- 不将不同年度名称相似但业务实质不同的板块强行合并，也不把板块名称变化误写成业务变化。
- 不以收入占比作成本、毛利润占比；每张表的占比分母分别使用本表合计。
- 不把毛利率写成占比；毛利率分母是同板块收入，收入为零时不计算。
- 不根据数字变化自行编造政府计划、项目结算、价格、销量或成本原因。
- 不复用旧稿的项目进度、未来投资、董监高任期、联系电话、行业统计和“区域垄断”等现状表述。
- 不把“网上未查到”写成“不存在重大重组、违法违规或股权质押”。
