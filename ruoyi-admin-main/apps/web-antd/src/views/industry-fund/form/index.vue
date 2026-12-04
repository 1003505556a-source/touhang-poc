<script setup lang="ts">
import type {
  IndustryFundFieldSuggestion,
  IndustryFundMaterial,
  IndustryFundRecognitionTask,
} from '#/api/industry-fund/draft/model';

import {
  computed,
  onBeforeUnmount,
  onMounted,
  reactive,
  ref,
  watch,
} from 'vue';
import { useRoute, useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';

import {
  Button,
  Card,
  Col,
  DatePicker,
  Drawer,
  Form,
  Input,
  InputNumber,
  message,
  Modal,
  Popconfirm,
  Progress,
  Radio,
  Row,
  Select,
  Space,
  Spin,
  Table,
  Tabs,
  Tag,
  TreeSelect,
  Upload,
} from 'ant-design-vue';

import { uploadApi } from '#/api';
import {
  draftExport,
  draftInfo,
  draftUpdate,
  formatExperienceList,
  formatExperiencePreview,
  formatExperiencePublish,
  formatExperienceRemove,
  formatExperienceStatus,
  industryFundOptionQuery,
  industryFundOptionTree,
  materialBind,
  materialList,
  materialPreview,
  materialRemove,
  materialReparse,
  recognitionApply,
  recognitionCancel,
  recognitionEvents,
  recognitionLatest,
  recognitionStart,
  recognitionSuggestions,
  recognitionTask,
} from '#/api/industry-fund/draft';

import { fundFormSections, fundOptionFields } from './form-schema';

const route = useRoute();
const router = useRouter();
const id = computed(() => route.params.id as string);
const validId = computed(() => /^\d+$/.test(id.value));
const loading = ref(true);
const saving = ref(false);
const materialVisible = ref(false);
const uploading = ref(false);
const materials = ref<IndustryFundMaterial[]>([]);
const materialPreviewVisible = ref(false);
const materialPreviewUrl = ref('');
const materialPreviewName = ref('');
const materialPreviewMimeType = ref('');
const materialPreviewingId = ref<number | string>();
const materialPreviewIsPdf = computed(
  () =>
    materialPreviewMimeType.value.includes('pdf') ||
    materialPreviewName.value.toLowerCase().endsWith('.pdf'),
);
const materialPreviewIsImage = computed(
  () =>
    materialPreviewMimeType.value.startsWith('image/') ||
    /\.(?:gif|jpe?g|png|webp)$/i.test(materialPreviewName.value),
);
const recognition = ref<IndustryFundRecognitionTask>();
const suggestions = ref<IndustryFundFieldSuggestion[]>([]);
const selectedSuggestionIds = ref<Array<number | string>>([]);
const recognizing = ref(false);
const applying = ref(false);
const hasAppliedSuggestions = ref(false);
const autoFilledFields = ref(new Set<string>());
const manuallyFilledFields = ref(new Set<string>());
const appliedRecognitionTaskIds = new Set<number | string>();
const experienceVisible = ref(false);
const experiencePublishing = ref(false);
const experience = reactive<any>({
  materialId: undefined,
  name: '',
  content: '',
});
const experienceManageVisible = ref(false);
const experiences = ref<Array<Record<string, any>>>([]);
let materialTimer: ReturnType<typeof setInterval> | undefined;
let recognitionAbortController: AbortController | undefined;
const recognitionStreamActive = ref(false);
const activeRecognition = computed(
  () =>
    !!recognition.value &&
    !['CANCELLED', 'COMPLETED', 'FAILED'].includes(recognition.value.status),
);
const recognitionProgress = computed(() => {
  const progress = Number(recognition.value?.progress);
  if (!Number.isFinite(progress)) return 0;
  return Math.min(100, Math.max(0, progress));
});
const recognitionEntryText = computed(() => {
  if (!recognition.value) return '智能识别';
  if (activeRecognition.value) return `识别中 ${recognitionProgress.value}%`;
  if (recognition.value.status === 'COMPLETED') return '查看识别结果';
  if (recognition.value.status === 'FAILED') return '识别失败';
  return '识别已停止';
});
const active = ref('basicInfo');
const draft = reactive<any>({ projectName: '', status: 'DRAFT', formData: {} });
const fieldOptions = reactive<
  Record<string, Array<{ disabled?: boolean; label: string; value: string }>>
>({});
const fieldTreeOptions = reactive<Record<string, any[]>>({});
const optionLoading = reactive<Record<string, boolean>>({});
const optionBaseLoaded = reactive<Record<string, boolean>>({});
const visibleSections = fundFormSections.map((section) => ({
  ...section,
  fields: section.fields.filter((field) => !field.hidden),
}));
const booleanOptions = [
  { label: '是', value: true },
  { label: '否', value: false },
];
const materialStatusLabels: Record<
  IndustryFundMaterial['parseStatus'],
  string
> = {
  COMPLETED: '解析完成',
  FAILED: '解析失败',
  PARSING: '正在解析',
  WAITING: '等待解析',
};
const recognitionStageLabels: Record<string, string> = {
  AGENT_EXTRACTION: '模型正在提取字段',
  CANCELLED: '识别已停止',
  COMPLETED: '识别已完成',
  FAILED: '识别失败',
  MATERIAL_PREPARATION: '正在整理材料正文',
  RETRIEVING: '正在检索材料',
  RUNNING: '正在智能识别',
  VALIDATING: '正在校验结果',
  WAITING: '等待开始',
};
const fieldLabels: Record<string, string> = Object.fromEntries(
  fundFormSections.flatMap((section) =>
    section.fields.map((field) => [field.code, field.label]),
  ),
);
const perfectSuggestions = computed(() =>
  suggestions.value.filter(
    (item) =>
      item.confidence >= 1 && !hasFormValue(draft.formData[item.fieldCode]),
  ),
);
const manualSuggestions = computed(() =>
  suggestions.value.filter(
    (item) =>
      item.confidence < 1 && !hasFormValue(draft.formData[item.fieldCode]),
  ),
);
const suggestionRowSelection = computed(() => ({
  getCheckboxProps: (record: IndustryFundFieldSuggestion) => ({
    disabled:
      record.confidence >= 1 || hasFormValue(draft.formData[record.fieldCode]),
  }),
  onChange: (keys: Array<number | string>) => {
    selectedSuggestionIds.value = keys;
  },
  selectedRowKeys: selectedSuggestionIds.value,
}));

function hasFormValue(value: unknown) {
  if (value === undefined || value === null) return false;
  if (typeof value === 'string') return value.trim().length > 0;
  if (Array.isArray(value)) return value.length > 0;
  return true;
}
function formatConfidence(confidence: number) {
  const percent = confidence * 100;
  return Number.isInteger(percent) ? `${percent}%` : `${percent.toFixed(1)}%`;
}
function materialStatusColor(status: IndustryFundMaterial['parseStatus']) {
  if (status === 'COMPLETED') return 'success';
  if (status === 'FAILED') return 'error';
  if (status === 'PARSING') return 'processing';
  return 'default';
}
function materialStatusLabel(status: IndustryFundMaterial['parseStatus']) {
  return materialStatusLabels[status] || status;
}
function recognitionStageLabel(stage?: string) {
  if (!stage) return '准备中';
  return recognitionStageLabels[stage] || stage.replaceAll('_', ' ');
}
function displayFileName(fileName?: string) {
  if (!fileName) return '未命名文件';
  try {
    return decodeURIComponent(fileName);
  } catch {
    return fileName;
  }
}

async function load() {
  if (!validId.value) {
    message.warning('请从智能填单列表选择一条记录查看详情');
    await router.replace('/business/smart-form');
    return;
  }
  const requestedId = id.value;
  loading.value = true;
  try {
    const detail = await draftInfo(requestedId);
    if (id.value !== requestedId) return;
    Object.assign(draft, detail);
    draft.formData ||= {};
    normalizeSelectFieldValues();
    await Promise.all([
      loadSelectedFieldOptions(),
      restoreLatestRecognition(requestedId),
    ]);
  } finally {
    if (id.value === requestedId) loading.value = false;
  }
}
async function restoreLatestRecognition(draftId = id.value) {
  const latest = await recognitionLatest(draftId);
  if (id.value !== draftId) return;
  recognition.value = latest ?? undefined;
  suggestions.value = [];
  selectedSuggestionIds.value = [];
  if (!latest) return;
  if (latest.status === 'COMPLETED') {
    suggestions.value = await recognitionSuggestions(latest.id);
  } else if (!['CANCELLED', 'FAILED'].includes(latest.status)) {
    connectRecognitionEvents(latest.id);
    ensurePollingTimer();
  }
}
async function save() {
  saving.value = true;
  try {
    normalizeSelectFieldValues();
    draft.projectName = draft.formData.projectName || draft.projectName;
    await draftUpdate({
      id: id.value,
      projectName: draft.projectName,
      status: draft.status,
      formData: draft.formData,
      sourceDetails: draft.sourceDetails,
    });
  } finally {
    saving.value = false;
  }
}
async function loadFieldOptions(
  fieldCode: string,
  keyword?: string,
  includeDisabled = false,
) {
  if (!keyword && !includeDisabled && optionBaseLoaded[fieldCode]) return;
  optionLoading[fieldCode] = true;
  try {
    const result = await industryFundOptionQuery(
      fieldCode,
      keyword,
      includeDisabled,
    );
    if (result.stale) message.warning('码值服务暂不可用，当前显示最近成功缓存');
    const loaded = result.items.map((item) => ({
      disabled: item.status !== '0',
      label: item.label,
      value: item.value,
    }));
    const existing = fieldOptions[fieldCode] || [];
    fieldOptions[fieldCode] = [
      ...new Map(
        [...existing, ...loaded].map((item) => [item.value, item]),
      ).values(),
    ];
    if (!keyword && !includeDisabled) optionBaseLoaded[fieldCode] = true;
  } finally {
    optionLoading[fieldCode] = false;
  }
}

async function loadTreeFieldOptions(fieldCode: string) {
  if (optionBaseLoaded[fieldCode]) return;
  optionLoading[fieldCode] = true;
  try {
    const toTreeData = (nodes: any[]): any[] =>
      nodes.map((node) => ({
        disabled: node.status !== '0',
        title: node.label,
        value: node.value,
        children: toTreeData(node.children || []),
      }));
    fieldTreeOptions[fieldCode] = toTreeData(await industryFundOptionTree(fieldCode));
    optionBaseLoaded[fieldCode] = true;
  } finally {
    optionLoading[fieldCode] = false;
  }
}

function normalizeSelectFieldValues() {
  for (const field of fundOptionFields) {
    const selected = draft.formData[field.code];
    if (selected === undefined || selected === null || selected === '') {
      continue;
    }
    if (field.type === 'multi-select') {
      const values = Array.isArray(selected) ? selected : [selected];
      draft.formData[field.code] = values.map(String);
    } else {
      draft.formData[field.code] = String(selected);
    }
  }
}

async function loadSelectedFieldOptions() {
  const requests = fundOptionFields.flatMap((field) => {
    const selected = draft.formData[field.code];
    const values = Array.isArray(selected) ? selected : [selected];
    return values
      .filter((value) => value !== undefined && value !== null && value !== '')
      .map((value) => loadFieldOptions(field.code, String(value), true));
  });
  await Promise.all(requests);
}
async function exportJson() {
  await save();
  const data = await draftExport(id.value);
  const url = URL.createObjectURL(
    new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' }),
  );
  const link = document.createElement('a');
  link.href = url;
  link.download = `${draft.projectName}.json`;
  link.click();
  URL.revokeObjectURL(url);
}
async function refreshMaterials(silent = false) {
  try {
    materials.value = await materialList(id.value);
  } catch (error) {
    if (!silent) throw error;
  }
}
async function recognize() {
  materialVisible.value = true;
  await refreshMaterials();
  ensurePollingTimer();
}
function ensurePollingTimer() {
  if (!materialTimer) {
    materialTimer = setInterval(() => {
      if (
        materialVisible.value &&
        materials.value.some((item) =>
          ['PARSING', 'WAITING'].includes(item.parseStatus),
        )
      ) {
        void refreshMaterials(true);
      }
      if (
        !recognitionStreamActive.value &&
        recognition.value &&
        !['CANCELLED', 'COMPLETED', 'FAILED'].includes(recognition.value.status)
      ) {
        void refreshRecognition();
      }
    }, 3000);
  }
}
async function uploadMaterial(options: any) {
  uploading.value = true;
  try {
    const uploaded = await uploadApi(options.file, {
      onUploadProgress: (event) => {
        options.onProgress?.({
          percent: event.progress ? event.progress * 100 : 0,
        });
      },
    });
    await materialBind(id.value, [uploaded.ossId]);
    options.onSuccess?.(uploaded);
    await refreshMaterials();
    message.success('材料已上传，正在直接解析文件内容');
  } catch (error) {
    options.onError?.(error);
  } finally {
    uploading.value = false;
  }
}
async function reparseMaterial(materialId: number | string) {
  await materialReparse(materialId);
  await refreshMaterials();
}
async function removeMaterial(materialId: number | string) {
  await materialRemove(materialId);
  await refreshMaterials();
}
function releaseMaterialPreview() {
  if (materialPreviewUrl.value) {
    URL.revokeObjectURL(materialPreviewUrl.value);
  }
  materialPreviewUrl.value = '';
  materialPreviewName.value = '';
  materialPreviewMimeType.value = '';
}
function downloadMaterialPreview() {
  if (!materialPreviewUrl.value) return;
  const link = document.createElement('a');
  link.href = materialPreviewUrl.value;
  link.download = materialPreviewName.value || '项目材料';
  link.click();
}
async function previewMaterial(material: IndustryFundMaterial) {
  if (materialPreviewingId.value !== undefined) return;
  materialPreviewingId.value = material.id;
  const closeLoading = message.loading('正在加载文件预览……', 0);
  try {
    const file = await materialPreview(material.id);
    if (!(file instanceof Blob) || file.size === 0) {
      throw new TypeError('服务器未返回有效的文件内容');
    }
    releaseMaterialPreview();
    const previewUrl = URL.createObjectURL(file);
    materialPreviewUrl.value = previewUrl;
    materialPreviewName.value = material.fileName || '项目材料';
    materialPreviewMimeType.value = file.type || '';
    materialPreviewVisible.value = true;
  } catch (error) {
    const detail = error instanceof Error ? error.message : '请稍后重试';
    message.error(`预览加载失败：${detail}`);
  } finally {
    closeLoading();
    materialPreviewingId.value = undefined;
  }
}
async function startAgentRecognition() {
  if (activeRecognition.value) {
    message.warning('当前填单正在识别中，请等待完成或先停止识别');
    return;
  }
  if (materials.value.length === 0) {
    message.warning('请先上传项目材料');
    return;
  }
  if (materials.value.some((item) => item.parseStatus !== 'COMPLETED')) {
    message.warning('请等待所有材料解析完成');
    return;
  }
  recognizing.value = true;
  suggestions.value = [];
  selectedSuggestionIds.value = [];
  try {
    const taskId = await recognitionStart(id.value);
    recognition.value = await recognitionTask(taskId);
    connectRecognitionEvents(taskId);
    message.success('智能识别任务已启动');
  } finally {
    recognizing.value = false;
  }
}
function connectRecognitionEvents(taskId: number | string) {
  recognitionAbortController?.abort();
  recognitionAbortController = new AbortController();
  recognitionStreamActive.value = true;
  void recognitionEvents(
    taskId,
    (task) => void handleRecognitionUpdate(task),
    recognitionAbortController.signal,
  ).catch((error) => {
    if (error?.name !== 'AbortError') {
      recognitionStreamActive.value = false;
      // SSE 不可用时立即同步一次状态，之后由现有 3 秒定时器继续轮询。
      void refreshRecognition();
    }
  });
}
async function handleRecognitionUpdate(task: IndustryFundRecognitionTask) {
  // SSE 消息可能只携带本次变化的字段，保留已有任务数据，避免 progress
  // 等未传字段被覆盖成 undefined。
  recognition.value = recognition.value
    ? { ...recognition.value, ...task }
    : task;
  const currentTask = recognition.value;
  if (currentTask.status === 'COMPLETED') {
    recognitionStreamActive.value = false;
    suggestions.value = await recognitionSuggestions(currentTask.id);
    await autoApplyPerfectSuggestions();
  } else if (['CANCELLED', 'FAILED'].includes(currentTask.status)) {
    recognitionStreamActive.value = false;
  }
}
async function refreshRecognition() {
  if (!recognition.value) return;
  recognition.value = await recognitionTask(recognition.value.id);
  if (recognition.value.status === 'COMPLETED') {
    suggestions.value = await recognitionSuggestions(recognition.value.id);
    await autoApplyPerfectSuggestions();
  }
}
async function autoApplyPerfectSuggestions() {
  if (!recognition.value) return;
  const taskId = recognition.value.id;
  if (appliedRecognitionTaskIds.has(taskId)) return;
  appliedRecognitionTaskIds.add(taskId);
  const items = perfectSuggestions.value;
  if (items.length === 0) {
    message.info('识别已完成，没有可自动回填的空白字段');
    return;
  }
  applying.value = true;
  try {
    await recognitionApply(
      taskId,
      items.map((item) => item.id),
    );
    autoFilledFields.value = new Set(items.map((item) => item.fieldCode));
    hasAppliedSuggestions.value = true;
    await load();
    message.success(
      `已自动回填 ${items.length} 个置信度 100% 的空白字段，原有内容均已保留`,
    );
  } catch (error) {
    appliedRecognitionTaskIds.delete(taskId);
    throw error;
  } finally {
    applying.value = false;
  }
}
async function applySelectedSuggestions() {
  if (!recognition.value || selectedSuggestionIds.value.length === 0) {
    message.warning('请选择需要手动回填的非 100% 识别结果');
    return;
  }
  const items = suggestions.value.filter((item) =>
    selectedSuggestionIds.value.includes(item.id),
  );
  applying.value = true;
  try {
    await recognitionApply(
      recognition.value.id,
      items.map((item) => item.id),
    );
    manuallyFilledFields.value = new Set([
      ...items.map((item) => item.fieldCode),
      ...manuallyFilledFields.value,
    ]);
    hasAppliedSuggestions.value = true;
    selectedSuggestionIds.value = [];
    await load();
    message.success(`已手动回填 ${items.length} 个识别字段，原有内容均已保留`);
  } finally {
    applying.value = false;
  }
}
function suggestionStatus(record: IndustryFundFieldSuggestion) {
  if (autoFilledFields.value.has(record.fieldCode)) return '已自动回填';
  if (manuallyFilledFields.value.has(record.fieldCode)) return '已手动回填';
  if (hasFormValue(draft.formData[record.fieldCode])) return '已有内容';
  return record.confidence >= 1 ? '等待自动回填' : '可手动选择';
}
function suggestionStatusColor(record: IndustryFundFieldSuggestion) {
  if (autoFilledFields.value.has(record.fieldCode)) return 'success';
  if (manuallyFilledFields.value.has(record.fieldCode)) return 'processing';
  return hasFormValue(draft.formData[record.fieldCode]) ? 'default' : 'warning';
}
async function previewExperience(material: IndustryFundMaterial) {
  Object.assign(
    experience,
    await formatExperiencePreview(id.value, material.id),
  );
  experienceVisible.value = true;
}
async function publishExperience() {
  experiencePublishing.value = true;
  try {
    await formatExperiencePublish(id.value, experience);
    experienceVisible.value = false;
    message.success('脱敏格式经验已发布，同租户所有填单可共用');
  } finally {
    experiencePublishing.value = false;
  }
}
async function changeExperienceStatus(record: Record<string, any>) {
  await formatExperienceStatus(
    record.id,
    record.status === 'PUBLISHED' ? 'DISABLED' : 'PUBLISHED',
  );
  experiences.value = await formatExperienceList();
}
async function removeExperience(experienceId: number | string) {
  await formatExperienceRemove(experienceId);
  experiences.value = await formatExperienceList();
}
async function cancelRecognition() {
  if (!recognition.value) return;
  await recognitionCancel(recognition.value.id);
  await refreshRecognition();
  message.success('识别任务已停止，可以重新识别');
}
function goBack() {
  void router.replace('/business/smart-form');
}

function resetPageState() {
  recognitionAbortController?.abort();
  recognitionAbortController = undefined;
  recognitionStreamActive.value = false;
  recognition.value = undefined;
  suggestions.value = [];
  selectedSuggestionIds.value = [];
  materials.value = [];
  materialVisible.value = false;
  materialPreviewVisible.value = false;
  releaseMaterialPreview();
  hasAppliedSuggestions.value = false;
  autoFilledFields.value.clear();
  manuallyFilledFields.value.clear();
  draft.projectName = '';
  draft.status = 'DRAFT';
  draft.formData = {};
  draft.sourceDetails = undefined;
}

onMounted(() => {
  void load();
});
watch(id, (currentId, previousId) => {
  if (currentId === previousId) return;
  resetPageState();
  void load();
});
onBeforeUnmount(() => {
  if (materialTimer) clearInterval(materialTimer);
  recognitionAbortController?.abort();
  releaseMaterialPreview();
});
</script>

<template>
  <Page>
    <Spin :spinning="loading">
      <Card>
        <template #title>
          <Space>
            <Button type="text" @click="goBack">← 返回</Button>
            <span>{{ draft.projectName || '产业基金填单' }}</span>
            <Tag>{{ draft.formVersion }}</Tag>
          </Space>
        </template>
        <template #extra>
          <Space>
            <Button
              :type="activeRecognition ? 'primary' : 'default'"
              @click="recognize"
            >
              {{ recognitionEntryText }}
            </Button>
            <Button @click="exportJson">导出 JSON</Button>
            <Button type="primary" :loading="saving" @click="save">
              保存草稿
            </Button>
          </Space>
        </template>
        <Tabs v-model:active-key="active" type="card">
          <Tabs.TabPane
            v-for="section in visibleSections"
            :key="section.key"
            :tab="section.title"
          >
            <Form layout="vertical">
              <Row :gutter="20">
                <Col
                  v-for="field in section.fields"
                  :key="field.code"
                  :xs="24"
                  :md="field.type === 'textarea' ? 24 : 12"
                  :xl="field.type === 'textarea' ? 24 : 8"
                >
                  <Form.Item
                    :label="field.label"
                    :required="field.required"
                    :class="{
                      'ai-auto-filled-field': autoFilledFields.has(field.code),
                      'ai-manual-filled-field': manuallyFilledFields.has(
                        field.code,
                      ),
                    }"
                  >
                    <template v-if="autoFilledFields.has(field.code)" #extra>
                      <span class="text-green-600">
                        {{ 'AI 100% 识别，已自动回填' }}
                      </span>
                    </template>
                    <template
                      v-else-if="manuallyFilledFields.has(field.code)"
                      #extra
                    >
                      <span class="text-blue-600">
                        {{ 'AI 识别，已手动确认回填' }}
                      </span>
                    </template>
                    <Input
                      v-if="field.type === 'text'"
                      v-model:value="draft.formData[field.code]"
                      :disabled="field.readonly"
                    />
                    <Input.TextArea
                      v-else-if="field.type === 'textarea'"
                      v-model:value="draft.formData[field.code]"
                      :rows="3"
                    />
                    <InputNumber
                      v-else-if="['amount', 'number'].includes(field.type)"
                      v-model:value="draft.formData[field.code]"
                      class="w-full"
                      :addon-after="field.unit"
                    />
                    <DatePicker
                      v-else-if="field.type === 'date'"
                      v-model:value="draft.formData[field.code]"
                      value-format="YYYY-MM-DD"
                      class="w-full"
                    />
                    <DatePicker
                      v-else-if="field.type === 'datetime'"
                      v-model:value="draft.formData[field.code]"
                      show-time
                      value-format="YYYY-MM-DD HH:mm:ss"
                      class="w-full"
                      disabled
                    />
                    <Radio.Group
                      v-else-if="field.type === 'boolean'"
                      v-model:value="draft.formData[field.code]"
                      :options="booleanOptions"
                      option-type="button"
                    />
                    <TreeSelect
                      v-else-if="field.type === 'tree-select'"
                      v-model:value="draft.formData[field.code]"
                      :tree-data="fieldTreeOptions[field.code]"
                      :loading="optionLoading[field.code]"
                      show-search
                      tree-default-expand-all
                      allow-clear
                      placeholder="请选择"
                      @focus="loadTreeFieldOptions(field.code)"
                    />
                    <Select
                      v-else
                      v-model:value="draft.formData[field.code]"
                      :options="fieldOptions[field.code]"
                      :loading="optionLoading[field.code]"
                      :mode="
                        field.type === 'multi-select' ? 'multiple' : undefined
                      "
                      show-search
                      allow-clear
                      :filter-option="false"
                      placeholder="请选择"
                      @focus="loadFieldOptions(field.code)"
                      @search="
                        (keyword) => loadFieldOptions(field.code, keyword)
                      "
                    />
                  </Form.Item>
                </Col>
              </Row>
            </Form>
          </Tabs.TabPane>
        </Tabs>
      </Card>
      <Drawer
        v-model:open="materialVisible"
        title="项目材料智能识别"
        width="760"
      >
        <Space class="mb-4" wrap>
          <Upload
            :show-upload-list="false"
            :custom-request="uploadMaterial"
            accept=".pdf,.doc,.docx,.txt,.md,.xls,.xlsx,.ppt,.pptx,.png,.jpg,.jpeg,.webp"
          >
            <Button type="primary" :loading="uploading">上传材料</Button>
          </Upload>
          <Button @click="refreshMaterials()">刷新状态</Button>
        </Space>
        <Table
          :data-source="materials"
          :pagination="false"
          row-key="id"
          size="middle"
        >
          <Table.Column title="文件名称">
            <template #default="{ record }">
              {{ displayFileName(record.fileName) }}
            </template>
          </Table.Column>
          <Table.Column title="文件类型" width="90">
            <template #default="{ record }">
              {{ String(record.fileType || '未知').toUpperCase() }}
            </template>
          </Table.Column>
          <Table.Column title="解析状态" width="180">
            <template #default="{ record }">
              <Tag
                :color="materialStatusColor(record.parseStatus)"
                class="mb-1"
              >
                {{ materialStatusLabel(record.parseStatus) }}
              </Tag>
              <Progress
                :percent="record.parseProgress"
                :status="
                  record.parseStatus === 'FAILED' ? 'exception' : undefined
                "
                size="small"
              />
              <div v-if="record.parseError" class="text-xs text-red-500">
                {{ record.parseError }}
              </div>
            </template>
          </Table.Column>
          <Table.Column title="操作" width="260">
            <template #default="{ record }">
              <Space>
                <Button
                  type="link"
                  size="small"
                  :loading="materialPreviewingId === record.id"
                  :disabled="
                    materialPreviewingId !== undefined &&
                    materialPreviewingId !== record.id
                  "
                  @click="previewMaterial(record)"
                >
                  预览
                </Button>
                <Button
                  v-if="
                    record.parseStatus === 'COMPLETED' && hasAppliedSuggestions
                  "
                  type="link"
                  size="small"
                  @click="previewExperience(record)"
                >
                  沉淀版式
                </Button>
                <Button
                  v-if="['FAILED', 'WAITING'].includes(record.parseStatus)"
                  type="link"
                  size="small"
                  @click="reparseMaterial(record.id)"
                >
                  {{ record.parseStatus === 'FAILED' ? '重试' : '立即解析' }}
                </Button>
                <Popconfirm
                  title="确认删除该材料？"
                  @confirm="removeMaterial(record.id)"
                >
                  <Button type="link" danger size="small">删除</Button>
                </Popconfirm>
              </Space>
            </template>
          </Table.Column>
        </Table>
        <div v-if="recognition" class="mt-5 border-t pt-4">
          <div class="mb-2 flex items-center justify-between">
            <strong>智能识别进度</strong>
            <Space>
              <Popconfirm
                v-if="
                  !['COMPLETED', 'FAILED', 'CANCELLED'].includes(
                    recognition.status,
                  )
                "
                title="确认停止当前识别任务？"
                ok-text="停止识别"
                cancel-text="继续等待"
                @confirm="cancelRecognition"
              >
                <Button danger size="small">停止识别</Button>
              </Popconfirm>
              <Tag
                :color="
                  recognition.status === 'FAILED' ? 'error' : 'processing'
                "
              >
                {{ recognitionStageLabel(recognition.currentStage) }}
              </Tag>
            </Space>
          </div>
          <Progress
            :percent="recognitionProgress"
            :status="recognition.status === 'FAILED' ? 'exception' : undefined"
          />
          <div v-if="recognition.errorMessage" class="mb-3 text-red-500">
            {{ recognition.errorMessage }}
          </div>
          <Table
            v-if="suggestions.length > 0"
            :data-source="suggestions"
            :pagination="{ pageSize: 8 }"
            :row-selection="suggestionRowSelection"
            row-key="id"
            size="small"
          >
            <Table.Column title="字段" width="130">
              <template #default="{ record }">
                {{ fieldLabels[record.fieldCode] || record.fieldCode }}
              </template>
            </Table.Column>
            <Table.Column title="识别值" width="160">
              <template #default="{ record }">
                {{ record.displayValue || record.suggestedValue }}
              </template>
            </Table.Column>
            <Table.Column title="原文命名" width="140">
              <template #default="{ record }">
                {{ record.sourceExpression || '未提取' }}
              </template>
            </Table.Column>
            <Table.Column title="置信度" width="100">
              <template #default="{ record }">
                <Tag
                  :color="
                    record.confidenceLevel === 'HIGH'
                      ? 'success'
                      : record.confidenceLevel === 'LOW'
                        ? 'warning'
                        : 'processing'
                  "
                >
                  {{ formatConfidence(record.confidence) }}
                </Tag>
              </template>
            </Table.Column>
            <Table.Column title="回填状态" width="110">
              <template #default="{ record }">
                <Tag :color="suggestionStatusColor(record)">
                  {{ suggestionStatus(record) }}
                </Tag>
              </template>
            </Table.Column>
            <Table.Column title="证据与说明">
              <template #default="{ record }">
                <div>{{ record.reasoningSummary }}</div>
                <div
                  v-for="(evidence, index) in record.evidence || []"
                  :key="index"
                  class="mt-1 text-xs text-gray-500"
                >
                  {{ evidence.sourceName }}：{{ evidence.quote }}
                </div>
                <div
                  v-if="record.validationMessage"
                  class="text-xs text-orange-500"
                >
                  {{ record.validationMessage }}
                </div>
              </template>
            </Table.Column>
          </Table>
        </div>
        <template #footer>
          <div class="flex justify-end gap-2">
            <div
              v-if="suggestions.length > 0"
              class="mr-auto text-sm text-gray-500"
            >
              <Spin v-if="applying" size="small" />
              100% 自动回填；非 100% 可手动选择（当前
              {{ manualSuggestions.length }} 项）；已有内容不会被覆盖
            </div>
            <Button
              v-if="suggestions.length > 0"
              type="primary"
              :loading="applying"
              :disabled="selectedSuggestionIds.length === 0"
              @click="applySelectedSuggestions"
            >
              确认回填（{{ selectedSuggestionIds.length }}）
            </Button>
            <Button
              v-if="
                recognition &&
                ['COMPLETED', 'FAILED', 'CANCELLED'].includes(
                  recognition.status,
                )
              "
              :loading="recognizing"
              :disabled="
                materials.length === 0 ||
                materials.some((item) => item.parseStatus !== 'COMPLETED')
              "
              @click="startAgentRecognition"
            >
              重新识别
            </Button>
            <Button
              v-else-if="!activeRecognition"
              type="primary"
              :loading="recognizing"
              :disabled="
                materials.length === 0 ||
                materials.some((item) => item.parseStatus !== 'COMPLETED')
              "
              @click="startAgentRecognition"
            >
              开始智能识别
            </Button>
          </div>
        </template>
      </Drawer>
      <Modal
        v-model:open="materialPreviewVisible"
        :title="`文件预览：${materialPreviewName}`"
        width="min(1200px, 94vw)"
        :footer="null"
        :destroy-on-close="true"
        @after-close="releaseMaterialPreview"
      >
        <div class="mb-3 flex items-center justify-between gap-3">
          <span class="truncate text-gray-500">{{ materialPreviewName }}</span>
          <Button size="small" @click="downloadMaterialPreview">
            下载原文件
          </Button>
        </div>
        <iframe
          v-if="materialPreviewIsPdf && materialPreviewUrl"
          :src="materialPreviewUrl"
          :title="materialPreviewName"
          class="material-preview-frame"
        ></iframe>
        <div
          v-else-if="materialPreviewIsImage && materialPreviewUrl"
          class="material-preview-image-wrap"
        >
          <img
            :src="materialPreviewUrl"
            :alt="materialPreviewName"
            class="material-preview-image"
          />
        </div>
        <div v-else class="rounded-md bg-blue-50 p-6 text-center text-blue-700">
          当前文件类型无法在浏览器内直接预览，请点击“下载原文件”查看。
        </div>
      </Modal>
      <Modal
        v-model:open="experienceVisible"
        title="确认文档版式经验"
        width="760px"
        :confirm-loading="experiencePublishing"
        ok-text="确认发布"
        @ok="publishExperience"
      >
        <div class="mb-3 rounded-md bg-orange-50 p-3 text-orange-700">
          此内容只用于描述版式和字段映射，请勿填入企业名称、金额、信用代码或联系方式。
        </div>
        <Form layout="vertical">
          <Form.Item label="经验名称">
            <Input v-model:value="experience.name" />
          </Form.Item>
          <Form.Item label="脱敏内容">
            <Input.TextArea v-model:value="experience.content" :rows="14" />
          </Form.Item>
        </Form>
      </Modal>
      <Modal
        v-model:open="experienceManageVisible"
        title="产业基金共享版式经验"
        width="900px"
        :footer="null"
      >
        <Table
          :data-source="experiences"
          row-key="id"
          :pagination="{ pageSize: 8 }"
        >
          <Table.Column title="名称" data-index="name" />
          <Table.Column title="解析格式" data-index="fileType" width="100" />
          <Table.Column title="状态" width="110">
            <template #default="{ record }">
              <Tag
                :color="record.status === 'PUBLISHED' ? 'success' : 'default'"
              >
                {{ record.status }}
              </Tag>
            </template>
          </Table.Column>
          <Table.Column title="操作" width="180">
            <template #default="{ record }">
              <Space>
                <Button
                  type="link"
                  size="small"
                  @click="changeExperienceStatus(record)"
                >
                  {{ record.status === 'PUBLISHED' ? '停用' : '发布' }}
                </Button>
                <Popconfirm
                  title="确认删除该格式经验？"
                  @confirm="removeExperience(record.id)"
                >
                  <Button type="link" danger size="small">删除</Button>
                </Popconfirm>
              </Space>
            </template>
          </Table.Column>
        </Table>
      </Modal>
    </Spin>
  </Page>
