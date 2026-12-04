<script setup lang="ts">
import type { IndustryFundPrompt } from '#/api/prompt/industry-fund';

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
  Space,
  Table,
  Tag,
  Tooltip,
} from 'ant-design-vue';

import {
  industryFundPromptDetail,
  industryFundPromptPublish,
  industryFundPromptSaveDraft,
} from '#/api/prompt/industry-fund';

const loading = ref(false);
const saving = ref(false);
const prompt = ref<IndustryFundPrompt>();
const editorVisible = ref(false);
const fileInputRef = ref<HTMLInputElement>();
const formState = reactive({ changeLog: '', content: '' });
const defaultRequiredVariables: string[] = [];
const variableSectionNames: Record<string, string> = {
  documentEvidence: 'CURRENT_DOCUMENT_EVIDENCE',
  fieldDefinitions: 'FORM_FIELDS',
  formatGuidance: 'FORMAT_GUIDANCE',
  currentDraft: 'CURRENT_DRAFT',
  skillPrompt: 'ENABLED_SKILLS',
};

const rows = computed(() => (prompt.value ? [prompt.value] : []));
const requiredVariableNames = computed(() => {
  const names = prompt.value?.requiredVariables;
  return names?.length ? names : defaultRequiredVariables;
});
const missingRequiredVariables = computed(() =>
  requiredVariableNames.value.filter(
    (name) => !hasVariable(formState.content, name),
  ),
);

async function load() {
  loading.value = true;
  try {
    prompt.value = await industryFundPromptDetail();
  } finally {
    loading.value = false;
  }
}

function openEdit() {
  formState.content = prompt.value?.content || '';
  formState.changeLog = '';
  editorVisible.value = true;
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
  message.success(`已导入 ${file.name}，保存并启用后生效`);
}

async function save() {
  if (!formState.content.trim()) {
    message.warning('请输入 Prompt 内容');
    return;
  }
  if (missingRequiredVariables.value.length > 0) {
    message.warning(
      `请先补齐运行变量：${missingRequiredVariables.value.join('、')}`,
    );
    return;
  }
  saving.value = true;
  try {
    const draft = await industryFundPromptSaveDraft({
      changeLog: formState.changeLog,
      content: formState.content,
    });
    const updated = await industryFundPromptPublish(draft.latestVersion);
    message.success(`Prompt v${updated.activeVersion} 已保存并启用`);
    editorVisible.value = false;
    await load();
  } catch (error: any) {
    if (!error?.errorFields) message.error(error?.message || '保存失败');
  } finally {
    saving.value = false;
  }
}

function variableToken(name: string) {
  return `{{${name}}}`;
}

function isRequiredVariable(name: string) {
  return requiredVariableNames.value.includes(name);
}

function hasVariable(content: string, name: string) {
  return new RegExp(`\\{\\{\\s*${name}\\s*\\}\\}`).test(content);
}

function variableHelp(name: string) {
  return isRequiredVariable(name)
    ? '必填占位符，运行时由后端注入'
    : '可选占位符；保留时由后端注入，没有值时使用空文本';
}

function appendMissingVariables() {
  const missing = [...missingRequiredVariables.value];
  if (missing.length === 0) return;

  let content = formState.content.trim();
  if (missing.includes('agentSystemPrompt')) {
    content = `${variableToken('agentSystemPrompt')}\n\n${content}`.trim();
  }
  const sections = missing
    .filter((name) => name !== 'agentSystemPrompt')
    .map(
      (name) =>
        `${variableSectionNames[name] || name.toUpperCase()}:\n${variableToken(name)}`,
    );
  if (sections.length > 0) {
    content = `${content}\n\n${sections.join('\n\n')}`.trim();
  }
  formState.content = content;
  message.success('已补齐缺失的运行变量，请检查内容后保存');
}

onMounted(load);
</script>

