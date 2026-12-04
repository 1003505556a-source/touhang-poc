---
name: draft-cn-bond-chapter-seven-debt
description: Draft, refresh, review, and validate the “发行人及主要子公司境内外债券/直接债务融资工具发行及偿还情况” disclosure in the enterprise credit-status chapter of Chinese non-financial enterprise debt financing instrument prospectuses. Use for PPN/定向募集说明书 and public CP/MTN/SCP workflows that start from a prior prospectus plus current issuer debt ledgers, audit-note bond schedules, market exports, repayment announcements, and overseas-bond evidence, and require field-level sourcing, issuer-scope coverage, as-of-date roll-forward, outstanding/repaid classification, currency separation, and reconciliation to financial statements.
---

# 撰写企业资信状况中的债券发行及偿还情况

## 原则

把上期募集说明书只作为章节位置、文风和历史记录参考。以募集说明书拟签署日为时点，以发行人及纳入披露范围的主要子公司为主体范围，重新建立境内外债券全量台账。

不得把“市场查询结果”“审计报告应付债券余额”和“募集说明书披露余额”视为同一口径。分别保留面值余额、账面价值、币种、查询日和主体范围，并建立调节关系。

对“按期兑付”“不存在延迟支付”“不存在存续永续债”等否定性结论取得本期证据。余额为零、到期日已过或上期募集说明书写过“无”都不能单独证明结论。

## 必读参考

- 开始项目先读 [workflow-and-gates.md](references/workflow-and-gates.md) 与 [scope-and-date-rules.md](references/scope-and-date-rules.md)。
- 建立台账和生成表格时读 [field-and-table-rules.md](references/field-and-table-rules.md)。
- 对账时读 [source-and-reconciliation.md](references/source-and-reconciliation.md)。
- 判断现行披露范围时读 [regulatory-baseline.md](references/regulatory-baseline.md)，并重新访问官方入口确认是否更新。
- 使用本次宁海城投材料时读 [poc-findings.md](references/poc-findings.md)。
- 交付前读 [quality-checks.md](references/quality-checks.md)。

## 执行流程

1. **确认任务边界。** 明确本次只生成第七章相应小节还是整章；确认公开/定向、首次/续发、完整/补充募集说明书、报告期和拟签署日。
2. **锁定主体范围。** 从最新合并范围和“主要子公司”清单取得法定名称、历史名称、统一社会信用代码、纳入/退出日期。POC 如要求“合并范围内”，按全部合并主体扫描，再标注主要子公司。
3. **盘点证据。** 收集发行人签章债券台账、审计附注、境内外市场披露、募集/发行文件、付息兑付公告、托管或登记证明、发行人及主承销商确认。记录每份资料的数据时点。
4. **抽取上期结构。** 可运行 `scripts/extract_docx_section.py` 提取旧小节及表格。只继承结构，不继承余额、利率、期限状态或“无违约”结论。
5. **规范化记录。** 按 `field-and-table-rules.md` 为每只券建立唯一记录。可运行 `scripts/normalize_bond_ledger.py` 盘点 Excel，但市场导出结果只作为一个来源层。
6. **分类。** 分别识别签署日存续境内债、存续境外债、报告期内新发行、报告期内已偿还、永续/可续期、展期/置换/违约或延迟支付事项。零余额记录不得直接标为“按期兑付”。
7. **对账。** 将审计期末账面价值与期末面值台账调节；将审计期末面值滚动至签署日；按主体、币种、市场和工具类型汇总。不得跨币种直接相加。
8. **生成披露。** 采用当前表格体系规定的标题；按适用性生成境内、境外、发行、偿还和异常事项表。没有记录的条件表改写为有证据支持的结论，不保留空表。
9. **执行闸门。** 运行 `scripts/validate_bond_manifest.py`，再完成 `quality-checks.md` 的人工检查。关键范围、时点、境外债或兑付状态缺失时输出问题清单，不得交付终稿。

## 输出

- 可直接并入募集说明书的小节正文和动态编号表格；
- `bond-evidence-manifest.json`：逐券逐字段证据台账；
- `bond-issues.md`：范围缺口、资料冲突、待发行人确认事项；
- `bond-validation.json`：主体覆盖、时点、状态、币种、汇总及对账结果。

## 不得自动完成的事项

- 不把 Wind、同花顺等市场导出表当作集团范围和境外债的唯一来源。
- 不把“当前余额为 0”自动写成“已按期兑付”；必须取得实际兑付日和状态证据。
- 不用发行时票面利率替代回售、重定价或续期后的当前票面利率。
- 不把法定到期日、下一行权日、投资者回售日和实际兑付日混为一个日期。
- 不把审计附注中的摊余成本直接填入募集说明书“债券余额”面值列。
- 不把发行人本体查询结果表述为“发行人及合并范围子公司”全量结果。
- 不将人民币、美元及其他币种金额直接合计；需要折算时另列汇率日、汇率来源和折算用途。
