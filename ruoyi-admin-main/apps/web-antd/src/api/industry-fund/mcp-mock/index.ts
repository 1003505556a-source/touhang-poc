import type { IndustryFundOption } from '../draft/model';
import type {
  IndustryFundMcpMockRule,
  IndustryFundOptionQuery,
  IndustryFundOptionQueryResult,
} from './model';

import { requestClient } from '#/api/request';

const root = '/industry-fund/mcp-mock';

export const mcpMockQuery = (data: IndustryFundOptionQuery) =>
  requestClient.post<IndustryFundOptionQueryResult>(
    `${root}/options/query`,
    data,
  );
export const mcpMockTest = (data: IndustryFundOptionQuery) =>
  requestClient.post<IndustryFundOptionQueryResult>(`${root}/test`, data);
export const mcpMockOptionSave = (data: Record<string, any>) =>
  requestClient.postWithMsg<IndustryFundOption>(`${root}/options`, data);
export const mcpMockOptionRemove = (id: number | string) =>
  requestClient.deleteWithMsg<void>(`${root}/options/${id}`);
export const mcpMockOptionReset = () =>
  requestClient.postWithMsg<number>(`${root}/options/reset-seed`);
export const mcpMockRuleList = () =>
  requestClient.get<IndustryFundMcpMockRule[]>(`${root}/rules`);
export const mcpMockRuleSave = (data: IndustryFundMcpMockRule) =>
  requestClient.postWithMsg<IndustryFundMcpMockRule>(`${root}/rules`, data);
export const mcpMockRuleRemove = (id: number | string) =>
  requestClient.deleteWithMsg<void>(`${root}/rules/${id}`);

export type {
  IndustryFundMcpMockRule,
  IndustryFundOptionQueryResult,
} from './model';
