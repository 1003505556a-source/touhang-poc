export interface FinancialReportUploadResult {
  id: string;
  conversation_id: string;
  original_name: string;
  size_bytes: number;
  page_count: number;
  extracted_chars: number;
  is_financial: boolean;
  confidence: number;
  document_type: string;
  reasons: string[];
  warnings: string[];
  created_at: string;
  parse_status?: "READY" | "PARTIAL";
  metadata?: {
    parser_version?: string;
    vision_model?: string;
    ocr_pages?: number[];
    vision_pages?: number[];
    vision_failed_pages?: number[];
  };
}

export type ChatDocumentRoute
  = | "FINANCIAL_REPORT"
    | "DOCUMENT_CHAT"
    | "GENERAL_CHAT"
    | "CLARIFY";

export interface ChatDocumentIntentResult {
  intent: "FINANCIAL_ANALYSIS" | "DOCUMENT_QA" | "GENERAL_CHAT" | "CLARIFY";
  route: ChatDocumentRoute;
  confidence: number;
  reason?: string;
  clarification?: string;
  prompt_id?: string;
}

export interface FinancialReportAnalyzePayload {
  uploadId: string;
  /** Snowflake ID 必须使用字符串，避免超过 JavaScript 安全整数范围。 */
  sessionId: string;
  instruction: string;
  fileName: string;
  /** 使用聊天框当前选择的模型名称，由 RuoYi 后端解析供应商和密钥。 */
  modelName: string;
}

export interface FinancialReportSseEvent {
  type: "stage" | "token" | "usage" | "done" | "error" | string;
  key?: string;
  label?: string;
  content?: string;
  message?: string;
  report_id?: string;
  model?: string;
  dimension_count?: number;
  analysis_title?: string;
  usage?: Record<string, number>;
  metadata?: Record<string, unknown>;
}
