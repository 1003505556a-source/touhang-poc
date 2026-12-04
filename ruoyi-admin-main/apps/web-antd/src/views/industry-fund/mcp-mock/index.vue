<script setup lang="ts">
import type { IndustryFundOption } from '#/api/industry-fund/draft/model';
import type { IndustryFundMcpMockRule } from '#/api/industry-fund/mcp-mock';

import { onMounted, reactive, ref } from 'vue';

import { Page } from '@vben/common-ui';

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
  mcpMockOptionRemove,
  mcpMockOptionReset,
  mcpMockOptionSave,
  mcpMockQuery,
  mcpMockRuleList,
  mcpMockRuleRemove,
  mcpMockRuleSave,
  mcpMockTest,
} from '#/api/industry-fund/mcp-mock';

import { fundFormSections } from '../form/form-schema';

const fields = fundFormSections
  .flatMap((section) => section.fields)
  .filter((field) => field.type === 'select')
  .map((field) => ({ label: field.label, value: field.code }));
const tab = ref('data');
const fieldCode = ref(fields[0]?.value || 'companyId');
const keyword = ref('');
const loading = ref(false);
const stale = ref(false);
const rows = ref<IndustryFundOption[]>([]);
const rules = ref<IndustryFundMcpMockRule[]>([]);
const optionOpen = ref(false);
const ruleOpen = ref(false);
const saving = ref(false);
const optionForm = reactive<any>({
  aliases: '',
  fieldCode: fieldCode.value,
  optionLabel: '',
  optionValue: '',
  sortOrder: 0,
  status: '0',
});
const ruleForm = reactive<IndustryFundMcpMockRule>({
  delayMs: 0,
  fieldCode: fieldCode.value,
  responseMode: 'NORMAL',
  status: '0',
});

async function loadOptions() {
  loading.value = true;
  try {
    const result = await mcpMockQuery({
      fieldCode: fieldCode.value,
      includeDisabled: true,
      keyword: keyword.value,
      limit: 500,
    });
    rows.value = result.items;
    stale.value = result.stale;
  } finally {
    loading.value = false;
  }
}
async function testMcp() {
  loading.value = true;
  try {
    const result = await mcpMockTest({
      fieldCode: fieldCode.value,
      includeDisabled: true,
      keyword: keyword.value,
      limit: 500,
    });
    rows.value = result.items;
    stale.value = result.stale;
    message.success(`MCP调用成功，返回 ${result.items.length} 条数据`);
  } finally {
    loading.value = false;
  }
}
async function loadRules() {
  rules.value = await mcpMockRuleList();
}
function editOption(record?: IndustryFundOption) {
  Object.assign(optionForm, {
    aliases: record?.aliases || '',
    fieldCode: record?.fieldCode || fieldCode.value,
    id: record?.id,
    optionLabel: record?.label || '',
    optionValue: record?.value || '',
    parentValue: record?.parentValue,
    sortOrder: record?.sortOrder || 0,
    status: record?.status || '0',
  });
  optionOpen.value = true;
}
function editRule(record?: IndustryFundMcpMockRule) {
  Object.assign(ruleForm, {
    delayMs: record?.delayMs || 0,
    errorCode: record?.errorCode || '',
    errorMessage: record?.errorMessage || '',
    fieldCode: record?.fieldCode || fieldCode.value,
    id: record?.id,
    responseMode: record?.responseMode || 'NORMAL',
    status: record?.status || '0',
  });
  ruleOpen.value = true;
}
async function saveOption() {
  if (
    !optionForm.fieldCode ||
    !optionForm.optionValue?.trim() ||
    !optionForm.optionLabel?.trim()
  ) {
    message.warning('请填写字段、保存值和显示名称');
    return;
  }
  saving.value = true;
  try {
    await mcpMockOptionSave(optionForm);
    fieldCode.value = optionForm.fieldCode;
    optionOpen.value = false;
    await loadOptions();
  } finally {
    saving.value = false;
  }
}
async function saveRule() {
  saving.value = true;
  try {
    await mcpMockRuleSave(ruleForm);
    ruleOpen.value = false;
    await loadRules();
  } finally {
    saving.value = false;
  }
}
async function removeOption(id: number | string) {
  await mcpMockOptionRemove(id);
  await loadOptions();
}
async function removeRule(id: number | string) {
  await mcpMockRuleRemove(id);
  await loadRules();
}
async function resetSeed() {
  await mcpMockOptionReset();
  await loadOptions();
}
onMounted(() => Promise.all([loadOptions(), loadRules()]));
</script>

