<script setup lang="ts">
import type { FinancialReportResult } from '#/api/business/financial-report';

import { computed, onMounted, reactive, ref } from 'vue';

import { MarkdownPreviewer, Page } from '@vben/common-ui';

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
  Tooltip,
} from 'ant-design-vue';

import {
  financialReportDetail,
  financialReportDownload,
  financialReportList,
  financialReportRemove,
} from '#/api/business/financial-report';
import { downloadByData } from '#/utils/file/download';

const loading = ref(false);
const detailLoading = ref(false);
const downloadLoading = ref<'md' | 'pdf'>();
const rows = ref<FinancialReportResult[]>([]);
const total = ref(0);
const reportVisible = ref(false);
const selected = ref<FinancialReportResult>();
const reportContent = ref('');
const query = reactive({
  pageNum: 1,
  pageSize: 10,
  companyName: '',
  reportPeriod: '',
});

const reportTitle = computed(() => {
  if (!selected.value) return '财报分析报告';
  return `${selected.value.companyName} ${selected.value.reportPeriod} 财报分析报告`;
});

async function load() {
  loading.value = true;
  try {
    const result = await financialReportList(query);
    rows.value = result.rows || [];
    total.value = result.total || 0;
  } finally {
    loading.value = false;
  }
}

function search() {
  query.pageNum = 1;
  load();
}

function reset() {
  query.companyName = '';
  query.reportPeriod = '';
  query.pageNum = 1;
  load();
}

async function viewReport(record: FinancialReportResult) {
  reportVisible.value = true;
  detailLoading.value = true;
  selected.value = { ...record, reportContent: '' };
  reportContent.value = '';
  try {
    selected.value = await financialReportDetail(record.id);
    reportContent.value = selected.value.reportContent || '';
  } catch (error) {
    reportVisible.value = false;
    throw error;
  } finally {
    detailLoading.value = false;
  }
}

async function removeReport(id: number | string) {
  await financialReportRemove(id);
  message.success('删除成功');
  if (rows.value.length === 1 && query.pageNum > 1) query.pageNum -= 1;
  await load();
}

async function downloadReport(format: 'md' | 'pdf') {
  if (!selected.value) return;
  downloadLoading.value = format;
  try {
    const blob = await financialReportDownload(selected.value.id, format);
    const fileName = `${safeFileName(selected.value.companyName)}-${safeFileName(selected.value.reportPeriod)}-财报分析报告.${format}`;
    downloadByData(
      blob,
      fileName,
      format === 'pdf' ? 'application/pdf' : 'text/markdown;charset=utf-8',
    );
  } finally {
    downloadLoading.value = undefined;
  }
}

