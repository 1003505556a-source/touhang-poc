<script setup lang="ts">
import type { IndustryFundDraft } from '#/api/industry-fund/draft/model';

import { h, onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';

import { Page } from '@vben/common-ui';

import {
  Button,
  Card,
  Form,
  Input,
  message,
  Modal,
  Popconfirm,
  Space,
  Table,
  Tag,
} from 'ant-design-vue';

import {
  draftAdd,
  draftExport,
  draftList,
  draftRemove,
} from '#/api/industry-fund/draft';

const router = useRouter();
const loading = ref(false);
const rows = ref<IndustryFundDraft[]>([]);
const total = ref(0);
const query = reactive({
  pageNum: 1,
  pageSize: 10,
  projectName: '',
});
const statusMap: Record<string, { color: string; text: string }> = {
  DRAFT: { color: 'default', text: '草稿' },
  RECOGNIZING: { color: 'processing', text: '识别中' },
  REVIEWING: { color: 'warning', text: '待确认' },
  COMPLETED: { color: 'success', text: '已完成' },
};

async function load() {
  loading.value = true;
  try {
    const result = await draftList(query);
    rows.value = result.rows || [];
    total.value = result.total || 0;
  } finally {
    loading.value = false;
  }
}

function openDraft(id: number | string) {
  router.push(`/industry-fund/smart-form/edit/${id}`);
}

function handleAdd() {
  let projectName = '';
  Modal.confirm({
    title: '新建产业基金填单',
    content: () =>
      h(Input, {
        placeholder: '请输入项目名称',
        onChange: (e: any) => {
          projectName = e.target.value;
        },
      }),
    async onOk() {
      if (!projectName.trim()) {
        message.warning('请输入项目名称');
        throw new Error('项目名称不能为空');
      }
      const id = await draftAdd({
        projectName: projectName.trim(),
        status: 'DRAFT',
        formData: { projectName: projectName.trim() },
      });
      openDraft(id);
    },
  });
}

async function handleDelete(id: number | string) {
  await draftRemove(id);
  await load();
}
async function handleExport(id: number | string, projectName: string) {
  const data = await draftExport(id);
  const url = URL.createObjectURL(
    new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' }),
  );
  const link = document.createElement('a');
  link.href = url;
  link.download = `${projectName || '产业基金填单'}.json`;
  link.click();
  URL.revokeObjectURL(url);
}
function edit(record: IndustryFundDraft) {
  openDraft(record.id!);
}
function download(record: IndustryFundDraft) {
  return handleExport(record.id!, record.projectName);
}

onMounted(load);
</script>

<template>
  <Page auto-content-height>
    <Card title="产业基金智能填单">
      <Form layout="inline" class="mb-4">
        <Form.Item label="项目名称">
          <Input
            v-model:value="query.projectName"
            allow-clear
            @press-enter="load"
          />
        </Form.Item>
        <Form.Item>
          <Space>
            <Button type="primary" @click="load">查询</Button>
            <Button v-access:code="['industry:fund:add']" @click="handleAdd">
              新增填单
            </Button>
          </Space>
        </Form.Item>
      </Form>
      <Table
        :data-source="rows"
        :loading="loading"
        row-key="id"
        :pagination="{
          current: query.pageNum,
          pageSize: query.pageSize,
          total,
          onChange: (page: number) => {
            query.pageNum = page;
            load();
          },
        }"
      >
        <Table.Column title="项目名称" data-index="projectName" />
        <Table.Column title="表单版本" data-index="formVersion" width="110" />
        <Table.Column title="状态" width="110">
          <template #default="{ record }">
            <Tag :color="statusMap[record.status]?.color">
              {{ statusMap[record.status]?.text || record.status }}
            </Tag>
          </template>
        </Table.Column>
        <Table.Column title="更新时间" data-index="updateTime" width="180" />
        <Table.Column title="Token 消耗量" data-index="totalTokens" width="130">
          <template #default="{ text }">{{ text ?? '-' }}</template>
        </Table.Column>
        <Table.Column title="耗时" data-index="durationMs" width="110">
          <template #default="{ text }">{{ text == null ? '-' : `${(text / 1000).toFixed(1)} 秒` }}</template>
        </Table.Column>
        <Table.Column title="操作" width="260">
          <template #default="{ record }">
            <Space>
              <Button type="link" @click="edit(record)">继续填单</Button>
              <Button type="link" @click="download(record)">导出</Button>
              <Popconfirm
                title="确认删除该草稿及关联材料？"
                @confirm="handleDelete(record.id)"
              >
                <Button type="link" danger>删除</Button>
              </Popconfirm>
            </Space>
          </template>
        </Table.Column>
      </Table>
    </Card>
  </Page>
</template>