</template>

<style scoped>
:deep(.ai-auto-filled-field .ant-input),
:deep(.ai-auto-filled-field .ant-input-number),
:deep(.ai-auto-filled-field .ant-picker),
:deep(.ai-auto-filled-field .ant-select-selector),
:deep(.ai-auto-filled-field .ant-radio-button-wrapper) {
  border-color: #52c41a !important;
  background-color: #f6ffed !important;
}

:deep(.ai-auto-filled-field .ant-form-item-label > label) {
  color: #389e0d;
}

:deep(.ai-manual-filled-field .ant-input),
:deep(.ai-manual-filled-field .ant-input-number),
:deep(.ai-manual-filled-field .ant-picker),
:deep(.ai-manual-filled-field .ant-select-selector),
:deep(.ai-manual-filled-field .ant-radio-button-wrapper) {
  border-color: #1677ff !important;
  background-color: #e6f4ff !important;
}

:deep(.ai-manual-filled-field .ant-form-item-label > label) {
  color: #1677ff;
}

.material-preview-frame {
  width: 100%;
  height: min(76vh, 900px);
  border: 1px solid #e5e7eb;
  border-radius: 6px;
}

.material-preview-image-wrap {
  display: flex;
  max-height: 76vh;
  justify-content: center;
  overflow: auto;
  border: 1px solid #e5e7eb;
  border-radius: 6px;
  background: #f9fafb;
}

.material-preview-image {
  max-width: 100%;
  object-fit: contain;
}
</style>
