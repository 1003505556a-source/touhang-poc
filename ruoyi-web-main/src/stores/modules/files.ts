import type { FilesCardProps } from 'vue-element-plus-x/types/FilesCard';
import type { FinancialReportUploadResult } from '@/api/financialReport';
// 对话聊天的文件上传列表
import { defineStore } from 'pinia';

export const useFilesStore = defineStore('files', () => {
  const filesList = ref<Array<FilesCardProps & { file: File }>>([]);
  const pendingDocumentFile = ref<File>();
  const activeDocument = ref<FinancialReportUploadResult>();
  const documentStatus = ref<'idle' | 'uploading' | 'ready' | 'partial' | 'error'>('idle');
  const documentError = ref('');

  // 设置文件列表
  const setFilesList = (list: Array<FilesCardProps & { file: File }>) => {
    filesList.value = list;
  };

  // 根据索引删除 文件
  const deleteFileByIndex = (index: number) => {
    filesList.value.splice(index, 1);
  };

  const clearFiles = () => {
    filesList.value = [];
  };

  const queueDocument = (file: File) => {
    pendingDocumentFile.value = file;
    activeDocument.value = undefined;
    documentStatus.value = 'idle';
    documentError.value = '';
  };

  const isCurrentDocument = (file: File) => pendingDocumentFile.value === file;

  const setDocumentUploading = () => {
    documentStatus.value = 'uploading';
    documentError.value = '';
  };

  const setActiveDocument = (document?: FinancialReportUploadResult) => {
    activeDocument.value = document;
    pendingDocumentFile.value = undefined;
    documentStatus.value = document
      ? (document.parse_status === 'PARTIAL' ? 'partial' : 'ready')
      : 'idle';
    documentError.value = '';
  };

  const setDocumentError = (message: string) => {
    activeDocument.value = undefined;
    pendingDocumentFile.value = undefined;
    documentStatus.value = 'error';
    documentError.value = message;
  };

  const clearDocument = () => {
    pendingDocumentFile.value = undefined;
    activeDocument.value = undefined;
    documentStatus.value = 'idle';
    documentError.value = '';
  };

  return {
    filesList,
    setFilesList,
    deleteFileByIndex,
    clearFiles,
    pendingDocumentFile,
    activeDocument,
    documentStatus,
    documentError,
    queueDocument,
    isCurrentDocument,
    setDocumentUploading,
    setActiveDocument,
    setDocumentError,
    clearDocument,
  };
});