<template>
  <Page auto-content-height>
    <Card title="智能填单 Prompt 管理">
      <Alert
        class="mb-4"
        type="info"
        show-icon
        message="这里维护智能填单当前生效的 Prompt。修改后点击保存并启用，新智能识别任务立即使用。"
      />

      <div class="mb-4 flex justify-between">
        <div class="text-gray-500">当前仅启用一条智能填单 Prompt</div>
        <Button @click="load">刷新</Button>
      </div>

      <Table
        :data-source="rows"
        :loading="loading"
        :pagination="false"
        row-key="promptKey"
        :scroll="{ x: 1100 }"
      >
        <Table.Column title="状态" data-index="status" width="100">
          <template #default="{ text }">
            <Tag :color="text === 'PUBLISHED' ? 'success' : 'default'">
              {{ text === 'PUBLISHED' ? '已启用' : '未启用' }}
            </Tag>
          </template>
        </Table.Column>
        <Table.Column
          title="Prompt 名称"
          data-index="displayName"
          width="220"
        />
        <Table.Column title="Prompt 编码" data-index="promptKey" width="260">
          <template #default="{ text }">
            <span class="font-mono text-xs">{{ text }}</span>
          </template>
        </Table.Column>
        <Table.Column title="当前版本" data-index="activeVersion" width="110">
          <template #default="{ text }">{{ text ? `v${text}` : '-' }}</template>
        </Table.Column>
        <Table.Column title="描述" data-index="description" width="400">
          <template #default="{ text }">
            <Tooltip :title="text">
              <span class="line-clamp-2">{{ text || '-' }}</span>
            </Tooltip>
          </template>
        </Table.Column>
        <Table.Column title="操作" fixed="right" width="100">
          <template #default>
            <Button
              v-access:code="['prompt:industry-fund:edit']"
              type="link"
              @click="openEdit"
            >
              修改
            </Button>
          </template>
        </Table.Column>
      </Table>
    </Card>

    <Modal
      v-model:open="editorVisible"
      title="修改智能填单 Prompt"
      :width="1050"
      :confirm-loading="saving"
      :ok-button-props="{ disabled: missingRequiredVariables.length > 0 }"
      ok-text="保存并启用"
      cancel-text="取消"
      :destroy-on-close="true"
      @ok="save"
    >
      <Form :model="formState" layout="vertical">
        <div class="grid grid-cols-1 gap-x-4 md:grid-cols-2">
          <Form.Item label="Prompt 名称">
            <Input :value="prompt?.displayName" disabled />
          </Form.Item>
          <Form.Item label="Prompt 编码">
            <Input :value="prompt?.promptKey" disabled />
          </Form.Item>
        </div>

        <Form.Item label="可用运行变量">
          <Space wrap>
            <Tooltip
              v-for="name in prompt?.availableVariables || []"
              :key="name"
              :title="variableHelp(name)"
            >
              <Tag :color="isRequiredVariable(name) ? 'purple' : 'default'">
                {{ variableToken(name) }}
                {{ isRequiredVariable(name) ? '（必须保留）' : '（可选）' }}
              </Tag>
            </Tooltip>
          </Space>
        </Form.Item>

        <Form.Item label="变更说明">
          <Input
            v-model:value="formState.changeLog"
            :maxlength="500"
            placeholder="说明本次 Prompt 调整目的"
          />
        </Form.Item>

        <Form.Item label="Prompt 内容" required>
          <Alert
            v-if="missingRequiredVariables.length > 0"
            class="mb-3"
            type="error"
            show-icon
            :message="`Prompt 内容缺少 ${missingRequiredVariables.length} 个运行变量`"
          >
            <template #description>
              <div class="mb-2">
                {{ missingRequiredVariables.map(variableToken).join('、') }}
              </div>
              <Button size="small" @click="appendMissingVariables">
                一键补齐缺失变量
              </Button>
            </template>
          </Alert>
          <div class="mb-2">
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
            class="prompt-editor"
            placeholder="请输入或导入系统提示词，并保留上方列出的运行变量"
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
