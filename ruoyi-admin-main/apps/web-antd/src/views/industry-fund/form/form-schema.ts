export type FundFieldType =
  | 'amount'
  | 'boolean'
  | 'date'
  | 'datetime'
  | 'multi-select'
  | 'number'
  | 'select'
  | 'text'
  | 'textarea'
  | 'tree-select';

export interface FundField {
  code: string;
  label: string;
  type: FundFieldType;
  required?: boolean;
  readonly?: boolean;
  hidden?: boolean;
  unit?: string;
}

export interface FundSection {
  key: string;
  title: string;
  fields: FundField[];
}

export const fundFormSections: FundSection[] = [
  {
    key: 'basicInfo',
    title: '基本信息',
    fields: [
      { code: 'id', label: 'ID', type: 'text', readonly: true, hidden: true },
      { code: 'companyId', label: '被投企业', type: 'select', required: true },
      {
        code: 'fundId',
        label: '出资主体',
        type: 'multi-select',
        required: true,
      },
      {
        code: 'investmentRound',
        label: '投资轮次',
        type: 'select',
        required: true,
      },
      { code: 'projectName', label: '项目名称', type: 'text', required: true },
      {
        code: 'projectState',
        label: '项目状态',
        type: 'select',
        required: true,
      },
      {
        code: 'dataState',
        label: '项目启停状态',
        type: 'select',
        hidden: true,
      },
      { code: 'enterpriseStage', label: '企业所属阶段', type: 'select' },
      { code: 'projectActive', label: '项目活跃状态', type: 'select' },
      {
        code: 'creditCode',
        label: '统一社会信用代码',
        type: 'text',
        readonly: true,
      },
      { code: 'isOverseaInvest', label: '是否境外投资', type: 'boolean' },
      { code: 'isInvestProject', label: '是否为招商项目', type: 'boolean' },
      { code: 'projectSource', label: '项目来源', type: 'select' },
      { code: 'industryType', label: '内部行业分类', type: 'tree-select' },
      { code: 'sourceOfSubjectMatter', label: '标的来源', type: 'select' },
      {
        code: 'projectLeader',
        label: '项目组长',
        type: 'select',
        required: true,
      },
      { code: 'memberList', label: '项目成员', type: 'multi-select' },
      { code: 'departmentId', label: '所属部门', type: 'tree-select' },
      { code: 'riskControlId', label: '风控经办人', type: 'select' },
      {
        code: 'socialInvestmentAmt',
        label: '社会资本出资金额',
        type: 'amount',
        unit: '万元',
      },
      { code: 'regionCode', label: '省市区', type: 'tree-select' },
      { code: 'businessSummary', label: '业务简述', type: 'textarea' },
      { code: 'companyAbbreviation', label: '公司简介', type: 'textarea' },
      { code: 'investmentHighlights', label: '投资亮点', type: 'textarea' },
      { code: 'projectRemark', label: '项目备注', type: 'textarea' },
      { code: 'isConcern', label: '关注情况', type: 'select', hidden: true },
    ],
  },
  {
    key: 'investment',
    title: '投资情况',
    fields: [
      { code: 'agreementDate', label: '协议签署时间', type: 'date' },
      {
        code: 'agreementAmount',
        label: '协议认缴投资金额',
        type: 'amount',
        unit: '万元',
      },
      {
        code: 'preInvestmentValuation',
        label: '投前估值',
        type: 'amount',
        unit: '万元',
      },
      {
        code: 'postInvestmentValuation',
        label: '投后估值',
        type: 'amount',
        unit: '万元',
      },
      {
        code: 'latestInvestmentValuation',
        label: '最新估值',
        type: 'amount',
        unit: '万元',
      },
      { code: 'ccy', label: '币种', type: 'select' },
      { code: 'firstInvestmentDate', label: '投资时间', type: 'date' },
      {
        code: 'totalInvestment',
        label: '累计投资款',
        type: 'amount',
        unit: '万元',
      },
      {
        code: 'totalRecovered',
        label: '累计回收金额',
        type: 'amount',
        unit: '万元',
      },
      { code: 'exitAmount', label: '退出本金', type: 'amount', unit: '万元' },
      { code: 'remainAmount', label: '剩余本金', type: 'amount', unit: '万元' },
      {
        code: 'fairValue',
        label: '未实现公允价值',
        type: 'amount',
        unit: '万元',
      },
      { code: 'latestRatio', label: '最新持股比例', type: 'number', unit: '%' },
      { code: 'contributionRemark', label: '出资情况备注', type: 'textarea' },
    ],
  },
  {
    key: 'selection',
    title: '企业评选',
    fields: [
      {
        code: 'isStartupTech',
        label: '是否属于初创科技型企业',
        type: 'boolean',
      },
      {
        code: 'isSpecializedRefined',
        label: '是否为“专精特新”企业',
        type: 'boolean',
      },
      { code: 'isUnicorn', label: '是否为“独角兽”企业', type: 'boolean' },
      {
        code: 'isPotentialUnicorn',
        label: '是否为潜在“独角兽”企业',
        type: 'boolean',
      },
      { code: 'isTalentPlan', label: '是否人才计划项目', type: 'boolean' },
      { code: 'isHighNewTech', label: '是否高新技术企业', type: 'boolean' },
      {
        code: 'isBelongMinorEnterprise',
        label: '是否属于科技型中小企业',
        type: 'boolean',
      },
      { code: 'isGazelle', label: '是否为瞪羚企业', type: 'boolean' },
      { code: 'isAlevelTaxpayer', label: '是否为A级纳税人', type: 'boolean' },
      {
        code: 'isEnjoyNationalFinancial',
        label: '是否享受国家财税政策',
        type: 'boolean',
      },
      { code: 'otherDesc', label: '其他说明', type: 'textarea' },
    ],
  },
  {
    key: 'audit',
    title: '更新信息',
    fields: [
      {
        code: 'operateUserText',
        label: '创建人',
        type: 'text',
        readonly: true,
      },
      {
        code: 'createTime',
        label: '创建时间',
        type: 'datetime',
        readonly: true,
      },
      {
        code: 'updateTime',
        label: '更新时间',
        type: 'datetime',
        readonly: true,
      },
    ],
  },
];

/** 页面展示为中文、表单保存为码值的所有可见下拉字段。 */
export const fundOptionFields = fundFormSections
  .flatMap((section) => section.fields)
  .filter(
    (field) => !field.hidden && ['multi-select', 'select', 'tree-select'].includes(field.type),
  );
