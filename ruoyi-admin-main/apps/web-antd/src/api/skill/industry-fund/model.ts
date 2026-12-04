export interface IndustryFundFieldContract {
  aliases: string[];
  description: string;
  evidenceRule: string;
  extractionRule: string;
  fieldCode: string;
  generationMode: 'EXTRACT_OR_POLISH' | 'EXTRACTED_ONLY';
  hidden: boolean;
  label: string;
  readonly: boolean;
  required: boolean;
  toolCode?: string;
  type:
    | 'amount'
    | 'boolean'
    | 'date'
    | 'multi-select'
    | 'number'
    | 'select'
    | 'text'
    | 'textarea';
  unit?: string;
  valueRule: string;
}

export interface IndustryFundSkillTool {
  fieldCodes: string[];
  instructions: string;
  matchToolName: string;
  mcpServerConfigKey: string;
  name: string;
  queryToolName: string;
  toolCode: string;
  type: 'MCP';
}

export interface IndustryFundSkill {
  fieldContracts: IndustryFundFieldContract[];
  fieldCodes: string[];
  id: number | string;
  instructions: string;
  sectionKey: string;
  skillCode: string;
  sortOrder: number;
  status: string;
  title: string;
  tools: IndustryFundSkillTool[];
  updateTime?: string;
  versionNo: number;
}

export interface IndustryFundSkillVersion {
  changeNote?: string;
  createTime?: string;
  id: number | string;
  skillId: number | string;
  snapshot: IndustryFundSkill;
  versionNo: number;
}

export interface IndustryFundSkillPayload {
  changeNote?: string;
  fieldContracts: IndustryFundFieldContract[];
  instructions: string;
  sortOrder: number;
  status: string;
  title: string;
  tools: IndustryFundSkillTool[];
}
