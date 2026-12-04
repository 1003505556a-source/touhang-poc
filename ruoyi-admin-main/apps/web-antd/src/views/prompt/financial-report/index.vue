<script setup lang="ts">
import type {
  FinancialReportPrompt,
  FinancialReportPromptPayload,
} from '#/api/prompt/financial-report';

import { computed, onMounted, reactive, ref } from 'vue';

import { Page } from '@vben/common-ui';

import {
  Alert,
  Button,
  Card,
  Form,
  Input,
  message,
  Modal,
  Select,
  Space,
  Switch,
  Table,
  Tag,
  Tooltip,
} from 'ant-design-vue';

import {
  financialReportPromptDetail,
  financialReportPromptList,
  financialReportPromptUpdate,
} from '#/api/prompt/financial-report';

type EditorMode = 'edit' | 'view';

interface PromptFormState {
  content: string;
  description: string;
  enabled: boolean;
  name: string;
  promptId: string;
  promptType: 'ANALYSIS' | 'INTENT_ROUTER';
}

const loading = ref(false);
const saving = ref(false);
const rows = ref<FinancialReportPrompt[]>([]);
const editorVisible = ref(false);
const editorMode = ref<EditorMode>('edit');
const formRef = ref();
const fileInputRef = ref<HTMLInputElement>();
const formState = reactive<PromptFormState>(emptyForm());

const editorTitle = computed(() => {
  if (editorMode.value === 'view') return '查看财报分析 Prompt';
  return '修改财报分析 Prompt';
});

const rules = {
  content: [{ required: true, message: '请输入 Prompt 内容' }],
  name: [{ required: true, message: '请输入 Prompt 名称' }],
  promptType: [{ required: true, message: '请选择 Prompt 类型' }],
  promptId: [
    { required: true, message: '请输入 Prompt 编码' },
    {
      pattern: /^[a-z0-9]+(?:-[a-z0-9]+)*$/,
      message: '只能使用小写字母、数字和连字符',
    },
  ],
};

function emptyForm(): PromptFormState {
  return {
    content: '',
    description: '',
    enabled: rows.value.length === 0,
    name: '',
    promptId: '',
    promptType: 'ANALYSIS',
  };
}

async function load() {
  loading.value = true;
  try {
    rows.value = await financialReportPromptList();
  } finally {
    loading.value = false;
  }
}

async function openDetail(
  record: FinancialReportPrompt,
  mode: 'edit' | 'view',
) {
  editorMode.value = mode;
  editorVisible.value = true;
  const detail = await financialReportPromptDetail(record.promptId);
  Object.assign(formState, {
    content: detail.content,
    description: detail.description,
    enabled: detail.enabled,
    name: detail.name,
    promptId: detail.promptId,
    promptType: detail.promptType || 'ANALYSIS',
  });
}

function openEdit(record: FinancialReportPrompt) {
  return openDetail(record, 'edit');
}

function openView(record: FinancialReportPrompt) {
  return openDetail(record, 'view');
}

function choosePromptFile() {
  fileInputRef.value?.click();
}

async function importPromptFile(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = '';
  if (!file) return;
  if (file.size > 1024 * 1024) {
    message.error('提示词文件不能超过 1MB');
    return;
  }
  formState.content = await file.text();
  if (!formState.name) formState.name = file.name.replace(/\.(md|txt)$/i, '');
  message.success(`已导入 ${file.name}，保存后生效`);
}

async function save() {
  if (editorMode.value === 'view') return;
  try {
    await formRef.value?.validate();
    const payload: FinancialReportPromptPayload = {
      content: formState.content,
      description: formState.description,
      enabled: formState.enabled,
      name: formState.name,
      promptId: formState.promptId,
      promptType: formState.promptType,
    };
    saving.value = true;
    await financialReportPromptUpdate(formState.promptId, payload);
    message.success('Prompt 修改成功');
    editorVisible.value = false;
    await load();
  } catch (error: any) {
    if (!error?.errorFields) message.error(error?.message || '保存失败');
  } finally {
    saving.value = false;
  }
}

async function enablePrompt(record: FinancialReportPrompt) {
  const detail = await financialReportPromptDetail(record.promptId);
  await financialReportPromptUpdate(record.promptId, {
    content: detail.content,
    description: detail.description,
    enabled: true,
    name: detail.name,
    promptId: detail.promptId,
    promptType: detail.promptType || 'ANALYSIS',
  });
  message.success(`已启用 Prompt：${record.name}`);
  await load();
}

onMounted(load);
</script>

