import type {
  FinancialReportAnalyzePayload,
  ChatDocumentIntentResult,
  FinancialReportSseEvent,
  FinancialReportUploadResult,
} from "./types";
import { useUserStore } from "@/stores/modules/user";

interface RuoYiResponse<T> {
  code: number;
  data: T;
  msg?: string;
}

async function unwrap<T>(response: Response, fallbackMessage: string): Promise<T> {
  if (!response.ok) throw await responseError(response);
  const payload = (await response.json()) as RuoYiResponse<T>;
  if (payload.code === 401) {
    useUserStore().handleAuthExpired("/chat");
    throw new Error(payload.msg || "登录状态已失效，请重新登录");
  }
  if (payload.code !== 200 || payload.data === undefined || payload.data === null)
    throw new Error(payload.msg || fallbackMessage);
  return payload.data;
}

/** 上传即执行一次完整多模态解析；后续问答和财报分析只复用该结果。 */
export async function uploadChatDocument(
  file: File,
  sessionId: string,
): Promise<FinancialReportUploadResult> {
  const form = new FormData();
  form.append("file", file, file.name);
  form.append("sessionId", sessionId);
  const response = await fetch(`${import.meta.env.VITE_API_URL}/chat/documents/upload`, {
    method: "POST",
    headers: authHeaders(),
    body: form,
  });
  return unwrap(response, "文档多模态解析失败");
}

export async function getLatestChatDocument(
  sessionId: string,
): Promise<FinancialReportUploadResult | undefined> {
  const response = await fetch(
    `${import.meta.env.VITE_API_URL}/chat/documents/latest?sessionId=${encodeURIComponent(sessionId)}`,
    { headers: authHeaders() },
  );
  if (!response.ok) throw await responseError(response);
  const payload = (await response.json()) as RuoYiResponse<FinancialReportUploadResult>;
  if (payload.code === 401) {
    useUserStore().handleAuthExpired("/chat");
    throw new Error(payload.msg || "登录状态已失效，请重新登录");
  }
  return payload.code === 200 && payload.data?.id ? payload.data : undefined;
}

export async function classifyChatDocumentIntent(payload: {
  documentId: string;
  sessionId: string;
  message: string;
  override?: "FINANCIAL_ANALYSIS" | "DOCUMENT_QA" | "GENERAL_CHAT";
}): Promise<ChatDocumentIntentResult> {
  const response = await fetch(`${import.meta.env.VITE_API_URL}/chat/documents/intent`, {
    method: "POST",
    headers: authHeaders(true),
    body: JSON.stringify(payload),
  });
  return unwrap(response, "文档意图识别失败");
}

export async function deleteChatDocument(documentId: string, sessionId: string): Promise<void> {
  const response = await fetch(
    `${import.meta.env.VITE_API_URL}/chat/documents/${encodeURIComponent(documentId)}?sessionId=${encodeURIComponent(sessionId)}`,
    { method: "DELETE", headers: authHeaders() },
  );
  if (!response.ok) throw await responseError(response);
  const payload = (await response.json()) as RuoYiResponse<unknown>;
  if (payload.code !== 200) throw new Error(payload.msg || "删除文档失败");
}

function authHeaders(withJson = false): Headers {
  const userStore = useUserStore();
  const headers = new Headers();
  headers.set("Authorization", `Bearer ${userStore.token || ""}`);
  headers.set("ClientID", import.meta.env.VITE_CLIENT_ID);
  if (withJson) {
    headers.set("Content-Type", "application/json");
  }
  return headers;
}

async function responseError(response: Response): Promise<Error> {
  let message = `请求失败（HTTP ${response.status}）`;
  try {
    const payload = await response.json();
    message = payload.msg || payload.error || message;
  } catch {
    // 保留 HTTP 状态信息。
  }
  if (response.status === 401) {
    useUserStore().handleAuthExpired("/chat");
  }
  return new Error(message);
}

