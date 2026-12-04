<!-- 每个回话对应的聊天内容 -->
<script setup lang="ts">
import type { AnyObject } from "typescript-api-pro";
import type { BubbleProps } from "vue-element-plus-x/types/Bubble";
import type { BubbleListInstance } from "vue-element-plus-x/types/BubbleList";
import type { ThinkingStatus } from "vue-element-plus-x/types/Thinking";
import type { ToolCallInfo } from "./types";
import type {
  ChatFileInput,
  ChatImageInput,
  SendDTO,
  WfNodeInput,
  WfNodeInputDef,
} from "@/api/chat/types";
import { useHookFetch } from "hook-fetch/vue";
import { nextTick } from "vue";
import { useRoute } from "vue-router";
import { send } from "@/api";
import {
  classifyChatDocumentIntent,
  downloadFinancialReport,
  downloadFinancialReportPdf,
  streamFinancialReportAnalysis,
  uploadChatDocument,
} from "@/api/financialReport";
import type { FinancialReportUploadResult } from "@/api/financialReport";
import ChatSender from "@/components/ChatSender/index.vue";
import { useAgentStore } from "@/stores/modules/agent";
import { useChatStore } from "@/stores/modules/chat";
import { useFilesStore } from "@/stores/modules/files";
import { useModelStore } from "@/stores/modules/model";
import { useUserStore } from "@/stores/modules/user";
import { codeXRender } from "@/utils/markdownRenderers";
import ToolCallCard from "./components/ToolCallCard.vue";

type MessageItem = BubbleProps & {
  key: number;
  role: "ai" | "user" | "system";
  avatar: string;
  thinkingStatus?: ThinkingStatus;
  thinlCollapse?: boolean;
  reasoning_content?: string;
  class?: string;
  imagePreviews?: Array<{ name: string; url: string }>;
  filePreviews?: Array<{ name: string; size: number }>;
  financialReport?: {
    fileName: string;
    status: "uploading" | "recognizing" | "analyzing" | "done" | "invalid" | "error";
    confidence?: number;
    documentType?: string;
    pageCount?: number;
    stages: Array<{ key: string; label: string }>;
    reportId?: string;
    modelName?: string;
  };
};

const route = useRoute();
const chatStore = useChatStore();
const filesStore = useFilesStore();
const modelStore = useModelStore();
const agentStore = useAgentStore();
const userStore = useUserStore();

// 用户头像
const avatar = computed(() => {
  const userInfo = userStore.userInfo;
  return userInfo?.avatar || "https://avatars.githubusercontent.com/u/32251822?s=96&v=4";
});

const inputValue = ref("");
const chatSenderRef = ref<InstanceType<typeof ChatSender> | null>(null);
const bubbleItems = ref<MessageItem[]>([]);
const bubbleListRef = ref<BubbleListInstance | null>(null);
const financialLoading = ref(false);
const financialAbortController = ref<AbortController>();
// 文档卡片发送后仍在当前会话内保留解析结果，让后续追问可以继续做意图路由。
const conversationDocument = ref<FinancialReportUploadResult>();
const MAX_CHAT_IMAGES = 4;
const MAX_CHAT_IMAGE_SIZE = 8 * 1024 * 1024;
const MAX_CHAT_FILES = 6;
const MAX_CHAT_FILE_SIZE = 25 * 1024 * 1024;
const MAX_CHAT_FILES_TOTAL_SIZE = 40 * 1024 * 1024;
const STREAM_RENDER_INTERVAL_MS = 50;

// 模型通常按很小的 token 片段返回。直接逐 token 重排 Markdown 并滚动会造成页面上下抖动，
// 因此把同一帧附近的内容合并后再更新一次 DOM。
let pendingStreamContent = "";
let pendingReasoningContent = "";
let streamRenderTimer: ReturnType<typeof setTimeout> | undefined;

// 独立的工具调用事件列表
const toolCallEvents = ref<ToolCallInfo[]>([]);
// 工具调用事件计数器（用于生成唯一 key）
let toolCallKeyCounter = 0;

// 当前是否选中工作流（全局，与智能体互斥）
const currentBinding = computed(() => chatStore.currentWorkflow);

// 是否有工具调用事件
const hasToolCallEvents = computed(() => toolCallEvents.value.length > 0);

const copyIconMap = ref<Record<number, string>>({}); // 记录每条消息的复制按钮图标
const editingMessageKeys = ref<number[]>([]); // 跟踪多个编辑中的消息
const editedContents = ref<Record<number, string>>({}); // 存储每条消息的临时编辑内容

const {
  stream,
  loading: isLoading,
  cancel,
} = useHookFetch({
  request: send,
  onError: (err) => {
    console.warn("测试错误拦截", err);
  },
});
const documentBusy = computed(() =>
  filesStore.documentStatus === "uploading"
  || !!filesStore.pendingDocumentFile,
);
const senderLoading = computed(() => isLoading.value || financialLoading.value);

function normalizeMarkdownForDisplay(markdown: string): string {
  // remark-math 使用 $$...$$；财报模型更常输出 LaTeX 的 \[...\]。
  return markdown.split("\\[").join("$$").split("\\]").join("$$");
}

// 组件挂载初始化
onMounted(() => {
  bubbleItems.value.forEach((item) => {
    copyIconMap.value[item.key] = "CopyDocument";
  });
});

onBeforeUnmount(() => {
  if (streamRenderTimer) clearTimeout(streamRenderTimer);
  financialAbortController.value?.abort();
});

// 记录进入思考中
let isThinking = false;

