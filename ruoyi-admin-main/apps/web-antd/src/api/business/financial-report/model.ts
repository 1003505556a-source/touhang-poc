import type { PageQuery } from '#/api/common';

export interface FinancialReportResultQuery extends PageQuery {
  companyName?: string;
  reportPeriod?: string;
}

export interface FinancialReportResult {
  id: number | string;
  sessionId?: number | string;
  reportId: string;
  fileName?: string;
  modelName?: string;
  companyName: string;
  reportPeriod: string;
  revenueGrowth: string;
  adjustedNetProfitGrowth: string;
  weightedRoe: string;
  debtAssetRatio: string;
  operatingCashFlow: string;
  inventoryReceivableTurnoverDays: string;
  coreRiskTags: string;
  dueDiligenceRating: string;
  reportContent?: string;
  createTime: string;
  totalTokens?: number;
  durationMs?: number;
}
