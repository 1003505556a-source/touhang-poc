export interface FinancialReportSkill {
  config: Record<string, unknown>;
  core: boolean;
  deletable: boolean;
  instructions: string;
  order: number;
  pageKeywords: string[];
  purpose: string;
  skillName: string;
  title: string;
}

export type FinancialReportSkillPayload = Omit<
  FinancialReportSkill,
  'core' | 'deletable'
>;