watch(
  () => route.params?.id,
  async (_id_) => {
    // 切换会话时取消旧会话的财报流，防止两个长任务并发，
    // 也避免旧结果继续写入新会话的气泡。
    financialAbortController.value?.abort();
    conversationDocument.value = undefined;
    if (_id_) {
      // 切换会话时清空工具调用事件与工作流运行状态
      toolCallEvents.value = [];
      toolCallKeyCounter = 0;

      if (_id_ !== "not_login") {
        await initializeChatDocument(String(_id_));
        // 判断的当前会话id是否有聊天记录，有缓存则直接赋值展示
        if (chatStore.chatMap[`${_id_}`] && chatStore.chatMap[`${_id_}`].length) {
          bubbleItems.value = chatStore.chatMap[`${_id_}`] as MessageItem[];
          // 滚动到底部
          setTimeout(() => {
            bubbleListRef.value?.scrollToBottom();
          }, 350);
          return;
        }

        // 无缓存则请求聊天记录
        await chatStore.requestChatList(`${_id_}`);
        // 请求聊天记录后，赋值回显，并滚动到底部
        bubbleItems.value = chatStore.chatMap[`${_id_}`] as MessageItem[];

        // 滚动到底部
        setTimeout(() => {
          bubbleListRef.value?.scrollToBottom();
        }, 350);
      }

      // 如果本地有发送内容 ，则直接发送
      const v = localStorage.getItem("chatContent");
      if (v) {
        // 发送消息
        setTimeout(() => {
          startSSE(v);
        }, 350);

        localStorage.removeItem("chatContent");
      }
    }
  },
  { immediate: true, deep: true },
);

async function initializeChatDocument(sessionId: string) {
  if (!/^\d+$/.test(sessionId))
    return;
  if (filesStore.pendingDocumentFile) {
    await handleDocumentSelected(filesStore.pendingDocumentFile);
    return;
  }
  // 文档只属于上一次发送，切换/重新进入会话时不恢复为持续引用。
  filesStore.setFilesList(
    filesStore.filesList.filter(item => !/\.(pdf|doc|docx)$/i.test(item.file.name)),
  );
  filesStore.clearDocument();
}

async function handleDocumentSelected(file: File) {
  const sessionId = String(route.params?.id || "");
  if (!/^\d+$/.test(sessionId)) {
    filesStore.setDocumentError("请先创建会话后再上传文档");
    ElMessage.error("请先创建会话后再上传文档");
    return;
  }
  filesStore.setDocumentUploading();
  try {
    const document = await uploadChatDocument(file, sessionId);
    // 用户可在识别过程中移除文件；忽略已经失效的异步识别结果。
    if (!filesStore.isCurrentDocument(file))
      return;
    filesStore.setActiveDocument(document);
    const visionFailures = document.metadata?.vision_failed_pages?.length || 0;
    if (document.parse_status === "PARTIAL" || visionFailures > 0) {
      ElMessage.warning(`文档已解析，但 ${visionFailures || "部分"} 页视觉增强失败；仍可继续咨询`);
    }
    else {
      ElMessage.success(`文档解析完成：${document.page_count} 页，可开始咨询`);
    }
  }
  catch (error: any) {
    if (!filesStore.isCurrentDocument(file))
      return;
    const message = error?.message || "文档多模态解析失败";
    filesStore.setDocumentError(message);
    ElMessage.error(message);
  }
}

/** 文档已经进入请求：清空输入区卡片，解析结果由当前会话继续持有。 */
function consumeComposerDocument() {
  filesStore.setFilesList(
    filesStore.filesList.filter(item => !/\.(pdf|doc|docx)$/i.test(item.file.name)),
  );
  filesStore.clearDocument();
}

// 封装错误处理逻辑
function handleError(err: any) {
  console.error("Fetch error:", err);
}

function normalizeImageMimeType(file: File): ChatImageInput["mimeType"] | undefined {
  const mimeType = file.type.toLowerCase();
  if (
    mimeType === "image/png" ||
    mimeType === "image/jpeg" ||
    mimeType === "image/webp" ||
    mimeType === "image/gif"
  )
    return mimeType;
  const extension = file.name.split(".").pop()?.toLowerCase();
  if (extension === "png") return "image/png";
  if (extension === "jpg" || extension === "jpeg") return "image/jpeg";
  if (extension === "webp") return "image/webp";
  if (extension === "gif") return "image/gif";
  return undefined;
}

function readFileAsBase64(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error(`读取文件失败：${file.name}`));
    reader.onload = () => {
      const dataUrl = typeof reader.result === "string" ? reader.result : "";
      const separator = dataUrl.indexOf(",");
      if (separator < 0) reject(new Error(`文件编码失败：${file.name}`));
      else resolve(dataUrl.slice(separator + 1));
    };
    reader.readAsDataURL(file);
  });
}

async function buildChatImages(attachments: Array<{ file: File }>): Promise<ChatImageInput[]> {
  if (attachments.length > MAX_CHAT_IMAGES)
    throw new Error(`每次最多发送 ${MAX_CHAT_IMAGES} 张图片`);
  return Promise.all(
    attachments.map(async ({ file }) => {
      if (file.size > MAX_CHAT_IMAGE_SIZE)
        throw new Error(`图片 ${file.name} 超过 8MB，请压缩后重试`);
      const mimeType = normalizeImageMimeType(file);
      if (!mimeType)
        throw new Error(`暂不支持图片格式：${file.name}，请使用 PNG、JPG、WEBP 或 GIF`);
      return {
        name: file.name,
        mimeType,
        base64Data: await readFileAsBase64(file),
      };
    }),
  );
}

async function buildChatFiles(attachments: Array<{ file: File }>): Promise<ChatFileInput[]> {
  if (attachments.length > MAX_CHAT_FILES)
    throw new Error(`每次最多发送 ${MAX_CHAT_FILES} 个普通文件`);
  const totalSize = attachments.reduce((sum, item) => sum + item.file.size, 0);
  if (totalSize > MAX_CHAT_FILES_TOTAL_SIZE)
    throw new Error("本轮普通附件总大小超过 40MB，请分批发送");
  return Promise.all(
    attachments.map(async ({ file }) => {
      if (file.size > MAX_CHAT_FILE_SIZE)
        throw new Error(`文件 ${file.name} 超过 25MB，请压缩或分拆后重试`);
      return {
        name: file.name,
        mimeType: file.type || "application/octet-stream",
        base64Data: await readFileAsBase64(file),
      };
    }),
  );
}

