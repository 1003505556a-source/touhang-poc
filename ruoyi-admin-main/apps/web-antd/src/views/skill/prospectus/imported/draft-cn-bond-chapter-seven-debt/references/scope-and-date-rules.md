# 主体范围、报告期和日期规则

## 1. 功能槽位

本 POC 需求对应“企业资信状况”章中的“发行人直接债务融资工具发行及偿还情况”。现行上位要求使用更宽的口径：企业及主要子公司报告期内境内外债券存续及偿还情况。

标题是相对固定的功能槽位，序号和精确措辞跟随本期适用的 M、DM、BM 或其他表格体系。不要强行沿用旧稿“四、债券偿还情况”。

## 2. 主体范围

至少覆盖：

1. 发行人本体；
2. 规则口径下的主要子公司；
3. 用户或项目底稿明确要求的更宽范围。本 POC 要求“发行人合并范围内存续债券”，应扫描全部合并主体。

主体清单字段：`legal_name, historical_name, unified_credit_code, relation, ownership, consolidation_start, consolidation_end, is_major_subsidiary, evidence`。

对在报告期内退出合并范围的主体：报告期内发行/偿还仍按当时范围披露；签署日存续表是否纳入，按当前规则、交易实质和项目律师意见处理并留痕。

## 3. 工具范围

纳入发行人或范围内子公司作为法定发行人并承担偿还义务的境内外信用债，包括但不限于 CP、SCP、MTN、PPN、公司债、企业债和境外债。

以下项目单独判断：

- 永续债、可续期债：即使会计上列入权益，仍是债券存续披露对象，单列或清楚标注。
- ABS/ABN：判断发行主体和偿还义务；不得仅因集团为原始权益人就计入集团信用债余额。
- 政府专项债、银行贷款、融资租赁、信托融资：通常不并入本表，除非项目规则明确要求另行披露。
- 担保他人债券：属于担保/或有事项，不作为自身发行余额。

## 4. 三个日期

- `report_start`、`report_end`：决定哪些发行和偿还发生在报告期内。
- `as_of_date`：通常为募集说明书拟签署日，决定哪些债券仍存续。
- `source_date`：每份台账或市场查询的实际数据日期。

规则：

- 存续表按 `as_of_date`；
- 发行表按 `issue_date` 落入报告期；
- 偿还表按 `actual_repayment_date` 落入报告期；
- 审计附注仅证明财务报告日状态；必须滚动至 `as_of_date`；
- 文件名日期不能自动替代工作簿内数据时点，需记录为待确认来源日期。

## 5. 状态分类

允许的规范状态：

- `OUTSTANDING`
- `PARTIALLY_REPAID`
- `REPAID_ON_TIME`
- `REPAID_STATUS_UNVERIFIED`
- `EARLY_REDEEMED`
- `PUT_REPAID`
- `EXTENDED_OR_RESTRUCTURED`
- `OVERDUE_OR_DEFAULT`
- `NOT_YET_ISSUED_AT_AS_OF_DATE`

余额为 0 只能支持“不再存续”，不能支持 `REPAID_ON_TIME`。到期日已过也不能替代实际兑付证据。
