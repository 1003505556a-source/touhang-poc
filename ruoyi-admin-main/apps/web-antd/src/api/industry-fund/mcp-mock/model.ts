import type { IndustryFundOption } from '../draft/model';

export interface IndustryFundOptionQuery {
  cursor?: string;
  fieldCode: string;
  includeDisabled?: boolean;
  keyword?: string;
  limit?: number;
  parentValue?: string;
}

export interface IndustryFundOptionQueryResult {
  fetchedAt?: string;
  items: IndustryFundOption[];
  nextCursor?: string;
  stale: boolean;
  version?: string;
}

export interface IndustryFundMcpMockRule {
  delayMs: number;
  errorCode?: string;
  errorMessage?: string;
  fieldCode: string;
  id?: number | string;
  responseMode: 'EMPTY' | 'ERROR' | 'NORMAL';
  status: string;
}
