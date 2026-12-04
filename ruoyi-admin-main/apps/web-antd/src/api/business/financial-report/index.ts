import type { PageResult } from '#/api/common';
import type {
  FinancialReportResult,
  FinancialReportResultQuery,
} from './model';

import { requestClient } from '#/api/request';

const root = '/business/financial-report';

export function financialReportList(params: FinancialReportResultQuery) {
  return requestClient.get<PageResult<FinancialReportResult>>(`${root}/list`, {
    params,
  });
}

export function financialReportDetail(id: number | string) {
  return requestClient.get<FinancialReportResult>(`${root}/${id}`);
}

export function financialReportRemove(
  ids: Array<number | string> | number | string,
) {
  return requestClient.deleteWithMsg<void>(`${root}/${ids}`);
}

export function financialReportDownload(
  id: number | string,
  format: 'md' | 'pdf',
) {
  return requestClient.get<Blob>(`${root}/${id}/download/${format}`, {
    responseType: 'blob',
    timeout: 120 * 1000,
    isTransformResponse: false,
  });
}

export type {
  FinancialReportResult,
  FinancialReportResultQuery,
} from './model';
