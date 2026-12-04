<!-- 公共聊天输入框组件 -->
<script setup lang="ts">
import type { FilesCardProps } from 'vue-element-plus-x/types/FilesCard';
import { nextTick, onMounted, ref, watch } from 'vue';
import { Sender } from 'vue-element-plus-x';
import AgentSelect from '@/components/AgentSelect/index.vue';
import FilesSelect from '@/components/FilesSelect/index.vue';
import ModelSelect from '@/components/ModelSelect/index.vue';
import ProspectusDraft from '@/components/ProspectusDraft/index.vue';
import { useAgentStore } from '@/stores/modules/agent';
import { useChatStore } from '@/stores/modules/chat';
import { useFilesStore } from '@/stores/modules/files';
import { useUserStore } from '@/stores/modules/user';

type ComposerFile = FilesCardProps & {
  file: File;
};

const props = defineProps<{
  modelValue?: string;
  loading?: boolean;
  disabled?: boolean;
  submitDisabled?: boolean;
  submitDisabledReason?: string;
  attachmentDisabled?: boolean;
}>();

const emit = defineEmits<{
  'update:modelValue': [value: string];
  'submit': [content: string];
  'cancel': [];
  'documentSelected': [file: File];
}>();

const filesStore = useFilesStore();
const userStore = useUserStore();
const agentStore = useAgentStore();
const chatStore = useChatStore();
const isLoggedIn = computed(() => !!userStore.token);
const isApplicationMode = computed(
  () => !!chatStore.currentWorkflow || !!agentStore.currentAgentInfo?.id,
);
const isDocumentFile = (item: ComposerFile) => /\.(?:pdf|doc|docx)$/i.test(item.file.name);
const documentItem = computed(() => filesStore.filesList.find(isDocumentFile));
const regularAttachments = computed(() => filesStore.filesList.filter(item => !isDocumentFile(item)));
const documentStatusText = computed(() => {
  if (filesStore.documentStatus === 'uploading')
    return '多模态识别中';
  if (filesStore.documentStatus === 'partial')
    return '识别完成，部分页面未增强';
  if (filesStore.documentStatus === 'ready')
    return '多模态识别完成';
  if (filesStore.documentStatus === 'error')
    return filesStore.documentError || '多模态识别失败，请重新上传';
  return '等待多模态识别';
});
const documentType = computed(() => documentItem.value?.file.name.toLowerCase().endsWith('.pdf')
  ? 'PDF'
  : 'DOC');

const senderValue = computed({
  get: () => props.modelValue || '',
  set: val => emit('update:modelValue', val),
});

const senderRef = ref<InstanceType<typeof Sender> | null>(null);
const prospectusRef = ref<InstanceType<typeof ProspectusDraft> | null>(null);

function isProspectusRequest(text: string) {
  const action = '(?:生成|撰写|编制|起草|制作|拟写|写|出一份)';
  const document = '(?:募集|招募)说明书';
  return !/(?:不要|不用|别|不需要)\s*(?:生成|撰写|写|编制)/.test(text)
    && (new RegExp(action + '[^。！？\\n]{0,35}' + document + '|' + document + '[^。！？\\n]{0,20}' + action).test(text)
      || /^(?:定向)?(?:募集|招募)说明书[。！!\s]*$/.test(text));
}

function openProspectus(text = '') {
  if (!isLoggedIn.value) {
    userStore.ensureLogin('/chat', '登录后即可生成募集说明书');
    return;
  }
  const files = text ? filesStore.filesList.map(item => item.file) : [];
  prospectusRef.value?.open(text, files);
}

function handleSubmit() {
  if (props.disabled || props.submitDisabled) {
    ElMessage.info(props.submitDisabledReason || '当前暂不能发送');
    return;
  }
  if (!isLoggedIn.value) {
    userStore.ensureLogin('/chat', '登录后即可开始对话');
    return;
  }

  const attachmentNames = filesStore.filesList
    .map(item => item.name || item.file.name)
    .filter(Boolean)
    .join('、');
  const content = senderValue.value.trim()
    || (attachmentNames ? `请处理上传的文件：${attachmentNames}` : '');
  if (!content) {
    ElMessage.warning('请输入内容或添加文件');
    return;
  }
  if (isProspectusRequest(senderValue.value.trim())) {
    openProspectus(content);
    return;
  }
  emit('submit', content);
}

function handleCancel() {
  emit('cancel');
}

