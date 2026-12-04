<script setup lang="ts">
import type {
  FinancialReportSkill,
  FinancialReportSkillPayload,
} from '#/api/skill/financial-report';

import { computed, reactive, ref } from 'vue';

import { Page } from '@vben/common-ui';

import {
  Alert,
  Button,
  Form,
  Input,
  InputNumber,
  message,
  Modal,
  Popconfirm,
  Space,
  Tag,
  Tooltip,
} from 'ant-design-vue';

import { useVbenVxeGrid, type VxeGridProps } from '#/adapter/vxe-table';

import {
  financialReportSkillAdd,
  financialReportSkillDetail,
  financialReportSkillList,
  financialReportSkillRemove,
  financialReportSkillUpdate,
} from '#/api/skill/financial-report';

type EditorMode = 'add' | 'edit' | 'view';

interface SkillFormState {
  instructions: string;
  order: number;
  pageKeywordsText: string;
  purpose: string;
  skillName: string;
  title: string;
}

const saving = ref(false);
const rows = ref<FinancialReportSkill[]>([]);
const editorVisible = ref(false);
const editorMode = ref<EditorMode>('add');
const formRef = ref();
const configText = ref('{}');
const editingCore = ref(false);
const formState = reactive<SkillFormState>(emptyForm());

const editorTitle = computed(() => {
  if (editorMode.value === 'add') return '新增财报分析 Skill';
  if (editorMode.value === 'view') return '查看财报分析 Skill';
  return '修改财报分析 Skill';
});

const rules = {
  instructions: [{ required: true, message: '请输入 Skill 执行说明' }],
  order: [{ required: true, message: '请输入排序' }],
  pageKeywordsText: [{ required: true, message: '请输入证据页关键词' }],
  purpose: [{ required: true, message: '请输入分析目标' }],
  skillName: [
    { required: true, message: '请输入 Skill 编码' },
    {
      pattern: /^financial-report-[a-z0-9]+(?:-[a-z0-9]+)*$/,
      message: '必须以 financial-report- 开头，只能使用小写字母、数字和连字符',
    },
  ],
  title: [{ required: true, message: '请输入 Skill 名称' }],
};

function emptyForm(): SkillFormState {
  return {
    instructions: `# 财报计算维度\n\n## 执行契约\n\n1. 基于财报证据完成本维度计算与分析。\n2. 所有重要数字标注真实页码。\n\n## 证据要求\n\n- 不得编造未披露数据。\n- 区分披露事实、计算结果和分析判断。\n\n## 输出校验\n\n- 输出明确结论、关键指标、计算过程和风险。\n`,
    order: Math.max(rows.value.length + 1, 1),
    pageKeywordsText: '',
    purpose: '',
    skillName: 'financial-report-',
    title: '',
  };
}

async function fetchRows() {
  rows.value = (await financialReportSkillList()).sort(
    (left, right) => left.order - right.order,
  );
  return rows.value;
}

const gridOptions: VxeGridProps<FinancialReportSkill> = {
  columns: [
    { field: 'order', slots: { default: 'order' }, title: '排序', width: 80 },
    { field: 'core', slots: { default: 'type' }, title: '类型', width: 90 },
    { field: 'title', title: 'Skill 名称', minWidth: 180 },
    {
      field: 'skillName',
      slots: { default: 'skillName' },
      title: 'Skill 编码',
      minWidth: 260,
    },
    {
      field: 'purpose',
      slots: { default: 'purpose' },
      title: '分析目标',
      minWidth: 320,
    },
    {
      field: 'pageKeywords',
      slots: { default: 'keywords' },
      title: '证据页关键词',
      minWidth: 300,
    },
    {
      field: 'action',
      fixed: 'right',
      slots: { default: 'action' },
      title: '操作',
      width: 210,
    },
  ],
  height: 'auto',
  pagerConfig: {
    enabled: false,
  },
  proxyConfig: {
    ajax: {
      query: fetchRows,
    },
  },
  rowConfig: {
    keyField: 'skillName',
  },
  id: 'financial-report-skill-index',
  showOverflow: false,
};

const [BasicTable, tableApi] = useVbenVxeGrid({ gridOptions });

async function load() {
  await tableApi.query();
}