function safeFileName(value: string) {
  return (value || '财报分析').replaceAll(/[\\/:*?"<>|]/g, '_');
}

function ratingColor(rating: string) {
  if (rating.includes('专项尽调') || rating.includes('A')) return 'success';
  if (rating.includes('暂缓') || rating.includes('D')) return 'error';
  if (rating.includes('观察') || rating.includes('条件')) return 'warning';
  return 'blue';
}

onMounted(load);
</script>

<template>
  <Page auto-content-height>
    <Card title="财报分析结果管理">
      <Form layout="inline" class="mb-4">
        <Form.Item label="企业名称">
          <Input
            v-model:value="query.companyName"
            allow-clear
            placeholder="请输入企业名称"
            @press-enter="search"
          />
        </Form.Item>
        <Form.Item label="报告期">
          <Input
            v-model:value="query.reportPeriod"
            allow-clear
            placeholder="如 2025年年度"
            @press-enter="search"
          />
        </Form.Item>
        <Form.Item>
          <Space>
            <Button type="primary" @click="search">查询</Button>
            <Button @click="reset">重置</Button>
          </Space>
        </Form.Item>
      </Form>

      <Table
        :data-source="rows"
        :loading="loading"
        row-key="id"
        :scroll="{ x: 2100 }"
        :pagination="{
          current: query.pageNum,
          pageSize: query.pageSize,
          total,
          showSizeChanger: true,
          showTotal: (value: number) => `共 ${value} 条`,
          onChange: (page: number, pageSize: number) => {
            query.pageNum = page;
            query.pageSize = pageSize;
            load();
          },
        }"
      >
        <Table.Column title="企业名称" data-index="companyName" fixed="left" width="180" />
        <Table.Column title="报告期" data-index="reportPeriod" width="130" />
        <Table.Column title="Token 消耗量" data-index="totalTokens" width="130">
          <template #default="{ text }">{{ text ?? '-' }}</template>
        </Table.Column>
        <Table.Column title="耗时" data-index="durationMs" width="110">
          <template #default="{ text }">{{ text == null ? '-' : `${(text / 1000).toFixed(1)} 秒` }}</template>
        </Table.Column>
        <Table.Column title="营收同比增速" data-index="revenueGrowth" width="140" />
        <Table.Column title="扣非净利润增速" data-index="adjustedNetProfitGrowth" width="150" />
        <Table.Column title="加权 ROE" data-index="weightedRoe" width="120" />
        <Table.Column title="资产负债率" data-index="debtAssetRatio" width="130" />
        <Table.Column title="经营现金流净额" data-index="operatingCashFlow" width="150" />
        <Table.Column
          title="存货 + 应收周转天数"
          data-index="inventoryReceivableTurnoverDays"
          width="210"
        />
        <Table.Column title="核心风险标签" data-index="coreRiskTags" width="260">
          <template #default="{ text }">
            <Tooltip :title="text">
              <span class="line-clamp-2">{{ text }}</span>
            </Tooltip>
          </template>
        </Table.Column>
        <Table.Column title="尽调综合评级" data-index="dueDiligenceRating" width="150">
          <template #default="{ text }">
            <Tag :color="ratingColor(text)">{{ text }}</Tag>
          </template>
        </Table.Column>
        <Table.Column title="分析时间" data-index="createTime" width="180" />
        <Table.Column title="操作" fixed="right" width="190">
          <template #default="{ record }">
            <Space>
              <Button
                v-access:code="['business:financial-report:query']"
                type="link"
                @click="viewReport(record)"
              >
                查看报告
              </Button>
              <Popconfirm
                title="确认删除该财报分析记录？"
                @confirm="removeReport(record.id)"
              >
                <Button
                  v-access:code="['business:financial-report:remove']"
                  type="link"
                  danger
                >
                  删除
                </Button>
              </Popconfirm>
            </Space>
          </template>
        </Table.Column>
      </Table>
    </Card>

    <Modal
      v-model:open="reportVisible"
      :title="reportTitle"
      :width="1000"
      :footer="null"
      :destroy-on-close="true"
    >
      <div class="report-meta">
        <span>分析模型：{{ selected?.modelName || '未记录' }}</span>
        <span>分析时间：{{ selected?.createTime || '-' }}</span>
      </div>
      <div v-if="detailLoading" class="report-loading">正在加载分析报告...</div>
      <MarkdownPreviewer
        v-else
        :key="selected?.id"
        v-model:value="reportContent"
        :height="600"
      />
      <div class="report-actions">
        <Space>
          <Button
            v-access:code="['business:financial-report:download']"
            :loading="downloadLoading === 'pdf'"
            type="primary"
            @click="downloadReport('pdf')"
          >
            下载 PDF 报告
          </Button>
          <Button
            v-access:code="['business:financial-report:download']"
            :loading="downloadLoading === 'md'"
            @click="downloadReport('md')"
          >
            下载 MD 报告
          </Button>
        </Space>
      </div>
    </Modal>
  </Page>
</template>

<style scoped>
.line-clamp-2 {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.report-meta {
  display: flex;
  gap: 24px;
  padding: 0 0 12px;
  color: rgb(0 0 0 / 45%);
}

.report-loading {
  display: flex;
  min-height: 300px;
  align-items: center;
  justify-content: center;
  color: rgb(0 0 0 / 45%);
}

.report-actions {
  display: flex;
  justify-content: flex-end;
  padding-top: 16px;
}
</style>