function findFileIndex(item: FilesCardProps) {
  return filesStore.filesList.findIndex(file => file.uid === item.uid);
}

function handleDeleteCard(item: FilesCardProps) {
  const index = findFileIndex(item);
  if (index >= 0)
    filesStore.deleteFileByIndex(index);
}

function removeDocument() {
  if (!documentItem.value)
    return;
  const index = findFileIndex(documentItem.value);
  if (index >= 0)
    filesStore.deleteFileByIndex(index);
  filesStore.clearDocument();
}

// 暴露方法供父组件调用
function openHeader() {
  nextTick(() => {
    senderRef.value?.openHeader();
  });
}

function closeHeader() {
  nextTick(() => {
    senderRef.value?.closeHeader();
  });
}

// 首次在欢迎页选择文档后会创建会话并切换路由。新会话中的 ChatSender
// 挂载时文件已经在 Pinia 中，filesList.length 不再发生变化，因此需要主动展开附件区。
onMounted(() => {
  if (filesStore.filesList.length > 0)
    openHeader();
});

watch(
  () => filesStore.filesList.length,
  (val) => {
    if (val > 0) {
      openHeader();
    }
    else {
      closeHeader();
    }
  },
);

defineExpose({
  openHeader,
  closeHeader,
});
</script>

<template>
  <Sender
    ref="senderRef"
    v-model="senderValue"
    class="chat-sender"
    :auto-size="{
      maxRows: 6,
      minRows: 3,
    }"
    variant="updown"
    clearable
    allow-speech
    :loading="loading"
    :disabled="disabled"
    :submit-btn-disabled="submitDisabled"
    @submit="handleSubmit"
    @cancel="handleCancel"
  >
    <template #header>
      <div class="sender-header p-12px pt-6px pb-0px">
        <div class="attachment-list">
          <article
            v-if="documentItem"
            class="document-attachment-card"
            :class="`is-${filesStore.documentStatus}`"
          >
            <div class="document-file-icon" :class="{ 'is-word': documentType === 'DOC' }" aria-hidden="true">
              <span>{{ documentType }}</span>
            </div>
            <div class="document-file-content">
              <div class="document-file-name" :title="documentItem.file.name">
                {{ documentItem.file.name }}
              </div>
              <div class="document-file-status" role="status" aria-live="polite">
                <el-icon v-if="filesStore.documentStatus === 'uploading'" class="document-status-spinner">
                  <Loading />
                </el-icon>
                <el-icon v-else-if="filesStore.documentStatus === 'error'" class="status-error-icon">
                  <WarningFilled />
                </el-icon>
                <el-icon
                  v-else-if="['ready', 'partial'].includes(filesStore.documentStatus)"
                  class="status-success-icon"
                >
                  <CircleCheckFilled />
                </el-icon>
                <span v-else class="document-status-dot" aria-hidden="true" />
                <span :title="documentStatusText">{{ documentStatusText }}</span>
              </div>
            </div>
            <button
              type="button"
              class="document-remove-button"
              :aria-label="`移除文件 ${documentItem.file.name}`"
              title="移除文件"
              @click="removeDocument"
            >
              <el-icon><Close /></el-icon>
            </button>
          </article>
          <Attachments
            v-if="regularAttachments.length"
            :items="regularAttachments"
            :hide-upload="true"
            @delete-card="handleDeleteCard"
          >
            <template #prev-button="{ show, onScrollLeft }">
              <div
                v-if="show"
                class="prev-next-btn left-8px flex-center w-22px h-22px rounded-8px border-1px border-solid border-[rgba(0,0,0,0.08)] c-[rgba(0,0,0,.4)] hover:bg-#f3f4f6 bg-#fff font-size-10px"
                @click="onScrollLeft"
              >
                <el-icon>
                  <ArrowLeftBold />
                </el-icon>
              </div>
            </template>
            <template #next-button="{ show, onScrollRight }">
              <div
                v-if="show"
                class="prev-next-btn right-8px flex-center w-22px h-22px rounded-8px border-1px border-solid border-[rgba(0,0,0,0.08)] c-[rgba(0,0,0,.4)] hover:bg-#f3f4f6 bg-#fff font-size-10px"
                @click="onScrollRight"
              >
                <el-icon>
                  <ArrowRightBold />
                </el-icon>
              </div>
            </template>
          </Attachments>
        </div>
      </div>
    </template>
    <template #prefix>
      <div class="sender-prefix-container">
        <!-- 左侧按钮组 -->
        <div class="left-buttons">
          <AgentSelect v-if="isApplicationMode" />
          <ModelSelect v-else />
          <el-button v-if="!isApplicationMode" text @click="openProspectus()">募集说明书</el-button>
        </div>

        <!-- 右侧上传按钮 -->
        <FilesSelect
          class="ml-auto"
          :disabled="disabled || attachmentDisabled"
          @document-selected="emit('documentSelected', $event)"
        />
      </div>
    </template>
  </Sender>
  <ProspectusDraft ref="prospectusRef" />