function openAdd() {
  editorMode.value = 'add';
  editingCore.value = false;
  Object.assign(formState, emptyForm());
  configText.value = JSON.stringify(
    { formulas: [], metrics: [], required_outputs: [] },
    null,
    2,
  );
  editorVisible.value = true;
}

async function openDetail(record: FinancialReportSkill, mode: 'edit' | 'view') {
  editorMode.value = mode;
  editorVisible.value = true;
  const detail = await financialReportSkillDetail(record.skillName);
  editingCore.value = detail.core;
  Object.assign(formState, {
    instructions: detail.instructions,
    order: detail.order,
    pageKeywordsText: detail.pageKeywords.join('\n'),
    purpose: detail.purpose,
    skillName: detail.skillName,
    title: detail.title,
  });
  configText.value = JSON.stringify(detail.config || {}, null, 2);
}

function openEdit(record: FinancialReportSkill) {
  return openDetail(record, 'edit');
}

function openView(record: FinancialReportSkill) {
  return openDetail(record, 'view');
}

function parseKeywords() {
  return [
    ...new Set(
      formState.pageKeywordsText
        .split(/[\n,，]/)
        .map((item) => item.trim())
        .filter(Boolean),
    ),
  ];
}

function parseConfig(): Record<string, unknown> {
  let value: unknown;
  try {
    value = JSON.parse(configText.value || '{}');
  } catch (error: any) {
    throw new Error(
      `结构化配置 JSON 格式错误：${error?.message || '无法解析'}`,
    );
  }
  if (!value || Array.isArray(value) || typeof value !== 'object') {
    throw new Error('结构化配置必须是 JSON 对象');
  }
  return value as Record<string, unknown>;
}

async function save() {
  if (editorMode.value === 'view') return;
  try {
    await formRef.value?.validate();
    const pageKeywords = parseKeywords();
    if (!pageKeywords.length) throw new Error('至少需要一个证据页关键词');
    const payload: FinancialReportSkillPayload = {
      config: parseConfig(),
      instructions: formState.instructions,
      order: formState.order,
      pageKeywords,
      purpose: formState.purpose,
      skillName: formState.skillName,
      title: formState.title,
    };
    saving.value = true;
    if (editorMode.value === 'add') {
      await financialReportSkillAdd(payload);
      message.success('Skill 新增成功，财报智能体已热加载');
    } else {
      await financialReportSkillUpdate(formState.skillName, payload);
      message.success('Skill 修改成功，财报智能体已热加载');
    }
    editorVisible.value = false;
    await load();
  } catch (error: any) {
    if (!error?.errorFields) message.error(error?.message || '保存失败');
  } finally {
    saving.value = false;
  }
}

async function removeSkill(record: FinancialReportSkill) {
  if (!record.deletable) {
    message.warning('7 个核心 Skill 只能修改，不能删除');
    return;
  }
  await financialReportSkillRemove(record.skillName);
  message.success('Skill 已删除，剩余维度已自动重新排序');
  await load();
}
</script>