async function startSSE(chatContent: string) {
  if (!userStore.token) {
    userStore.ensureLogin("/chat", "登录后即可继续当前对话");
    return;
  }

  if (documentBusy.value) {
    ElMessage.info("文档正在进行多模态解析，完成后才能发送咨询");
    return;
  }
  if (filesStore.documentStatus === "error") {
    ElMessage.error(filesStore.documentError || "文档解析失败，请重新上传");
    return;
  }

  let documentIdForChat: string | undefined;
  const parsedDocument = filesStore.activeDocument || conversationDocument.value;
  if (parsedDocument) {
    try {
      const intent = await classifyChatDocumentIntent({
        documentId: parsedDocument.id,
        sessionId: String(route.params?.id || ""),
        message: chatContent,
      });
      if (intent.route === "FINANCIAL_REPORT") {
        const handled = await startFinancialReportAnalysis(chatContent, parsedDocument);
        if (handled) {
          conversationDocument.value = undefined;
          return;
        }
        // 意图是财报分析，但文档本身不是财报时，仍用已解析内容回答本轮问题。
        documentIdForChat = parsedDocument.id;
        conversationDocument.value = parsedDocument;
      }
      else if (intent.route === "DOCUMENT_CHAT") {
        documentIdForChat = parsedDocument.id;
        // “是不是财报”等文档问答结束后继续保留上下文，下一轮可升级到财报分析。
        conversationDocument.value = parsedDocument;
      }
      else if (intent.route === "CLARIFY") {
        inputValue.value = "";
        conversationDocument.value = parsedDocument;
        consumeComposerDocument();
        addMessage(chatContent, true);
        addMessage(
          intent.clarification
            || "请确认：您希望我进行完整的财务报表分析，还是只回答这份文档中的具体问题？",
          false,
        );
        const clarification = bubbleItems.value[bubbleItems.value.length - 1];
        clarification.loading = false;
        clarification.typing = false;
        bubbleItems.value = [...bubbleItems.value];
        return;
      }
      else {
        conversationDocument.value = undefined;
      }
    }
    catch (error: any) {
      ElMessage.error(error?.message || "文档意图识别失败，请稍后重试");
      return;
    }
  }

  const imageAttachments = filesStore.filesList.filter(
    (item) =>
      item.file.type.toLowerCase().startsWith("image/") ||
      normalizeImageMimeType(item.file) !== undefined,
  );
  const fileAttachments = filesStore.filesList.filter(
    (item) =>
      !imageAttachments.some((image) => image.file === item.file)
      && !/\.(pdf|doc|docx)$/i.test(item.file.name),
  );
  let chatImages: ChatImageInput[] = [];
  let chatFiles: ChatFileInput[] = [];
  try {
    [chatImages, chatFiles] = await Promise.all([
      buildChatImages(imageAttachments),
      buildChatFiles(fileAttachments),
    ]);
  } catch (error: any) {
    ElMessage.error(error?.message || "附件读取失败");
    return;
  }

  try {
    // 发送前同步一次后台模型配置。保留用户仍然有效的手动选择，已停用/删除的模型自动切换。
    await modelStore.requestModelList();
    if (!modelStore.currentModelInfo.modelName) {
      ElMessage.warning("后台没有配置可用的对话模型");
      return;
    }

    flushPendingStreamUpdate();
    // 清空上一次的工具调用事件
    toolCallEvents.value = [];
    toolCallKeyCounter = 0;
    // 添加用户输入的消息
    inputValue.value = "";
    if (parsedDocument)
      consumeComposerDocument();
    addMessage(
      chatContent,
      true,
      imageAttachments.map((item) => ({
        name: item.file.name,
        url: String(item.url || URL.createObjectURL(item.file)),
      })),
      fileAttachments.map((item) => ({
        name: item.file.name,
        size: item.file.size,
      })),
    );
    addMessage("", false);

    // 这里有必要调用一下 BubbleList 组件的滚动到底部 手动触发 自动滚动
    bubbleListRef.value?.scrollToBottom();

    // 获取最后一条用户消息（后端做了长期记忆缓存，只需发送最新的用户消息）
    const lastUserMessage = bubbleItems.value.filter((item: any) => item.role === "user").pop();

    // 标记是否收到第一个有效数据 chunk（用于清除 loading 状态）
    let hasReceivedFirstContent = false;

    // 构造发送请求体
    const payload: SendDTO = {
      model: modelStore.currentModelInfo.modelName ?? "",
      agentId: agentStore.currentAgentInfo?.id || undefined,
      content: lastUserMessage?.content ?? "",
      images: chatImages.length ? chatImages : undefined,
      files: chatFiles.length ? chatFiles : undefined,
      documentId: documentIdForChat,
      sessionId: route.params?.id !== "not_login" ? String(route.params?.id) : undefined,
    };

    // 绑定了工作流：仅发送工作流参数，三种对话模式保持互斥
    if (currentBinding.value) {
      payload.agentId = undefined;
      payload.enableWorkFlow = true;
      payload.workFlowRunner = {
        uuid: currentBinding.value.uuid,
        inputs: buildWorkflowInputs(currentBinding.value, chatContent),
      };
    }

    for await (const chunk of stream(payload)) {
      // 处理数据块 - chunk.result 可能是字符串或对象
      // 返回 true 表示流结束
      const isStreamEnd = handleDataChunk(chunk.result as AnyObject | string);

      // 在收到第一个有效数据后清除 loading 状态（跳过连接状态事件）
      if (
        !hasReceivedFirstContent &&
        chunk.result !== ":connected" &&
        chunk.result !== ":disconnected" &&
        !isStreamEnd
      ) {
        const lastMessage = bubbleItems.value[bubbleItems.value.length - 1];
        if (lastMessage) {
          lastMessage.loading = false;
          bubbleItems.value = [...bubbleItems.value];
        }
        hasReceivedFirstContent = true;
      }

      if (isStreamEnd) {
        flushPendingStreamUpdate();
        break; // 提前结束流处理
      }
      // 等待 Vue 更新 DOM，实现真正的流式渲染
      await nextTick();
    }
  } catch (err) {
    handleError(err);
    // 出错时也要清除 loading 状态
    if (bubbleItems.value.length) {
      const lastMessage = bubbleItems.value[bubbleItems.value.length - 1];
      lastMessage.loading = false;
      bubbleItems.value = [...bubbleItems.value];
    }
  } finally {
    flushPendingStreamUpdate();
    // 本轮附件已进入用户消息气泡，不留在输入框中，避免下一轮被重复发送。
    for (const attachment of [...imageAttachments, ...fileAttachments]) {
      const index = filesStore.filesList.findIndex((item) => item.file === attachment.file);
      if (index >= 0) filesStore.deleteFileByIndex(index);
    }
    // 停止打字器状态
    if (bubbleItems.value.length) {
      const lastMessage = bubbleItems.value[bubbleItems.value.length - 1];
      lastMessage.typing = false;
      // 无条件重置 loading（停止打字动画）
      lastMessage.loading = false;
      // 重置思考状态：如果还在思考中，标记为已完成
      if (lastMessage.thinkingStatus === "thinking") {
        lastMessage.thinkingStatus = "end";
      }
      // 重置isThinking标志
      isThinking = false;
      bubbleItems.value = [...bubbleItems.value];
    }
  }
}