export async function uploadFinancialReport(
  file: File,
  sessionId: string,
): Promise<FinancialReportUploadResult> {
  const form = new FormData();
  form.append("file", file, file.name);
  form.append("sessionId", sessionId);
  const response = await fetch(`${import.meta.env.VITE_API_URL}/financial-report/upload`, {
    method: "POST",
    headers: authHeaders(),
    body: form,
  });
  if (!response.ok) {
    throw await responseError(response);
  }
  const payload = (await response.json()) as RuoYiResponse<FinancialReportUploadResult>;
  if (payload.code === 401) {
    useUserStore().handleAuthExpired("/chat");
    throw new Error(payload.msg || "登录状态已失效，请重新登录");
  }
  if (payload.code !== 200 || !payload.data) {
    throw new Error(payload.msg || "财报文件识别失败");
  }
  return payload.data;
}

export async function getLatestFinancialReportUpload(
  sessionId: string,
): Promise<FinancialReportUploadResult | undefined> {
  const response = await fetch(
    `${import.meta.env.VITE_API_URL}/financial-report/latest-upload?sessionId=${encodeURIComponent(sessionId)}`,
    { headers: authHeaders() },
  );
  if (!response.ok) throw await responseError(response);
  const payload = (await response.json()) as RuoYiResponse<FinancialReportUploadResult>;
  return payload.code === 200 && payload.data?.id ? payload.data : undefined;
}

export async function streamFinancialReportAnalysis(
  payload: FinancialReportAnalyzePayload,
  onEvent: (event: FinancialReportSseEvent) => void,
  signal?: AbortSignal,
): Promise<void> {
  const response = await fetch(`${import.meta.env.VITE_API_URL}/financial-report/analyze/stream`, {
    method: "POST",
    headers: authHeaders(true),
    body: JSON.stringify(payload),
    signal,
  });
  if (!response.ok || !response.body) {
    throw await responseError(response);
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder("utf-8");
  let buffer = "";
  let terminalEventReceived = false;

  const dispatch = (block: string) => {
    let eventType = "message";
    const dataLines: string[] = [];
    for (const line of block.split("\n")) {
      if (line.startsWith("event:")) {
        eventType = line.slice(6).trim();
      } else if (line.startsWith("data:")) {
        dataLines.push(line.slice(5).trim());
      }
    }
    if (!dataLines.length) return;
    const raw = dataLines.join("\n");
    let data: Record<string, any> = {};
    try {
      data = JSON.parse(raw);
    } catch {
      data = { content: raw };
    }
    if (eventType === "done" || eventType === "error") terminalEventReceived = true;
    onEvent({ type: eventType, ...data });
  };

  while (true) {
    const { value, done } = await reader.read();
    buffer += decoder.decode(value || new Uint8Array(), { stream: !done });
    buffer = buffer.replace(/\r\n/g, "\n");
    let boundary = buffer.indexOf("\n\n");
    while (boundary >= 0) {
      dispatch(buffer.slice(0, boundary));
      buffer = buffer.slice(boundary + 2);
      boundary = buffer.indexOf("\n\n");
    }
    if (done) {
      if (buffer.trim()) dispatch(buffer.trim());
      break;
    }
  }
  if (!terminalEventReceived) {
    throw new Error("财报分析连接提前结束，未收到完成结果，请重试");
  }
}

export async function downloadFinancialReport(reportId: string, fileName: string): Promise<void> {
  return downloadReportFile(reportId, fileName, "markdown");
}

export async function downloadFinancialReportPdf(
  reportId: string,
  fileName: string,
): Promise<void> {
  return downloadReportFile(reportId, fileName, "pdf");
}

async function downloadReportFile(
  reportId: string,
  fileName: string,
  format: "markdown" | "pdf",
): Promise<void> {
  const endpoint = format === "pdf" ? "/download/pdf" : "/download";
  const response = await fetch(
    `${import.meta.env.VITE_API_URL}/financial-report/reports/${encodeURIComponent(reportId)}${endpoint}`,
    { headers: authHeaders() },
  );
  if (!response.ok) {
    throw await responseError(response);
  }
  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = `${fileName.replace(/\.(pdf|doc|docx)$/i, "")}-财务分析报告.${format === "pdf" ? "pdf" : "md"}`;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  URL.revokeObjectURL(url);
}

export type {
  ChatDocumentIntentResult,
  FinancialReportAnalyzePayload,
  FinancialReportSseEvent,
  FinancialReportUploadResult,
} from "./types";