<template>
  <Page :auto-content-height="true">
    <Alert
      class="mb-4"
      type="info"
      show-icon
      message="7 个需求核心 Skill 固定执行、顺序固定，可修改但不可删除；其他自选 Skill 可自由增删改查。全部已注册 Skill 按列表顺序参与编排，保存后立即热加载。"
    />
    <BasicTable table-title="财报分析 Skill 列表">
      <template #toolbar-tools>
        <Space>
          <Button @click="load">刷新</Button>
          <Button
            v-access:code="['skill:financial-report:add']"
            type="primary"
            @click="openAdd"
          >
            新增 Skill
          </Button>
        </Space>
      </template>

      <template #table-title>
        <div class="flex items-center gap-3">
          <span>财报分析 Skill 列表</span>
          <span class="text-sm font-normal text-gray-500">
            7 个核心维度 · {{ Math.max(rows.length - 7, 0) }} 个自选维度
          </span>
        </div>
      </template>

      <template #order="{ row }">
        <Tag color="blue">{{ row.order }}</Tag>
      </template>
      <template #type="{ row }">
        <Tag :color="row.core ? 'gold' : 'default'">
          {{ row.core ? '核心' : '自选' }}
        </Tag>
      </template>
      <template #skillName="{ row }">
        <span class="font-mono text-xs">{{ row.skillName }}</span>
      </template>
      <template #purpose="{ row }">
        <Tooltip :title="row.purpose">
          <span class="line-clamp-2">{{ row.purpose }}</span>
        </Tooltip>
      </template>
      <template #keywords="{ row }">
        <Space wrap :size="4">
          <Tag v-for="keyword in row.pageKeywords.slice(0, 6)" :key="keyword">
            {{ keyword }}
          </Tag>
          <Tag v-if="row.pageKeywords.length > 6">
            +{{ row.pageKeywords.length - 6 }}
          </Tag>
        </Space>
      </template>
      <template #action="{ row }">
        <Space>
          <Button
            v-access:code="['skill:financial-report:query']"
            type="link"
            @click="openView(row)"
          >
            查看
          </Button>
          <Button
            v-access:code="['skill:financial-report:edit']"
            type="link"
            @click="openEdit(row)"
          >
            修改
          </Button>
          <Popconfirm
            v-if="row.deletable"
            title="删除后该维度将不再参与后续财报分析，确认删除？"
            ok-text="确认删除"
            ok-type="danger"
            @confirm="removeSkill(row)"
          >
            <Button
              v-access:code="['skill:financial-report:remove']"
              type="link"
              danger
            >
              删除
            </Button>
          </Popconfirm>
          <Tooltip v-else title="需求规定的核心 Skill 不允许删除">
            <Button
              v-access:code="['skill:financial-report:remove']"
              type="link"
              danger
              disabled
            >
              删除
            </Button>
          </Tooltip>
        </Space>
      </template>
    </BasicTable>

    <Modal
      v-model:open="editorVisible"
      :title="editorTitle"
      :width="1000"
      :confirm-loading="saving"
      ok-text="保存并热加载"
      cancel-text="取消"
      :footer="editorMode === 'view' ? null : undefined"
      :destroy-on-close="true"
      @ok="save"
    >
      <Form ref="formRef" :model="formState" :rules="rules" layout="vertical">
        <div class="grid grid-cols-1 gap-x-4 md:grid-cols-3">
          <Form.Item label="Skill 编码" name="skillName" class="md:col-span-2">
            <Input
              v-model:value="formState.skillName"
              :disabled="editorMode !== 'add'"
              placeholder="financial-report-example"
            />
          </Form.Item>
          <Form.Item label="执行顺序" name="order">
            <InputNumber
              v-model:value="formState.order"
              :min="1"
              :max="100"
              class="w-full"
              :disabled="editorMode === 'view' || editingCore"
            />
            <div v-if="editingCore" class="mt-1 text-gray-500">
              核心 Skill 的执行顺序由需求固定，不允许调整。
            </div>
          </Form.Item>
        </div>
        <Form.Item label="Skill 名称" name="title">
          <Input
            v-model:value="formState.title"
            :disabled="editorMode === 'view'"
            placeholder="如：盈利能力"
          />
        </Form.Item>
        <Form.Item label="分析目标" name="purpose">
          <Input.TextArea
            v-model:value="formState.purpose"
            :rows="2"
            :disabled="editorMode === 'view'"
            placeholder="说明该 Skill 需要解决的核心问题"
          />
        </Form.Item>
        <Form.Item label="证据页关键词" name="pageKeywordsText">
          <Input.TextArea
            v-model:value="formState.pageKeywordsText"
            :rows="3"
            :disabled="editorMode === 'view'"
            placeholder="每行一个关键词，也可使用逗号分隔"
          />
        </Form.Item>
        <Form.Item label="Skill 执行说明（SKILL.md）" name="instructions">
          <Input.TextArea
            v-model:value="formState.instructions"
            :rows="13"
            :disabled="editorMode === 'view'"
            class="skill-code-editor"
            placeholder="包括执行契约、证据要求和输出校验"
          />
        </Form.Item>
        <Form.Item label="完整结构化配置（dimension.json）">
          <Input.TextArea
            v-model:value="configText"
            :rows="13"
            :disabled="editorMode === 'view'"
            class="skill-code-editor"
            placeholder="可维护 metrics、formulas、required_outputs、risk_checks 等扩展字段"
          />
        </Form.Item>
      </Form>
    </Modal>
  </Page>
</template>

<style scoped>
.skill-code-editor :deep(textarea) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
  line-height: 1.55;
}
</style>
