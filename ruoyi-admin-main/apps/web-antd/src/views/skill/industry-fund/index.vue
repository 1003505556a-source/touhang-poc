<script setup lang="ts">
import type {
  IndustryFundFieldContract,
  IndustryFundSkill,
  IndustryFundSkillPayload,
  IndustryFundSkillTool,
} from '#/api/skill/industry-fund';

import { computed, onMounted, reactive, ref } from 'vue';

import { Page } from '@vben/common-ui';
import { cloneDeep } from '@vben/utils';

import {
  Alert,
  Button,
  Card,
  Form,
  Input,
  InputNumber,
  message,
  Modal,
  Popconfirm,
  Select,
  Space,
  Switch,
  Table,
  Tabs,
  Tag,
} from 'ant-design-vue';

import {
  industryFundSkillList,
  industryFundSkillUpdate,
} from '#/api/skill/industry-fund';

const fieldTypeOptions = [
  { label: '单行文本', value: 'text' },
  { label: '多行文本', value: 'textarea' },
  { label: '金额', value: 'amount' },
  { label: '数字', value: 'number' },
  { label: '日期', value: 'date' },
  { label: '布尔值', value: 'boolean' },
  { label: '单选下拉', value: 'select' },
  { label: '多选下拉', value: 'multi-select' },
];
const generationModeOptions = [
  { label: '仅按证据原文抽取', value: 'EXTRACTED_ONLY' },
  { label: '允许基于证据归纳润色', value: 'EXTRACT_OR_POLISH' },
];

const loading = ref(false);
const rows = ref<IndustryFundSkill[]>([]);
const open = ref(false);
const saving = ref(false);
const current = ref<IndustryFundSkill>();
const activeTab = ref('fields');
const fieldOpen = ref(false);
const fieldIndex = ref(-1);
const fieldDraft = ref<IndustryFundFieldContract>();
const fieldAliases = ref('');
const toolOpen = ref(false);
const toolIndex = ref(-1);
const toolDraft = ref<IndustryFundSkillTool>();

const form = reactive<IndustryFundSkillPayload>({
  changeNote: '',
  fieldContracts: [],
  instructions: '',
  sortOrder: 10,
  status: '0',
  title: '',
  tools: [],
});

const toolOptions = computed(() =>
  form.tools.map((tool) => ({
    label: `${tool.name} (${tool.toolCode})`,
    value: tool.toolCode,
  })),
);

function clone<T>(value: T): T {
  return cloneDeep(value);
}

async function load() {
  loading.value = true;
  try {
    rows.value = await industryFundSkillList();
  } finally {
    loading.value = false;
  }
}

function edit(row: IndustryFundSkill) {
  try {
    current.value = row;
    Object.assign(
      form,
      clone({
        changeNote: '',
        fieldContracts: row.fieldContracts || [],
        instructions: row.instructions,
        sortOrder: row.sortOrder,
        status: row.status,
        title: row.title,
        tools: row.tools || [],
      }),
    );
    activeTab.value = 'fields';
    open.value = true;
  } catch (error) {
    console.error('打开智能填单 Skill 编辑器失败', error);
    message.error('Skill 配置读取失败，请刷新后重试');
  }
}

async function save() {
  if (!current.value) return;
  if (!form.title.trim() || !form.instructions.trim()) {
    message.warning('请填写 Skill 名称和总体执行规则');
    return;
  }
  const contracts = clone(form.fieldContracts);
  const tools = clone(form.tools).map((tool) => ({
    ...tool,
    fieldCodes: contracts
      .filter((field) => field.toolCode === tool.toolCode)
      .map((field) => field.fieldCode),
  }));
  saving.value = true;
  try {
    await industryFundSkillUpdate(current.value.skillCode, {
      ...clone(form),
      fieldContracts: contracts,
      tools,
    });
    message.success('Skill 已更新，新识别任务将立即使用');
    open.value = false;
    await load();
  } finally {
    saving.value = false;
  }
}

function editField(index: number) {
  const field = form.fieldContracts[index];
  if (!field) return;
  fieldIndex.value = index;
  fieldDraft.value = clone(field);
  fieldAliases.value = field.aliases?.join('、') || '';
  fieldOpen.value = true;
}

