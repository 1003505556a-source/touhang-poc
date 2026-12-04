<script setup lang="ts">
import type { IndustryFundOption } from '#/api/industry-fund/draft/model';

import { onMounted, reactive, ref } from 'vue';

import { Page } from '@vben/common-ui';

import {
  Button,
  Card,
  Form,
  Input,
  InputNumber,
  Modal,
  Popconfirm,
  Select,
  Space,
  Switch,
  Table,
} from 'ant-design-vue';

import {
  industryFundOptionRemove,
  industryFundOptionReset,
  industryFundOptions,
  industryFundOptionSave,
} from '#/api/industry-fund/draft';

import { fundOptionFields } from '../form/form-schema';

const fields = fundOptionFields.map((field) => ({
  label: field.label,
  value: field.code,
}));
const fieldCode = ref(fields[0]?.value || 'companyId');
const keyword = ref('');
const loading = ref(false);
const rows = ref<IndustryFundOption[]>([]);
const open = ref(false);
const saving = ref(false);
const form = reactive<any>({
  aliases: '',
  fieldCode: fieldCode.value,
  optionLabel: '',
  optionValue: '',
  sortOrder: 0,
  status: '0',
});

async function load() {
  loading.value = true;
  try {
    rows.value = await industryFundOptions(fieldCode.value, keyword.value);
  } finally {
    loading.value = false;
  }
}
function edit(record?: IndustryFundOption) {
  Object.assign(form, {
    aliases: record?.aliases || '',
    fieldCode: record?.fieldCode || fieldCode.value,
    id: record?.id,
    optionLabel: record?.label || '',
    optionValue: record?.value || '',
    parentValue: record?.parentValue,
    sortOrder: record?.sortOrder || 0,
    status: record?.status || '0',
  });
  open.value = true;
}
async function save() {
  saving.value = true;
  try {
    await industryFundOptionSave(form);
    open.value = false;
    await load();
  } finally {
    saving.value = false;
  }
}
async function remove(id: number | string) {
  await industryFundOptionRemove(id);
  await load();
}
async function resetSeed() {
  await industryFundOptionReset();
  await load();
}
onMounted(load);
</script>

<template>
  <Page title="产业基金码值维护">
    <Card>
      <Space class="mb-4" wrap>
        <Select
          v-model:value="fieldCode"
          :options="fields"
          class="w-52"
          @change="load"
        />
        <Input
          v-model:value="keyword"
          allow-clear
          class="w-60"
          placeholder="搜索名称或别名"
          @press-enter="load"
        />
        <Button @click="load">查询</Button>
        <Button type="primary" @click="edit()">新增码值</Button>
        <Popconfirm
          title="将恢复为项目内置快照，确定继续？"
          @confirm="resetSeed"
        >
          <Button danger>恢复内置快照</Button>
        </Popconfirm>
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
        <Table.Column title="操作" width="130">
          <template #default="{ record }">
            <Button type="link" size="small" @click="edit(record)">修改</Button>
            <Popconfirm title="确定删除？" @confirm="remove(record.id)">
              <Button type="link" danger size="small">删除</Button>
            </Popconfirm>
          </template>
        </Table.Column>
      </Table>
    </Card>
    <Modal
      v-model:open="open"
      title="码值维护"
      :confirm-loading="saving"
      @ok="save"
    >
      <Form layout="vertical">
        <Form.Item label="字段">
          <Select v-model:value="form.fieldCode" :options="fields" />
        </Form.Item>
        <Form.Item label="保存值">
          <Input v-model:value="form.optionValue" />
        </Form.Item>
        <Form.Item label="显示名称">
          <Input v-model:value="form.optionLabel" />
        </Form.Item>
        <Form.Item label="别名">
          <Input
            v-model:value="form.aliases"
            placeholder="多个别名用逗号分隔"
          />
        </Form.Item>
        <Form.Item label="父级码值">
          <Input v-model:value="form.parentValue" />
        </Form.Item>
        <Form.Item label="排序">
          <InputNumber v-model:value="form.sortOrder" class="w-full" />
        </Form.Item>
        <Form.Item label="启用">
          <Switch
            :checked="form.status === '0'"
            @change="(value) => (form.status = value ? '0' : '1')"
          />
        </Form.Item>
      </Form>
    </Modal>
  </Page>
</template>
