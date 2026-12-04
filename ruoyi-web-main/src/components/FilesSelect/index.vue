<!-- 文件上传 -->
<script setup lang="ts">
import type { FilesCardProps } from 'vue-element-plus-x/types/FilesCard';
import { ElMessage } from 'element-plus';
import { useFilesStore } from '@/stores/modules/files';

type FilesList = FilesCardProps & {
  file: File;
};

const props = defineProps<{ disabled?: boolean }>();
const emit = defineEmits<{
  documentSelected: [file: File];
}>();
const filesStore = useFilesStore();
const fileInputRef = ref<HTMLInputElement>();

function createFileUid() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function')
    return crypto.randomUUID();
  return `file-${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

function handleFileChange(event: Event) {
  const input = event.target as HTMLInputElement;
  const files = input.files;
  if (!files)
    return;
  const documents = Array.from(files).filter(file => /\.(?:pdf|doc|docx)$/i.test(file.name));
  if (documents.length > 1) {
    ElMessage.warning('每个会话一次只能解析一份 PDF 或 Word 文档');
    input.value = '';
    return;
  }
  if (documents[0]?.size > 100 * 1024 * 1024) {
    ElMessage.error('文档不能超过 100MB');
    input.value = '';
    return;
  }
  const arr = [] as FilesList[];
  for (let i = 0; i < files!.length; i++) {
    const file = files![i];
    arr.push({
      // 远程服务器使用 HTTP 访问时 randomUUID 不可用，需要兼容非安全上下文。
      uid: createFileUid(), // 不写 uid，文件列表展示不出来，elx 1.2.0 bug 待修复
      name: file.name,
      fileSize: file.size,
      file,
      maxWidth: '200px',
      // 多模态文档使用聊天输入框中的自定义卡片提供移除操作。
      showDelIcon: true,
      imgPreview: true, // 显示图片预览
      imgVariant: 'square', // 图片预览的形状
      url: URL.createObjectURL(file), // 图片预览地址
    });
  }
  if (arr.length) {
    const documentItem = arr.find(item => /\.(?:pdf|doc|docx)$/i.test(item.file.name));
    const retained = filesStore.filesList.filter(item => !/\.(?:pdf|doc|docx)$/i.test(item.file.name));
    filesStore.setFilesList(documentItem ? [...retained, ...arr] : [...filesStore.filesList, ...arr]);
    if (documentItem) {
      filesStore.queueDocument(documentItem.file);
      // 首次上传需要先创建会话；在会话创建和路由切换期间也立即展示识别反馈，避免卡片空白。
      filesStore.setDocumentUploading();
      emit('documentSelected', documentItem.file);
      ElMessage.info(`正在多模态解析 ${documentItem.file.name}，解析期间可继续输入`);
    }
    else {
      ElMessage.success(`已添加 ${arr.length} 个文件，点击发送后上传`);
    }
  }
  // 允许连续选择同一个文件。
  input.value = '';
}

function handleUploadFiles() {
  if (props.disabled)
    return;
  fileInputRef.value?.click();
}
</script>

<template>
  <div class="files-select">
    <input
      ref="fileInputRef"
      class="file-input"
      type="file"
      accept="*/*"
      multiple
      :disabled="disabled"
      @change="handleFileChange"
    >
    <button
      type="button"
      class="files-select-btn"
      title="上传文件或图片"
      aria-label="上传文件或图片"
      :disabled="disabled"
      @click="handleUploadFiles"
    >
      <el-icon class="files-icon">
        <Paperclip />
      </el-icon>
    </button>
  </div>
</template>

<style scoped lang="scss">
.file-input {
  display: none;
}

.files-select-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  cursor: pointer;
  padding: 0;
  user-select: none;
  background-color: #fff;
  border: 1px solid rgb(0 0 0 / 10%);
  border-radius: 50%;
  transition: all 0.2s ease;

  &:disabled {
    cursor: not-allowed;
    opacity: 0.5;
  }

  &:hover {
    background-color: rgb(0 0 0 / 4%);
    border-color: rgb(0 0 0 / 15%);
  }

  .files-icon {
    width: 14px;
    height: 14px;
    font-size: 14px;
    color: rgb(0 0 0 / 65%);
  }
}
</style>