async function startFinancialReportAnalysis(
  chatContent: string,
  upload: FinancialReportUploadResult,
): Promise<boolean> {
  // RuoYi 会话使用 Snowflake Long，超过 Number.MAX_SAFE_INTEGER，必须全程保留字符串。
  const sessionId = String(route.params?.id || "");
  const selectedModelName = modelStore.currentModelInfo.modelName?.trim() || "";
  if (!/^\d+$/.test(sessionId)) {
    ElMessage.error("当前会话无效，请重新进入聊天页面");
    return true;
  }
  if (!selectedModelName) {
    ElMessage.warning("请先在聊天框选择分析模型");
    return true;
  }

  financialLoading.value = true;
  let assistant: MessageItem | undefined;
  let requestController: AbortController | undefined;

  try {
    if (!upload.is_financial) {
      console.info("文档未识别为财报，继续普通聊天流程", {
        fileName: upload.original_name,
        documentType: upload.document_type,
        confidence: upload.confidence,
      });
      ElMessage.info("该文档不是财报，已转入普通聊天流程");
      return false;
    }

    const prompt = chatContent.trim() || `请识别并分析上传的财报文档：${upload.original_name}`;
    inputValue.value = "";
    consumeComposerDocument();
    addMessage(prompt, true);
    addMessage("", false);
    const reportAssistant = bubbleItems.value[bubbleItems.value.length - 1];
    assistant = reportAssistant;
    reportAssistant.financialReport = {
      fileName: upload.original_name,
      status: "analyzing",
      confidence: upload.confidence,
      documentType: upload.document_type,
      pageCount: upload.page_count,
      stages: [
        { key: "upload", label: `文档解析完成，共 ${upload.page_count} 页` },
        {
          key: "classify",
          label: `确认财报：${upload.document_type}（置信度 ${Math.round(upload.confidence * 100)}%）`,
        },
      ],
      modelName: selectedModelName,
    };
    requestController = new AbortController();
    financialAbortController.value = requestController;
    bubbleItems.value = [...bubbleItems.value];
    bubbleListRef.value?.scrollToBottom();

    const reportState = reportAssistant.financialReport;
    reportAssistant.loading = false;
    await streamFinancialReportAnalysis(
      {
        uploadId: upload.id,
        sessionId,
        instruction: prompt,
        fileName: upload.original_name,
        modelName: selectedModelName,
      },
      (event) => {
        if (event.type === "stage" && event.key && event.label) {
          const existing = reportState.stages.find((item) => item.key === event.key);
          if (existing) existing.label = event.label;
          else reportState.stages.push({ key: event.key, label: event.label });
        } else if (event.type === "token" && event.content) {
          reportAssistant.loading = false;
          queueContentChunk(event.content);
        } else if (event.type === "done") {
          flushPendingStreamUpdate();
          reportState.status = "done";
          reportState.reportId = event.report_id;
          reportState.modelName = event.model || selectedModelName;
          const analysisTitle =
            event.analysis_title ||
            (event.dimension_count === 1 ? "专项分析" : `${event.dimension_count || 0}维分析报告`);
          reportState.stages.push({
            key: "report",
            label: `${reportState.modelName} ${analysisTitle}已生成并写入会话历史`,
          });
        } else if (event.type === "error") {
          flushPendingStreamUpdate();
          throw new Error(event.message || "财报分析失败");
        }
        if (event.type !== "token") bubbleItems.value = [...bubbleItems.value];
      },
      requestController.signal,
    );
    if (reportState.status !== "done")
      throw new Error("财报分析连接已结束，但未收到完成结果，请重试");
    return true;
  } catch (error: any) {
    const aborted = error?.name === "AbortError";
    if (assistant) {
      assistant.loading = false;
      assistant.financialReport!.status = "error";
      if (aborted) {
        const stages = assistant.financialReport!.stages;
        const cancelled = stages.find((item) => item.key === "cancelled");
        if (cancelled) cancelled.label = "财报分析已取消";
        else stages.push({ key: "cancelled", label: "财报分析已取消" });
      }
    }
    if (!aborted) {
      const message = error?.message || "财报分析失败";
      if (assistant && !assistant.content) {
        assistant.content = `> ❌ ${message}`;
      }
      ElMessage.error(message);
    }
    return true;
  } finally {
    flushPendingStreamUpdate();
    if (assistant) {
      assistant.loading = false;
      assistant.typing = false;
    }
    financialLoading.value = false;
    if (financialAbortController.value === requestController)
      financialAbortController.value = undefined;
    if (assistant) bubbleItems.value = [...bubbleItems.value];
  }
}