</template>

<style scoped lang="scss">
.chat-sender {
  width: 100%;
}
.sender-header {
  padding-top: 16px !important;
  padding-right: 20px !important;
  overflow: visible;
}
.attachment-list {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: flex-start;
  width: 100%;
}
.document-attachment-card {
  position: relative;
  box-sizing: border-box;
  display: flex;
  align-items: center;
  width: min(420px, 100%);
  min-height: 88px;
  padding: 16px 44px 16px 18px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 22px;
  box-shadow: 0 2px 10px rgb(0 0 0 / 3%);
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
  &.is-ready,
  &.is-partial {
    border-color: var(--el-color-success-light-7);
  }
  &.is-error {
    border-color: var(--el-color-danger-light-7);
  }
}
.document-file-icon {
  position: relative;
  box-sizing: border-box;
  display: flex;
  flex: 0 0 42px;
  align-items: flex-end;
  justify-content: center;
  width: 42px;
  height: 52px;
  padding-bottom: 7px;
  margin-right: 16px;
  overflow: hidden;
  font-size: 11px;
  font-weight: 700;
  line-height: 1;
  color: #f04444;
  background: #fff7f7;
  border: 1px solid #ffc9c9;
  border-radius: 5px;
  &::before {
    position: absolute;
    top: -1px;
    right: -1px;
    width: 12px;
    height: 12px;
    content: '';
    background: linear-gradient(225deg, var(--el-bg-color) 49%, #ffc9c9 50%, #ffffff 54%);
  }
  &.is-word {
    color: #3478db;
    background: #f4f8ff;
    border-color: #bcd6ff;
    &::before {
      background: linear-gradient(225deg, var(--el-bg-color) 49%, #bcd6ff 50%, #ffffff 54%);
    }
  }
}
.document-file-content {
  min-width: 0;
}
.document-file-name {
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: 16px;
  font-weight: 600;
  line-height: 24px;
  color: var(--el-text-color-primary);
  white-space: nowrap;
}
.document-file-status {
  display: flex;
  gap: 7px;
  align-items: center;
  min-width: 0;
  margin-top: 4px;
  font-size: 13px;
  line-height: 20px;
  color: var(--el-text-color-secondary);
  > span:last-child {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}
.document-status-spinner {
  flex: 0 0 auto;
  animation: document-status-spin 1s linear infinite;
}
.status-success-icon {
  flex: 0 0 auto;
  color: var(--el-color-success);
}
.status-error-icon {
  flex: 0 0 auto;
  color: var(--el-color-danger);
}
.document-status-dot {
  width: 6px;
  height: 6px;
  background: var(--el-text-color-placeholder);
  border-radius: 50%;
}
.document-remove-button {
  position: absolute;
  top: -10px;
  right: -10px;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  padding: 0;
  color: var(--el-text-color-primary);
  cursor: pointer;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 50%;
  box-shadow: 0 2px 8px rgb(0 0 0 / 6%);
  transition: color 0.2s ease, background-color 0.2s ease, transform 0.2s ease;
  &:hover {
    color: var(--el-color-danger);
    background: var(--el-fill-color-light);
    transform: scale(1.04);
  }
  &:focus-visible {
    outline: 2px solid var(--el-color-primary);
    outline-offset: 2px;
  }
}

@keyframes document-status-spin {
  to {
    transform: rotate(360deg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .document-status-spinner {
    animation: none;
  }
  .document-attachment-card,
  .document-remove-button {
    transition: none;
  }
}

// 关键：让 prefix 区域扩展占满整行
:deep(.el-sender-prefix) {
  flex: 1;
  width: 100%;
}

// prefix 容器
.sender-prefix-container {
  display: flex;
  gap: 8px;
  align-items: center;
  width: 100%;
}

// 左侧按钮组
.left-buttons {
  display: flex;
  gap: 8px;
  align-items: center;
}
</style>