<template>
  <Page auto-content-height>
    <Card title="财报分析 Prompt 管理">
      <Alert
        class="mb-4"
        type="info"
        show-icon
        message="财报分析 Prompt 控制报告生成规则；意图路由 Prompt 判断用户要做财报分析、普通文档问答还是一般对话。两类 Prompt 分别启用、互不覆盖。"
      />
      <div class="mb-4 flex justify-between">
        <div class="text-gray-500">
          每种 Prompt 类型最多启用一条，也可以停用
        </div>
        <Space>
          <Button @click="load">刷新</Button>
        </Space>
      </div>

      <Table
        :data-source="rows"
        :loading="loading"
        :pagination="false"
        row-key="promptId"
        :scroll="{ x: 1300 }"
      >
        <Table.Column title="状态" data-index="enabled" width="90">
          <template #default="{ text }">
            <Tag :color="text ? 'success' : 'default'">
              {{ text ? '已启用' : '未启用' }}
            </Tag>
          </template>
        </Table.Column>
        <Table.Column title="Prompt 名称" data-index="name" width="340" />
        <Table.Column title="类型" data-index="promptType" width="140">
          <template #default="{ text }">
            <Tag :color="text === 'INTENT_ROUTER' ? 'blue' : 'purple'">
              {{ text === 'INTENT_ROUTER' ? '意图路由' : '财报分析' }}
            </Tag>
          </template>
        </Table.Column>
        <Table.Column title="Prompt 编码" data-index="promptId" width="240">
          <template #default="{ text }">
            <span class="font-mono text-xs">{{ text }}</span>
          </template>
        </Table.Column>
        <Table.Column title="描述" data-index="description" width="400">
          <template #default="{ text }">
            <Tooltip :title="text">
              <span class="line-clamp-2">{{ text || '-' }}</span>
            </Tooltip>
          </template>
        </Table.Column>
        <Table.Column title="更新时间" data-index="updatedAt" width="180" />
        <Table.Column title="操作" fixed="right" width="180">
          <template #default="{ record }">
            <Space>
              <Button
                v-access:code="['prompt:financial-report:query']"
                type="link"
                @click="openView(record)"
              >
                查看
              </Button>
              <Button
                v-access:code="['prompt:financial-report:edit']"
                type="link"
                @click="openEdit(record)"
              >
                修改
              </Button>
              <Button
                v-if="!record.enabled"
                v-access:code="['prompt:financial-report:edit']"
                type="link"
                @click="enablePrompt(record)"
              >
                启用
              </Button>
            </Space>
          </template>
        </Table.Column>
      </Table>
    </Card>

    <Modal
      v-model:open="editorVisible"
      :title="editorTitle"
      :width="1050"
      :confirm-loading="saving"
      :footer="editorMode === 'view' ? null : undefined"
      ok-text="保存"
      cancel-text="取消"
      :destroy-on-close="true"
      @ok="save"
    >
      <Form ref="formRef" :model="formState" :rules="rules" layout="vertical">
        <div class="grid grid-cols-1 gap-x-4 md:grid-cols-2">
          <Form.Item label="Prompt 类型" name="promptType">
            <Select
              v-model:value="formState.promptType"
              disabled
              :options="[
                { label: '财报分析', value: 'ANALYSIS' },
                { label: '意图路由', value: 'INTENT_ROUTER' },
              ]"
            />
          </Form.Item>
          <Form.Item label="Prompt 编码" name="promptId">
            <Input
              v-model:value="formState.promptId"
              disabled
              placeholder="gp-financial-standard"
            />
          </Form.Item>
          <Form.Item label="Prompt 名称" name="name">
            <Input
              v-model:value="formState.name"
              :disabled="editorMode === 'view'"
              placeholder="请输入提示词名称"
            />
          </Form.Item>
        </div>
        <Form.Item label="描述">
          <Input.TextArea
            v-model:value="formState.description"
            :rows="2"
            :disabled="editorMode === 'view'"
          />
        </Form.Item>
        <Form.Item label="启用状态">
          <Switch
            v-model:checked="formState.enabled"
            :disabled="editorMode === 'view'"
            checked-children="启用"
            un-checked-children="停用"
          />
          <span class="ml-3 text-gray-500">
            启用后只替换相同类型的当前 Prompt；停用后使用内置基础规则
          </span>
        </Form.Item>
        <Form.Item label="Prompt 内容" name="content">
          <div v-if="editorMode !== 'view'" class="mb-2">
            <Button @click="choosePromptFile">导入 Markdown/TXT 文件</Button>
            <input
              ref="fileInputRef"
              class="hidden"
              type="file"
              accept=".md,.txt,text/markdown,text/plain"
              @change="importPromptFile"
            />
          </div>
          <Input.TextArea
            v-model:value="formState.content"
            :rows="25"
            :disabled="editorMode === 'view'"
            class="prompt-editor"
            placeholder="请输入或导入系统提示词"
          />
        </Form.Item>
      </Form>
    </Modal>
  </Page>
</template>

<style scoped>
.prompt-editor {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
  line-height: 1.6;
}
</style>