/**
 * 根据工作流绑定的 start 节点输入定义构造运行输入。
 * 约定：把本轮聊天内容填进第一个文本输入(type===1)；其它输入沿用绑定里预填的值。
 */
function buildWorkflowInputs(
  binding: { startInputs: WfNodeInputDef[]; inputs: WfNodeInput[] },
  chatContent: string,
): WfNodeInput[] {
  const base =
    binding.inputs && binding.inputs.length
      ? binding.inputs.map((i) => ({ ...i, content: { ...i.content } }))
      : defaultInputsFromDefs(binding.startInputs);
  const textInput = base.find((i) => i.content.type === 1);
  if (textInput) {
    textInput.content.value = chatContent;
  }
  return base;
}

function defaultInputsFromDefs(defs: WfNodeInputDef[]): WfNodeInput[] {
  return (defs || []).map((d) => ({
    uuid: d.uuid,
    name: d.name,
    content: { title: d.title, value: null, type: d.type },
    required: d.required,
  }));
}

// 封装数据处理逻辑
function handleDataChunk(chunk: AnyObject | string): boolean {
  console.log("[SSE] 收到 chunk:", chunk, "type:", typeof chunk);

  try {
    let dataObj: AnyObject | null = null;
    let eventType = "";
    let rawDataStr = "";

    if (typeof chunk === "string") {
      if (chunk === ":connected" || chunk === ":disconnected") {
        console.log("[SSE] 连接状态:", chunk);
        return false;
      }

      const lines = chunk.split("\n");
      for (const line of lines) {
        if (line.startsWith("event:")) {
          eventType = line.substring(6).trim();
        } else if (line.startsWith("data:")) {
          rawDataStr = line.substring(5).trim();
          try {
            dataObj = JSON.parse(rawDataStr);
          } catch {
            console.warn("[SSE] JSON 解析失败:", rawDataStr);
          }
        }
      }

      // 工作流事件优先处理（事件名带方括号，如 [NODE_CHUNK_*] / [START] / [DONE]）
      if (eventType.startsWith("[")) {
        return handleWorkflowEvent(eventType, rawDataStr, dataObj);
      }

      if (eventType === "done" || dataObj?.done === true) {
        console.log("[SSE] 流结束");
        return true;
      }

      if (eventType === "mcp" && dataObj) {
        handleMcpEvent(dataObj);
        return false;
      }

      if (dataObj && eventType === "content") {
        const content = dataObj.content || "";
        if (content) {
          queueContentChunk(content);
        }
        const reasoningContent = dataObj.reasoning_content || "";
        if (reasoningContent) {
          queueReasoningChunk(reasoningContent);
        }
      }
    } else if (typeof chunk === "object" && chunk !== null) {
      const reasoningChunk = chunk?.choices?.[0]?.delta?.reasoning_content;
      if (reasoningChunk) {
        queueReasoningChunk(reasoningChunk);
      }

      const parsedChunk = chunk?.choices?.[0]?.delta?.content;
      if (parsedChunk) {
        queueContentChunk(parsedChunk);
      }

      const directContent = chunk?.content;
      if (directContent) {
        queueContentChunk(directContent);
      }
    }
  } catch (err) {
    console.error("解析数据时出错:", err);
  }

  return false;
}

/**
 * 工作流 SSE 事件分发。事件名带方括号，来自后端 WorkflowEngine / AdiConstant.SSEEventName：
 * [START] / [DONE] / [ERROR] / [NODE_RUN_<uuid>] / [NODE_INPUT_<uuid>]
 * / [NODE_OUTPUT_<uuid>] / [NODE_CHUNK_<uuid>]
 * 返回 true 表示流结束。
 */
function handleWorkflowEvent(
  eventName: string,
  rawData: string,
  dataObj: AnyObject | null,
): boolean {
  // [START] 工作流已启动
  if (eventName === "[START]") {
    return false;
  }

  // [DONE] 流结束
  if (eventName === "[DONE]") {
    console.log("[SSE] 工作流流结束");
    return true;
  }

  // [ERROR]
  if (eventName === "[ERROR]") {
    const errMsg = (dataObj?.msg as string) || rawData || "工作流执行失败";
    const lastMessage = bubbleItems.value[bubbleItems.value.length - 1];
    if (lastMessage) {
      lastMessage.loading = false;
      lastMessage.content += `\n\n> ❌ ${errMsg}`;
      bubbleItems.value = [...bubbleItems.value];
    }
    ElMessage.error(errMsg);
    return true;
  }

  // 节点运行状态不在对话区单独展示，仅保留最终流式回答。
  if (eventName.startsWith("[NODE_RUN_")) {
    return false;
  }

  // [NODE_CHUNK_<uuid>] LLM 流式文本块：追加到当前 assistant 气泡
  if (eventName.startsWith("[NODE_CHUNK_")) {
    if (rawData) {
      // 去掉后端可能加的多行分隔标记
      const text = rawData.replace(/-_wrap_-/g, "\n");
      queueContentChunk(text);
    }
    return false;
  }

  // 节点输入属于流程内部明细，对话模式下不弹出节点卡片。
  if (eventName.startsWith("[NODE_INPUT_")) {
    return false;
  }

  // 节点输出属于流程内部明细，对话模式下不弹出节点卡片。
  if (eventName.startsWith("[NODE_OUTPUT_")) {
    return false;
  }

  // 其它未知带方括号事件忽略
  return false;
}

