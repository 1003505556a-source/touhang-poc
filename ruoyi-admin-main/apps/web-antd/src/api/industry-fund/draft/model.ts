export interface IndustryFundDraft {
  id?: number | string;
  formCode?: string;
  formVersion?: string;
  projectName: string;
  status?: 'COMPLETED' | 'DRAFT' | 'RECOGNIZING' | 'REVIEWING';
  formData?: Record<string, any>;
  sourceDetails?: Record<string, any>;
  createBy?: number | string;
  createTime?: string;
  updateTime?: string;
  totalTokens?: number;
  durationMs?: number;
}

export interface DraftQuery {
  pageNum?: number;
  pageSize?: number;
  projectName?: string;
  status?: string;
}

export interface IndustryFundMaterial {
  id: number | string;
  draftId: number | string;
  ossId: number | string;
  knowledgeId?: number | string;
  knowledgeAttachId?: number | string;
  docId?: string;
  fileName: string;
  fileType: string;
  fileSize?: number;
  parseStatus: 'COMPLETED' | 'FAILED' | 'PARSING' | 'WAITING';
  parseProgress: number;
  parseError?: string;
  createTime?: string;
}

export interface IndustryFundRecognitionTask {
  id: number | string;
  draftId: number | string;
  agentId: number | string;
  status:
    | 'CANCELLED'
    | 'COMPLETED'
    | 'FAILED'
    | 'RETRIEVING'
    | 'RUNNING'
    | 'WAITING';
  progress: number;
  currentStage: string;
  successFileCount: number;
  failedFileCount: number;
  startedAt?: string;
  finishedAt?: string;
  errorMessage?: string;
  suggestionCount: number;
  retrievalDurationMs?: number;
  llmDurationMs?: number;
  validationDurationMs?: number;
  totalDurationMs?: number;
  evidenceCount?: number;
  promptTokens?: number;
  completionTokens?: number;
  retryCount?: number;
  mcpDurationMs?: number;
  mcpCallCount?: number;
  mcpFallbackCount?: number;
  skillSnapshot?: Array<Record<string, any>>;
}

export interface IndustryFundOptionQueryResult {
  items: IndustryFundOption[];
  nextCursor?: string;
  version?: string;
  stale: boolean;
  fetchedAt?: string;
}

export interface IndustryFundFieldSuggestion {
  id: number | string;
  taskId: number | string;
  draftId: number | string;
  fieldCode: string;
  sourceExpression?: string;
  currentValue?: any;
  suggestedValue: any;
  displayValue?: string;
  confidence: number;
  confidenceLevel: 'HIGH' | 'LOW' | 'MEDIUM';
  status: string;
  reasoningSummary?: string;
  evidence?: Array<{
    docId?: string;
    quote?: string;
    score?: number;
    sourceName?: string;
  }>;
  validationMessage?: string;
}

export interface IndustryFundOption {
  id: number | string;
  fieldCode: string;
  value: string;
  label: string;
  aliases?: string;
  parentValue?: string;
  sortOrder?: number;
  status?: string;
}

export interface IndustryFundOptionTreeNode extends IndustryFundOption {
  children: IndustryFundOptionTreeNode[];
}
