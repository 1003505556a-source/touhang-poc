import type {
  IndustryFundSkill,
  IndustryFundSkillPayload,
  IndustryFundSkillVersion,
} from './model';

import { requestClient } from '#/api/request';

const root = '/skill/industry-fund';
export const industryFundSkillList = () =>
  requestClient.get<IndustryFundSkill[]>(`${root}/list`);
export const industryFundSkillUpdate = (
  skillCode: string,
  data: IndustryFundSkillPayload,
) => requestClient.put<IndustryFundSkill>(`${root}/${skillCode}`, data);
export const industryFundSkillVersions = (skillCode: string) =>
  requestClient.get<IndustryFundSkillVersion[]>(
    `${root}/${skillCode}/versions`,
  );
export const industryFundSkillRollback = (
  skillCode: string,
  versionNo: number,
) =>
  requestClient.postWithMsg<IndustryFundSkill>(
    `${root}/${skillCode}/rollback/${versionNo}`,
  );
export type {
  IndustryFundFieldContract,
  IndustryFundSkill,
  IndustryFundSkillPayload,
  IndustryFundSkillTool,
  IndustryFundSkillVersion,
} from './model';
