export interface FinancialReportPrompt {
  content: string;
  createdAt: string;
  description: string;
  enabled: boolean;
  name: string;
  promptId: string;
  promptType: 'ANALYSIS' | 'INTENT_ROUTER';
  updatedAt: string;
}

export type FinancialReportPromptPayload = Pick<
  FinancialReportPrompt,
  'content' | 'description' | 'enabled' | 'name' | 'promptId' | 'promptType'
>;
