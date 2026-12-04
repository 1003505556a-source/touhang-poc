import type {
  IndustryFundPrompt,
  IndustryFundPromptDraftPayload,
  IndustryFundPromptVersion,
} from './model';

import { requestClient } from '#/api/request';

const root = '/prompt/industry-fund';

export const industryFundPromptDetail = () =>
  requestClient.get<IndustryFundPrompt>(root);

export const industryFundPromptVersions = () =>
  requestClient.get<IndustryFundPromptVersion[]>(`${root}/versions`);

export const industryFundPromptSaveDraft = (
  data: IndustryFundPromptDraftPayload,
) => requestClient.post<IndustryFundPrompt>(`${root}/drafts`, data);

export const industryFundPromptPublish = (version: number) =>
  requestClient.postWithMsg<IndustryFundPrompt>(`${root}/publish/${version}`);

export const industryFundPromptRollback = (version: number) =>
  requestClient.postWithMsg<IndustryFundPrompt>(`${root}/rollback/${version}`);

export type {
  IndustryFundPrompt,
  IndustryFundPromptDraftPayload,
  IndustryFundPromptVersion,
} from './model';
