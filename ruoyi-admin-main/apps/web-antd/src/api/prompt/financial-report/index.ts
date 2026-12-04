import type {
  FinancialReportPrompt,
  FinancialReportPromptPayload,
} from './model';

import { requestClient } from '#/api/request';

const root = '/prompt/financial-report';

export function financialReportPromptList() {
  return requestClient.get<FinancialReportPrompt[]>(`${root}/list`);
}

export function financialReportPromptDetail(promptId: string) {
  return requestClient.get<FinancialReportPrompt>(
    `${root}/${encodeURIComponent(promptId)}`,
  );
}

export function financialReportPromptUpdate(
  promptId: string,
  data: FinancialReportPromptPayload,
) {
  return requestClient.put<FinancialReportPrompt>(
    `${root}/${encodeURIComponent(promptId)}`,
    data,
  );
}

export type {
  FinancialReportPrompt,
  FinancialReportPromptPayload,
} from './model';