function saveField() {
  const field = fieldDraft.value;
  if (!field) return;
  if (
    !field.label.trim() ||
    !field.description.trim() ||
    !field.extractionRule.trim() ||
    !field.evidenceRule.trim() ||
    !field.valueRule.trim()
  ) {
    message.warning('字段业务含义、抽取规则、证据规则和取值规则必须完整填写');
    return;
  }
  if (isOptionField(field) && !field.toolCode) {
    message.warning('下拉字段必须选择一个由 Skill 提供的工具');
    return;
  }
  field.aliases = fieldAliases.value
    .split(/[、,，;；\n]+/)
    .map((item) => item.trim())
    .filter(Boolean);
  if (!isOptionField(field)) field.toolCode = undefined;
  form.fieldContracts[fieldIndex.value] = clone(field);
  fieldOpen.value = false;
}

function addTool() {
  toolIndex.value = -1;
  toolDraft.value = {
    fieldCodes: [],
    instructions:
      '为本 Skill 的下拉字段查询候选项并将模型返回名称匹配为业务码值。',
    matchToolName: 'match_industry_fund_options',
    mcpServerConfigKey: 'industry.fund.optionMcpUrl',
    name: '码值查询与匹配工具',
    queryToolName: 'query_industry_fund_options',
    toolCode: `${current.value?.sectionKey || 'industry-fund'}-option-tool`,
    type: 'MCP',
  };
  toolOpen.value = true;
}

function editTool(index: number) {
  toolIndex.value = index;
  toolDraft.value = clone(form.tools[index]);
  toolOpen.value = true;
}

function saveTool() {
  const tool = toolDraft.value;
  if (!tool) return;
  if (
    !tool.toolCode.trim() ||
    !tool.name.trim() ||
    !tool.mcpServerConfigKey.trim() ||
    !tool.queryToolName.trim() ||
    !tool.matchToolName.trim() ||
    !tool.instructions.trim()
  ) {
    message.warning('请完整填写工具和 MCP 绑定信息');
    return;
  }
  const duplicate = form.tools.some(
    (item, index) =>
      item.toolCode === tool.toolCode && index !== toolIndex.value,
  );
  if (duplicate) {
    message.warning('工具编码不能重复');
    return;
  }
  if (toolIndex.value < 0) form.tools.push(clone(tool));
  else form.tools[toolIndex.value] = clone(tool);
  toolOpen.value = false;
}

function removeTool(index: number) {
  const tool = form.tools[index];
  if (!tool) return;
  if (form.fieldContracts.some((field) => field.toolCode === tool.toolCode)) {
    message.warning('该工具仍被字段契约引用，请先调整相应字段');
    return;
  }
  form.tools.splice(index, 1);
}

function isOptionField(field: IndustryFundFieldContract) {
  return ['multi-select', 'select'].includes(field.type);
}

function toolFieldCodes(toolCode: string) {
  return form.fieldContracts
    .filter((field) => field.toolCode === toolCode)
    .map((field) => field.fieldCode);
}

function toggleStatus(value: boolean | number | string) {
  form.status = value ? '0' : '1';
}

onMounted(load);
</script>