<template>
  <Page title="MCP Mock 管理">
    <Alert
      class="mb-4"
      show-icon
      type="info"
      message="智能填单所有下拉码值均通过标准 MCP 获取。这里维护 Mock 数据并测试真实 MCP 调用；故障模拟总开关由系统参数 industry.fund.optionMcpFaultEnabled 控制。"
    />
    <Card>
      <Tabs v-model:active-key="tab">
        <Tabs.TabPane key="data" tab="Mock 数据">
          <Space class="mb-4" wrap>
            <Select
              v-model:value="fieldCode"
              :options="fields"
              class="w-52"
              @change="loadOptions"
            />
            <Input
              v-model:value="keyword"
              allow-clear
              class="w-60"
              placeholder="搜索名称或别名"
              @press-enter="loadOptions"
            />
            <Button @click="loadOptions">查询</Button>
            <Button
              v-access:code="['industry:fund:mock:test']"
              type="dashed"
              @click="testMcp"
            >
              测试 MCP
            </Button>
            <Button
              v-access:code="['industry:fund:mock:add']"
              type="primary"
              @click="editOption()"
            >
              新增数据
            </Button>
            <Popconfirm title="确定恢复内置快照？" @confirm="resetSeed">
              <Button v-access:code="['industry:fund:mock:edit']" danger>
                恢复快照
              </Button>
            </Popconfirm>
            <Tag v-if="stale" color="orange">当前为旧缓存</Tag>
          </Space>
          <Table :data-source="rows" :loading="loading" row-key="id">
            <Table.Column title="保存值" data-index="value" width="210" />
            <Table.Column title="显示名称" data-index="label" />
            <Table.Column title="别名" data-index="aliases" />
            <Table.Column title="状态" width="80">
              <template #default="{ record }">
                {{ record.status === '0' ? '启用' : '停用' }}
              </template>
            </Table.Column>
            <Table.Column title="操作" width="140">
              <template #default="{ record }">
                <Button
                  v-access:code="['industry:fund:mock:edit']"
                  type="link"
                  size="small"
                  @click="editOption(record)"
                >
                  修改
                </Button>
                <Popconfirm
                  title="确定删除？"
                  @confirm="removeOption(record.id)"
                >
                  <Button
                    v-access:code="['industry:fund:mock:remove']"
                    type="link"
                    danger
                    size="small"
                  >
                    删除
                  </Button>
                </Popconfirm>
              </template>
            </Table.Column>
          </Table>
        </Tabs.TabPane>
        <Tabs.TabPane key="fault" tab="故障模拟">
          <div class="mb-4">
            <Button type="primary" @click="editRule()">新增规则</Button>
          </div>
          <Table :data-source="rules" row-key="id">
            <Table.Column title="字段" data-index="fieldCode" />
            <Table.Column title="响应模式" data-index="responseMode">
              <template #default="{ text }">
                <Tag
                  :color="
                    text === 'ERROR'
                      ? 'red'
                      : text === 'EMPTY'
                        ? 'orange'
                        : 'green'
                  "
                >
                  {{ text }}
                </Tag>
              </template>
            </Table.Column>
            <Table.Column title="延迟(ms)" data-index="delayMs" />
            <Table.Column title="错误信息" data-index="errorMessage" />
            <Table.Column title="状态">
              <template #default="{ record }">
                {{ record.status === '0' ? '启用' : '停用' }}
              </template>
            </Table.Column>
            <Table.Column title="操作">
              <template #default="{ record }">
                <Button type="link" @click="editRule(record)">修改</Button>
                <Popconfirm title="确定删除？" @confirm="removeRule(record.id)">
                  <Button type="link" danger>删除</Button>
                </Popconfirm>
              </template>
            </Table.Column>
          </Table>
        </Tabs.TabPane>
      </Tabs>
    </Card>
    <Modal
      v-model:open="optionOpen"
      :title="optionForm.id ? '修改 Mock 数据' : '新增 Mock 数据'"
      :confirm-loading="saving"
      @ok="saveOption"
    >
      <Form layout="vertical">
        <Form.Item label="字段" required>
          <Select v-model:value="optionForm.fieldCode" :options="fields" />
        </Form.Item>
        <Form.Item label="保存值" required>
          <Input v-model:value="optionForm.optionValue" />
        </Form.Item>
        <Form.Item label="显示名称" required>
          <Input v-model:value="optionForm.optionLabel" />
        </Form.Item>
        <Form.Item label="别名">
          <Input
            v-model:value="optionForm.aliases"
            placeholder="多个别名用逗号分隔"
          />
        </Form.Item>
        <Form.Item label="父级码值">
          <Input v-model:value="optionForm.parentValue" />
        </Form.Item>
        <Form.Item label="排序">
          <InputNumber v-model:value="optionForm.sortOrder" class="w-full" />
        </Form.Item>
        <Form.Item label="启用">
          <Switch
            :checked="optionForm.status === '0'"
            @change="(v) => (optionForm.status = v ? '0' : '1')"
          />
        </Form.Item>
      </Form>
    </Modal>
    <Modal
      v-model:open="ruleOpen"
      title="MCP 故障规则"
      :confirm-loading="saving"
      @ok="saveRule"
    >
      <Form layout="vertical">
        <Form.Item label="字段">
          <Select v-model:value="ruleForm.fieldCode" :options="fields" />
        </Form.Item>
        <Form.Item label="响应模式">
          <Select
            v-model:value="ruleForm.responseMode"
            :options="[
              { label: '正常', value: 'NORMAL' },
              { label: '返回空数据', value: 'EMPTY' },
              { label: '返回错误', value: 'ERROR' },
            ]"
          />
        </Form.Item>
        <Form.Item label="延迟(ms)">
          <InputNumber
            v-model:value="ruleForm.delayMs"
            :min="0"
            :max="10000"
            class="w-full"
          />
        </Form.Item>
        <Form.Item v-if="ruleForm.responseMode === 'ERROR'" label="错误码">
          <Input v-model:value="ruleForm.errorCode" />
        </Form.Item>
        <Form.Item v-if="ruleForm.responseMode === 'ERROR'" label="错误信息">
          <Input v-model:value="ruleForm.errorMessage" />
        </Form.Item>
        <Form.Item label="启用">
          <Switch
            :checked="ruleForm.status === '0'"
            @change="(v) => (ruleForm.status = v ? '0' : '1')"
          />
        </Form.Item>
      </Form>
    </Modal>
  </Page>
</template>