function handleMcpEvent(dataObj: AnyObject) {
  console.log("[SSE] MCP 事件:", dataObj);

  try {
    const content =
      typeof dataObj.content === "string" ? JSON.parse(dataObj.content) : dataObj.content;

    const toolName = content.name || "Unknown Tool";
    const toolStatus = content.status || "pending";
    const toolResult = content.result || null;

    if (toolStatus === "pending") {
      const toolInfo: ToolCallInfo = {
        key: ++toolCallKeyCounter,
        name: toolName,
        status: "pending",
        result: null,
        timestamp: Date.now(),
      };
      toolCallEvents.value = [...toolCallEvents.value, toolInfo];
    } else {
      const index = toolCallEvents.value.findIndex(
        (t) => t.name === toolName && t.status === "pending",
      );
      if (index >= 0) {
        const updatedEvents = [...toolCallEvents.value];
        updatedEvents[index] = {
          ...updatedEvents[index],
          status: toolStatus,
          result: toolResult,
          timestamp: Date.now(),
        };
        toolCallEvents.value = updatedEvents;
      } else {
        const toolInfo: ToolCallInfo = {
          key: ++toolCallKeyCounter,
          name: toolName,
          status: toolStatus,
          result: toolResult,
          timestamp: Date.now(),
        };
        toolCallEvents.value = [...toolCallEvents.value, toolInfo];
      }
    }

    console.log("[SSE] 工具调用列表:", toolCallEvents.value);
  } catch (err) {
    console.error("[SSE] MCP 事件解析失败:", err);
  }
}

function queueContentChunk(content: string) {
  pendingStreamContent += content;
  scheduleStreamUpdate();
}

function queueReasoningChunk(content: string) {
  pendingReasoningContent += content;
  scheduleStreamUpdate();
}

function scheduleStreamUpdate() {
  if (streamRenderTimer) return;
  streamRenderTimer = setTimeout(() => {
    streamRenderTimer = undefined;
    flushPendingStreamUpdate();
  }, STREAM_RENDER_INTERVAL_MS);
}

function flushPendingStreamUpdate() {
  if (streamRenderTimer) {
    clearTimeout(streamRenderTimer);
    streamRenderTimer = undefined;
  }
  if (!pendingStreamContent && !pendingReasoningContent) return;

  const content = pendingStreamContent;
  const reasoning = pendingReasoningContent;
  pendingStreamContent = "";
  pendingReasoningContent = "";

  const lastMessage = bubbleItems.value[bubbleItems.value.length - 1];
  if (!lastMessage) return;
  if (reasoning) {
    lastMessage.thinkingStatus = "thinking";
    lastMessage.loading = true;
    lastMessage.thinlCollapse = true;
    lastMessage.reasoning_content += reasoning;
  }
  if (content) applyContentChunk(lastMessage, content);
  bubbleItems.value = [...bubbleItems.value];
  // BubbleList 自带 ResizeObserver，会在用户位于底部时跟随内容增长；
  // 这里不再逐 token 强制 scrollToBottom，用户手动上翻后也不会被拉回。
}

function applyContentChunk(lastMessage: MessageItem, content: string) {
  let currentText = content;

  if (!isThinking && currentText.includes("<think")) {
    const thinkIdx = currentText.indexOf("<think");
    if (thinkIdx > 0) {
      const beforeThink = currentText.substring(0, thinkIdx);
      lastMessage.content += beforeThink;
    }
    currentText = currentText.substring(thinkIdx + 7);
    isThinking = true;
    lastMessage.thinkingStatus = "thinking";
    lastMessage.loading = true;
    lastMessage.thinlCollapse = true;
  }

  if (isThinking && currentText.includes("</think")) {
    const thinkEndIdx = currentText.indexOf("</think");
    if (thinkEndIdx > 0) {
      const thinkContent = currentText.substring(0, thinkEndIdx);
      lastMessage.reasoning_content += thinkContent;
    }
    currentText = currentText.substring(thinkEndIdx + 8);
    isThinking = false;
    lastMessage.thinkingStatus = "end";
    lastMessage.loading = false;
  }

  if (currentText) {
    if (isThinking) {
      lastMessage.reasoning_content += currentText;
    } else {
      lastMessage.content += currentText;
    }
  }
}

async function cancelSSE() {
  if (financialAbortController.value) {
    financialAbortController.value.abort();
  }
  cancel();
  flushPendingStreamUpdate();
  if (bubbleItems.value.length) {
    bubbleItems.value[bubbleItems.value.length - 1].typing = false;
  }
}

async function downloadReport(item: MessageItem) {
  const reportId = item.financialReport?.reportId;
  if (!reportId) return;
  try {
    await downloadFinancialReport(reportId, item.financialReport!.fileName);
    ElMessage.success("分析报告已下载");
  } catch (error: any) {
    ElMessage.error(error?.message || "报告下载失败");
  }
}

async function downloadPdfReport(item: MessageItem) {
  const reportId = item.financialReport?.reportId;
  if (!reportId) return;
  try {
    await downloadFinancialReportPdf(reportId, item.financialReport!.fileName);
    ElMessage.success("PDF 分析报告已下载");
  } catch (error: any) {
    ElMessage.error(error?.message || "PDF 报告下载失败");
  }
}

function copyToClipboard(text: string, key: number) {
  navigator.clipboard
    .writeText(text)
    .then(() => {
      copyIconMap.value[key] = "Check";
      setTimeout(() => {
        copyIconMap.value[key] = "CopyDocument";
      }, 2000);
    })
    .catch((err) => {
      console.error("复制失败:", err);
      ElMessage.error("复制失败，请手动复制");
    });
}

function addMessage(
  message: string,
  isUser: boolean,
  imagePreviews: Array<{ name: string; url: string }> = [],
  filePreviews: Array<{ name: string; size: number }> = [],
) {
  const i = bubbleItems.value.length;
  const obj: MessageItem = {
    key: i,
    avatar: isUser
      ? avatar.value
      : "https://cube.elemecdn.com/0/88/03b0d39583f48206768a7534e55bcpng.png",
    avatarSize: "32px",
    role: isUser ? "user" : "system",
    placement: isUser ? "end" : "start",
    isMarkdown: !isUser,
    loading: !isUser,
    content: message || "",
    reasoning_content: "",
    thinkingStatus: "start",
    thinlCollapse: false,
    noStyle: !isUser,
    imagePreviews,
    filePreviews,
  };
  bubbleItems.value.push(obj);
}