<template>
  <Page title="智能填单 Skill 管理">
    <Alert
      class="mb-4"
      type="info"
      show-icon
      message="每个 Skill 必须覆盖对应填单页签的全部可识别字段。每个字段都维护类型、别名、业务含义、抽取规则、证据规则、取值规则和生成方式；下拉字段必须引用 Skill 工具，再由工具调用配置的 MCP。"
    />
    <Card title="智能填单 Skill 列表">
      <div class="mb-4 flex justify-end">
        <Button @click="load">刷新</Button>
      </div>
      <Table :data-source="rows" :loading="loading" row-key="skillCode">
        <Table.Column title="排序" data-index="sortOrder" width="70" />
        <Table.Column title="Skill 名称" data-index="title" />
        <Table.Column title="对应页签" data-index="sectionKey" width="120" />
        <Table.Column title="完整字段契约" width="140">
          <template #default="{ record }">
            <Tag
              :color="
                record.fieldContracts.length === record.fieldCodes.length
                  ? 'green'
                  : 'red'
              "
            >
              {{ record.fieldContracts.length }}/{{ record.fieldCodes.length }}
              个字段
            </Tag>
          </template>
        </Table.Column>
        <Table.Column title="工具" width="90">
          <template #default="{ record }">
            {{ record.tools.length }} 个
          </template>
        </Table.Column>
        <Table.Column title="状态" width="80">
          <template #default="{ record }">
            <Tag :color="record.status === '0' ? 'green' : 'default'">
              {{ record.status === '0' ? '启用' : '停用' }}
            </Tag>
          </template>
        </Table.Column>
        <Table.Column title="更新时间" data-index="updateTime" width="180" />
        <Table.Column title="操作" width="100">
          <template #default="{ record }">
            <Button
              v-access:code="['skill:industry-fund:edit']"
              type="link"
              @click="edit(record)"
            >
              修改
            </Button>
          </template>
        </Table.Column>
      </Table>
    </Card>

    <Modal
      v-model:open="open"
      :title="`配置 ${current?.title || ''} 完整契约`"
      width="1200px"
      :confirm-loading="saving"
      @ok="save"
    >
      <Tabs v-model:active-key="activeTab">
        <Tabs.TabPane key="fields" tab="全部字段契约">
          <Alert
            class="mb-3"
            type="warning"
            show-icon
            message="字段数量和编码不可缺失。下拉字段通过“工具编码”绑定 Skill 工具；其他字段也必须填写完整抽取与证据规则。"
          />
          <Table
            :data-source="form.fieldContracts"
            :pagination="false"
            row-key="fieldCode"
            :scroll="{ y: 430 }"
            size="small"
          >
            <Table.Column title="字段名称" data-index="label" width="170" />
            <Table.Column title="字段编码" data-index="fieldCode" width="190" />
            <Table.Column title="类型" data-index="type" width="110" />
            <Table.Column title="必填" width="65">
              <template #default="{ record }">
                {{ record.required ? '是' : '否' }}
              </template>
            </Table.Column>
            <Table.Column title="生成方式" width="160">
              <template #default="{ record }">
                {{
                  record.generationMode === 'EXTRACT_OR_POLISH'
                    ? '证据归纳润色'
                    : '仅原文抽取'
                }}
              </template>
            </Table.Column>
            <Table.Column title="Skill 工具">
              <template #default="{ record }">
                {{ record.toolCode || '不需要工具' }}
              </template>
            </Table.Column>
            <Table.Column title="操作" width="80">
              <template #default="{ index }">
                <Button type="link" @click="editField(index)">编辑</Button>
              </template>
            </Table.Column>
          </Table>
        </Tabs.TabPane>

        <Tabs.TabPane key="tools" tab="Skill 工具与 MCP">
          <div class="mb-3 flex justify-between">
            <Alert
              class="flex-1"
              type="info"
              show-icon
              message="业务代码调用 Skill 工具；工具契约中的 MCP 服务配置键和操作名决定最终调用哪个 MCP。"
            />
            <Button class="ml-3" type="primary" @click="addTool">
              新增工具
            </Button>
          </div>
          <Table
            :data-source="form.tools"
            :pagination="false"
            row-key="toolCode"
          >
            <Table.Column title="工具名称" data-index="name" />
            <Table.Column title="工具编码" data-index="toolCode" />
            <Table.Column
              title="MCP 服务配置键"
              data-index="mcpServerConfigKey"
            />
            <Table.Column title="MCP 查询操作" data-index="queryToolName" />
            <Table.Column title="MCP 匹配操作" data-index="matchToolName" />
            <Table.Column title="覆盖字段" width="100">
              <template #default="{ record }">
                <Tag color="blue">
                  {{ toolFieldCodes(record.toolCode).length }} 个
                </Tag>
              </template>
            </Table.Column>
            <Table.Column title="操作" width="130">
              <template #default="{ index }">
                <Space>
                  <Button type="link" @click="editTool(index)">编辑</Button>
                  <Popconfirm
                    title="确认删除该工具？"
                    @confirm="removeTool(index)"
                  >
                    <Button type="link" danger>删除</Button>
                  </Popconfirm>
                </Space>
              </template>
            </Table.Column>
          </Table>
        </Tabs.TabPane>

        <Tabs.TabPane key="general" tab="总体规则">
          <Form layout="vertical">
            <Form.Item label="Skill 名称" required>
              <Input v-model:value="form.title" />
            </Form.Item>
            <Form.Item label="总体执行规则" required>
              <Input.TextArea v-model:value="form.instructions" :rows="10" />
            </Form.Item>
            <Form.Item label="排序">
              <InputNumber
                v-model:value="form.sortOrder"
                :min="1"
                class="w-full"
              />
            </Form.Item>
            <Form.Item label="启用">
              <Switch :checked="form.status === '0'" @change="toggleStatus" />
            </Form.Item>
            <Form.Item label="变更说明">
              <Input
                v-model:value="form.changeNote"
                placeholder="说明本次字段契约或工具变更原因"
              />
            </Form.Item>
          </Form>
        </Tabs.TabPane>
      </Tabs>
    </Modal>

    <Modal
      v-model:open="fieldOpen"
      title="编辑字段完整契约"
      width="900px"
      @ok="saveField"
    >
      <Form v-if="fieldDraft" layout="vertical">
        <div class="grid grid-cols-2 gap-x-4">
          <Form.Item label="字段编码">
            <Input :value="fieldDraft.fieldCode" disabled />
          </Form.Item>
          <Form.Item label="字段名称" required>
            <Input v-model:value="fieldDraft.label" />
          </Form.Item>
          <Form.Item label="字段类型" required>
            <Select
              v-model:value="fieldDraft.type"
              :options="fieldTypeOptions"
            />
          </Form.Item>
          <Form.Item label="单位">
            <Input v-model:value="fieldDraft.unit" />
          </Form.Item>
          <Form.Item label="生成方式" required>
            <Select
              v-model:value="fieldDraft.generationMode"
              :options="generationModeOptions"
            />
          </Form.Item>
          <Form.Item label="Skill 工具" :required="isOptionField(fieldDraft)">
            <Select
              v-model:value="fieldDraft.toolCode"
              :options="toolOptions"
              :disabled="!isOptionField(fieldDraft)"
              allow-clear
              placeholder="下拉字段必须选择工具"
            />
          </Form.Item>
        </div>
        <Space class="mb-4">
          <span>页面必填</span><Switch v-model:checked="fieldDraft.required" />
          <span>页面只读</span><Switch v-model:checked="fieldDraft.readonly" />
          <span>页面隐藏</span><Switch v-model:checked="fieldDraft.hidden" />
        </Space>
        <Form.Item label="字段别名">
          <Input
            v-model:value="fieldAliases"
            placeholder="多个别名使用顿号或逗号分隔"
          />
        </Form.Item>
        <Form.Item label="业务含义" required>
          <Input.TextArea v-model:value="fieldDraft.description" :rows="2" />
        </Form.Item>
        <Form.Item label="抽取规则" required>
          <Input.TextArea v-model:value="fieldDraft.extractionRule" :rows="3" />
        </Form.Item>
        <Form.Item label="证据规则" required>
          <Input.TextArea v-model:value="fieldDraft.evidenceRule" :rows="3" />
        </Form.Item>
        <Form.Item label="取值与格式规则" required>
          <Input.TextArea v-model:value="fieldDraft.valueRule" :rows="3" />
        </Form.Item>
      </Form>
    </Modal>

    <Modal
      v-model:open="toolOpen"
      title="配置 Skill 工具与 MCP"
      width="780px"
      @ok="saveTool"
    >
      <Form v-if="toolDraft" layout="vertical">
        <div class="grid grid-cols-2 gap-x-4">
          <Form.Item label="工具编码" required>
            <Input v-model:value="toolDraft.toolCode" />
          </Form.Item>
          <Form.Item label="工具名称" required>
            <Input v-model:value="toolDraft.name" />
          </Form.Item>
        </div>
        <Form.Item label="MCP 服务配置键" required>
          <Input
            v-model:value="toolDraft.mcpServerConfigKey"
            placeholder="例如 industry.fund.optionMcpUrl"
          />
        </Form.Item>
        <div class="grid grid-cols-2 gap-x-4">
          <Form.Item label="MCP 查询操作名" required>
            <Input v-model:value="toolDraft.queryToolName" />
          </Form.Item>
          <Form.Item label="MCP 匹配操作名" required>
            <Input v-model:value="toolDraft.matchToolName" />
          </Form.Item>
        </div>
        <Form.Item label="工具调用说明" required>
          <Input.TextArea v-model:value="toolDraft.instructions" :rows="4" />
        </Form.Item>
        <Alert
          type="info"
          show-icon
          message="适用字段由每个字段契约引用的工具编码自动汇总，无需重复维护。"
        />
      </Form>
    </Modal>
  </Page>
</template>
