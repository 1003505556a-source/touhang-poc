import type {
  FinancialReportSkill,
  FinancialReportSkillPayload,
} from './model';

import { requestClient } from '#/api/request';

const root = '/skill/financial-report';

export function financialReportSkillList() {
  return requestClient.get<FinancialReportSkill[]>(`${root}/list`);
}

export function financialReportSkillDetail(skillName: string) {
  return requestClient.get<FinancialReportSkill>(
    `${root}/${encodeURIComponent(skillName)}`,
  );
}

export function financialReportSkillAdd(data: FinancialReportSkillPayload) {
  return requestClient.post<FinancialReportSkill>(root, data);
}

export function financialReportSkillUpdate(
  skillName: string,
  data: FinancialReportSkillPayload,
) {
  return requestClient.put<FinancialReportSkill>(
    `${root}/${encodeURIComponent(skillName)}`,
    data,
  );
}

export function financialReportSkillRemove(skillName: string) {
  return requestClient.deleteWithMsg<void>(
    `${root}/${encodeURIComponent(skillName)}`,
  );
}

export type {
  FinancialReportSkill,
  FinancialReportSkillPayload,
} from './model';