function getImagePreviewUrls(item: MessageItem): string[] {
  return (item.imagePreviews || []).map((preview) => preview.url);
}

function handleChange(_payload: { value: boolean; status: ThinkingStatus }) {}

function startEditing(item: MessageItem) {
  if (!editingMessageKeys.value.includes(item.key)) {
    editingMessageKeys.value.push(item.key);
    editedContents.value[item.key] = item.content || "";
  }
  item.noStyle = true;
  item.class = "editing-bubble";
}

function cancelEditingByKey(key: number) {
  const item = bubbleItems.value.find((i) => i.key === key);
  if (item) {
    item.noStyle = false;
    item.class = "";
  }
  editingMessageKeys.value = editingMessageKeys.value.filter((k) => k !== key);
  delete editedContents.value[key];
}

function sendMessageByKey(key: number) {
  const newContent = editedContents.value[key];
  if (newContent) {
    startSSE(newContent);
    cancelEditingByKey(key);
  }
}
</script>

<template>
  <div class="chat-with-id-container">
    <div class="chat-warp">
      <!-- 工具调用事件区域 -->
      <Transition name="tool-events-fade">
        <div v-if="hasToolCallEvents" class="tool-events-wrapper">
          <ToolCallCard v-for="tool in toolCallEvents" :key="tool.key" :tool-info="tool" />
        </div>
      </Transition>

      <BubbleList ref="bubbleListRef" :list="bubbleItems" max-height="calc(100vh - 240px)">
        <template #header="{ item }">
          <Thinking
            v-if="item.reasoning_content"
            v-model="item.thinlCollapse"
            :content="item.reasoning_content"
            :status="item.thinkingStatus"
            class="thinking-chain-warp"
            @change="handleChange"
          />
        </template>

        <template #content="{ item }">
          <XMarkdown
            v-if="item.content && item.role === 'system'"
            :markdown="normalizeMarkdownForDisplay(item.content)"
            :code-x-render="codeXRender"
            :enable-latex="true"
            class="markdown-body"
            :themes="{ light: 'github-light', dark: 'github-dark' }"
            default-theme-mode="dark"
          />
          <div v-if="item.financialReport" class="financial-report-card">
            <div class="report-card-title">
              <el-icon><DocumentChecked /></el-icon>
              <span>{{ item.financialReport.fileName }}</span>
              <el-tag
                size="small"
                :type="
                  item.financialReport.status === 'done'
                    ? 'success'
                    : item.financialReport.status === 'invalid' ||
                        item.financialReport.status === 'error'
                      ? 'danger'
                      : 'primary'
                "
              >
                {{
                  item.financialReport.status === "done"
                    ? "报告已完成"
                    : item.financialReport.status === "invalid"
                      ? "非财报"
                      : item.financialReport.status === "error"
                        ? "处理失败"
                        : "分析中"
                }}
              </el-tag>
            </div>
            <div v-if="item.financialReport.pageCount" class="report-meta">
              {{ item.financialReport.documentType }} · {{ item.financialReport.pageCount }} 页 ·
              识别置信度 {{ Math.round((item.financialReport.confidence || 0) * 100) }}%
              <span v-if="item.financialReport.modelName">
                · 分析模型 {{ item.financialReport.modelName }}</span
              >
            </div>
            <div class="report-stages">
              <div
                v-for="stage in item.financialReport.stages"
                :key="stage.key"
                class="report-stage"
              >
                <el-icon class="stage-check">
                  <CircleCheckFilled />
                </el-icon>
                <span>{{ stage.label }}</span>
              </div>
            </div>
            <div v-if="item.financialReport.reportId" class="download-report-actions">
              <el-button
                type="primary"
                class="download-report-btn"
                @click="downloadPdfReport(item)"
              >
                <el-icon><Download /></el-icon>
                下载 PDF 分析报告
              </el-button>
              <el-button plain class="download-report-btn" @click="downloadReport(item)">
                下载 Markdown
              </el-button>
            </div>
          </div>
          <div v-if="item.content && item.role === 'user'" class="userContent">
            <div class="user-bubble" :class="{ editing: editingMessageKeys.includes(item.key) }">
              <template v-if="!editingMessageKeys.includes(item.key)">
                <div v-if="item.imagePreviews?.length" class="user-image-previews">
                  <el-image
                    v-for="image in item.imagePreviews"
                    :key="image.url"
                    :src="image.url"
                    :preview-src-list="getImagePreviewUrls(item)"
                    :alt="image.name"
                    fit="cover"
                    class="user-image-preview"
                  />
                </div>
                <div v-if="item.filePreviews?.length" class="user-file-previews">
                  <div v-for="file in item.filePreviews" :key="file.name" class="user-file-preview">
                    <el-icon><Document /></el-icon>
                    <span>{{ file.name }}</span>
                    <small>{{ Math.max(1, Math.round(file.size / 1024)) }} KB</small>
                  </div>
                </div>
                <div class="user-content">
                  {{ item.content }}
                </div>
              </template>

              <template v-else>
                <div class="edit-card">
                  <el-input
                    v-model="editedContents[item.key]"
                    type="textarea"
                    autosize
                    class="edit-input"
                  />
                  <div class="edit-actions">
                    <el-button size="small" @click="cancelEditingByKey(item.key)"> 取消 </el-button>
                    <el-button type="primary" size="small" @click="sendMessageByKey(item.key)">
                      发送
                    </el-button>
                  </div>
                </div>
              </template>
            </div>

            <div v-if="!editingMessageKeys.includes(item.key)" class="copy-button-container">
              <el-tooltip content="复制" placement="bottom">
                <el-button
                  class="copy-btn"
                  :icon="copyIconMap[item.key] || 'CopyDocument'"
                  size="small"
                  @click="copyToClipboard(item.content, item.key)"
                />
              </el-tooltip>
              <el-tooltip content="编辑" placement="bottom">
                <el-button class="copy-btn" icon="Edit" size="small" @click="startEditing(item)" />
              </el-tooltip>
            </div>
          </div>
        </template>
      </BubbleList>

      <div class="sender-wrapper">
        <ChatSender
          ref="chatSenderRef"
          v-model="inputValue"
          :loading="senderLoading"
          :submit-disabled="documentBusy"
          :attachment-disabled="documentBusy"
          submit-disabled-reason="文档正在进行多模态解析，解析完成后即可发送"
          @document-selected="handleDocumentSelected"
          @submit="startSSE"
          @cancel="cancelSSE"
        />
      </div>
    </div>
  </div>
