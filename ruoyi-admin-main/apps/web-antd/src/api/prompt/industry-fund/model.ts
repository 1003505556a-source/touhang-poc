export interface IndustryFundPrompt {
  activeVersion?: number;
  availableVariables: string[];
  requiredVariables?: string[];
  content: string;
  description: string;
  displayName: string;
  latestVersion: number;
  promptKey: string;
  status: 'DISABLED' | 'DRAFT' | 'PUBLISHED';
  versionStatus?: 'ARCHIVED' | 'DRAFT' | 'PUBLISHED';
}

export interface IndustryFundPromptVersion {
  changeLog?: string;
  checksum: string;
  content: string;
  createTime?: string;
  id: number | string;
  publishTime?: string;
  status: 'ARCHIVED' | 'DRAFT' | 'PUBLISHED';
  variables: string[];
  version: number;
}

export interface IndustryFundPromptDraftPayload {
  changeLog?: string;
  content: string;
}