</template>

<style scoped lang="scss">
.user-image-previews {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 160px));
  gap: 8px;
  margin-bottom: 8px;
}

.user-image-preview {
  width: 160px;
  height: 112px;
  overflow: hidden;
  border: 1px solid rgb(0 0 0 / 8%);
  border-radius: 10px;
}

.user-file-previews {
  display: grid;
  gap: 6px;
  margin-bottom: 8px;
}

.user-file-preview {
  display: flex;
  align-items: center;
  gap: 7px;
  max-width: 360px;
  padding: 8px 10px;
  color: #364152;
  background: rgb(255 255 255 / 72%);
  border: 1px solid rgb(0 0 0 / 7%);
  border-radius: 9px;

  span {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  small {
    flex: none;
    color: #8a94a3;
  }
}

.user-bubble.editing {
  background: transparent !important;
  padding: 0;
}

:deep(.editing-bubble.el-bubble) {
  display: flex !important;
  width: 100% !important;
  justify-content: flex-start !important;
}

:deep(.editing-bubble .el-bubble__content) {
  flex: 1 !important;
  max-width: none !important;
  width: 100% !important;
}

.edit-card {
  width: 500px;
  box-sizing: border-box;
  border: 1px solid #dcdfe6;
  border-radius: 16px;
  padding: 12px;
  background: #ffffff;
  transition: all 0.2s ease;
}

.edit-input :deep(.el-textarea__inner) {
  border: none !important;
  box-shadow: none !important;
  background: transparent !important;
  resize: none;
  padding: 0;
  font-size: 14px;
}

.edit-actions {
  margin-top: 12px;
  display: flex;
  justify-content: flex-end;
  gap: 4px;
}

.financial-report-card {
  width: min(680px, calc(100vw - 120px));
  margin: 4px 4px 14px;
  padding: 14px 16px;
  border: 1px solid #d9e9ff;
  border-radius: 14px;
  background: linear-gradient(135deg, #f7fbff 0%, #ffffff 70%);
  box-shadow: 0 8px 24px rgb(64 158 255 / 8%);
}

.report-card-title {
  display: flex;
  align-items: center;
  gap: 8px;
  color: #1f2d3d;
  font-weight: 600;

  span:nth-child(2) {
    min-width: 0;
    flex: 1;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.report-meta {
  margin: 8px 0 10px 24px;
  color: #7a8493;
  font-size: 12px;
}

.report-stages {
  display: grid;
  gap: 6px;
  padding: 8px 0 2px 24px;
}

.report-stage {
  display: flex;
  align-items: center;
  gap: 7px;
  color: #596579;
  font-size: 13px;
}

.stage-check {
  color: #409eff;
}

.download-report-actions {
  margin: 12px 0 0 24px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.download-report-btn {
  margin: 0;
}

.copy-button-container {
  position: absolute;
  bottom: -28px;
  right: -10px;
  transform: translateY(10px);
  transition: all 0.3s ease;
  pointer-events: none;
  display: flex;
  justify-content: flex-end;

  .copy-btn {
    width: 24px;
    height: 24px;
    padding: 0;
    font-size: 16px;
    cursor: pointer;
    pointer-events: auto;
    border: none !important;
    color: #91949a;
    :deep(svg) {
      stroke-width: 3 !important;
    }

    &:hover {
      border-radius: 50%;
      transition: background-color 0.2s;
      background-color: #f1efef;
    }
  }
}

.chat-with-id-container {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 100%;
  max-width: 800px;
  height: 100%;

  .chat-warp {
    display: flex;
    flex-direction: column;
    justify-content: space-between;
    width: 100%;
    height: calc(100vh - 60px);

    .thinking-chain-warp {
      margin-bottom: 12px;
    }

    .tool-events-wrapper {
      padding: 12px;
    }

    .tool-events-fade-enter-active,
    .tool-events-fade-leave-active {
      transition: all 0.3s ease;
    }

    .tool-events-fade-enter-from,
    .tool-events-fade-leave-to {
      opacity: 0;
      transform: translateY(-10px);
    }

    .sender-wrapper {
      position: relative;
      width: 100%;
      margin-bottom: 22px;
    }
  }

  :deep() {
    .el-bubble-list {
      padding-top: 24px;
      // 组件库默认 smooth；流式 Markdown 高频变高时会反复重启动画并产生上下抖动。
      scroll-behavior: auto !important;
      overflow-anchor: none;
      overscroll-behavior: contain;
    }
    .el-bubble {
      padding: 0 12px;
      padding-bottom: 24px;
    }
    .el-typewriter {
      overflow: hidden;
      border-radius: 12px;
    }
    .user-content {
      white-space: pre-wrap;
    }
    .markdown-body {
      background-color: transparent;
      width: auto;
      max-width: none;
      overflow: visible;
    }
    .markdown-body .katex-display {
      margin: 14px 0;
      padding: 12px 14px;
      overflow-x: auto;
      overflow-y: hidden;
      border: 1px solid #d9e9ff;
      border-radius: 10px;
      background: #f7fbff;
      color: #26364a;
    }
    .markdown-body .katex-display > .katex {
      font-size: 1.02em;
    }
    .markdown-elxLanguage-header-div {
      top: -25px !important;
    }
    .elx-xmarkdown-container {
      padding: 8px 4px;
      width: 100%;
      overflow: visible;
    }
  }
}
</style>
