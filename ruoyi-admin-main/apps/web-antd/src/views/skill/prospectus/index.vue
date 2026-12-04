<script setup lang="ts">
import type { VxeGridProps } from '#/adapter/vxe-table';

import { computed, ref } from 'vue';

import { Page } from '@vben/common-ui';
import { Alert, Button, Form, Input, message, Modal, Select, Space, Tag, Tooltip } from 'ant-design-vue';

import { useVbenVxeGrid } from '#/adapter/vxe-table';
import { requestClient } from '#/api/request';
import { downloadByData } from '#/utils/file/download';

import backfillDimension from './dimensions/backfill/dimension.json';
import fullDimension from './dimensions/full/dimension.json';
import noticeDimension from './dimensions/notice/dimension.json';
import coreDimension from './dimensions/ppn-prospectus-writing/dimension.json';
import renewalDimension from './dimensions/renewal/dimension.json';
import riskDimension from './dimensions/risk/dimension.json';

interface Dimension extends Record<string, unknown> {
  skill_name: string;
  order: number;
  title: string;
  purpose: string;
  page_keywords: string[];
}

interface Version {
  version: number;
  content: string;
  note: string;
  updatedAt: string;
  dimension?: Dimension | null;
}

interface SkillRow {
  packageUrl?: string;
  code: string;
  name: string;
  order: number;
  purpose: string;
  dimension: Dimension;
  version: Version;
  versionNote?: string;
}

const skillDefinitions: { dimension: Dimension; versionNote?: string }[] = [
  { dimension: coreDimension },
  { dimension: noticeDimension, versionNote: '重要提示sikll' },
  { dimension: riskDimension, versionNote: '第二章skill' },
  { dimension: fullDimension, versionNote: '全量替换skill' },
  { dimension: backfillDimension, versionNote: '募集说明书重点字段回填' },
  { dimension: renewalDimension, versionNote: '2025续发募集说明书全文更新' },
];

const importedDimensions = import.meta.glob<Dimension>('./imported/*/dimension.json', { eager: true, import: 'default' });
const importedInstructions = import.meta.glob<string>('./imported/*/SKILL.md', { eager: true, import: 'default', query: '?raw' });
const importedPackages = import.meta.glob<string>('./imported/*/skill.zip', { eager: true, import: 'default', query: '?url' });

const importedRows: SkillRow[] = Object.values(importedDimensions).map((dimension) => {
  const folder = './imported/' + dimension.skill_name;
  return {
    code: dimension.skill_name, name: dimension.title, order: dimension.order,
    purpose: dimension.purpose, dimension, versionNote: '专项导入',
    packageUrl: importedPackages[folder + '/skill.zip'],
    version: { version: 1, content: importedInstructions[folder + '/SKILL.md'], note: '导入版本', updatedAt: '' },
  };
});

const path = '/skill/prospectus';
const versions = ref<Version[]>([]);
const activeSkill = ref<SkillRow>();
const editorVisible = ref(false);
const editing = ref(false);
const selected = ref<number>();
const content = ref('');
const note = ref('');
const configuration = ref('');
const originalConfiguration = ref('');
const skillName = ref('');
const purpose = ref('');
const keywords = ref('');
const busy = ref(false);
const current = computed(() => versions.value[0]);
const historical = computed(() => selected.value !== current.value?.version);
const readOnly = computed(() => !editing.value || historical.value || busy.value);
const choices = computed(() => versions.value.map((item) => ({
  value: item.version,
  label: 'V' + item.version + (item.note ? ' · ' + item.note : ''),
})));

async function fetchRows(): Promise<SkillRow[]> {
  versions.value = await requestClient.get<Version[]>(path + '/versions');
  const registered: SkillRow[] = skillDefinitions.flatMap((skill) => {
    const version = skill.versionNote
      ? versions.value.find((item) => item.note === skill.versionNote)
      : current.value;
    if (!version) return [];
    const dimension = skill.versionNote ? skill.dimension : version.dimension ?? skill.dimension;
    return [{
      code: dimension.skill_name,
      name: dimension.title,
      order: dimension.order,
      purpose: dimension.purpose,
      dimension,
      version,
      versionNote: skill.versionNote,
    }];
  });
  return [...registered, ...importedRows].sort((left, right) => left.order - right.order);
}

const gridOptions: VxeGridProps<SkillRow> = {
  columns: [
    { field: 'order', slots: { default: 'order' }, title: '排序', width: 80 },
    { field: 'versionNote', slots: { default: 'type' }, title: '类型', width: 90 },
    { field: 'name', title: 'Skill 名称', minWidth: 225 },
    { field: 'code', slots: { default: 'code' }, title: 'Skill 编码', minWidth: 220 },
    { field: 'purpose', slots: { default: 'purpose' }, title: '撰写目标', minWidth: 290 },
    { field: 'action', fixed: 'right', slots: { default: 'action' }, title: '操作', width: 155 },
  ],
  height: 'auto',
  id: 'prospectus-skill-index',
  pagerConfig: { enabled: false },
  proxyConfig: { ajax: { query: fetchRows } },
  rowConfig: { keyField: 'code' },
  showOverflow: false,
};

const [BasicTable, tableApi] = useVbenVxeGrid({ gridOptions });

function parseDimension(text: string): Record<string, unknown> | undefined {
  try {
    const value = JSON.parse(text);
    return value && typeof value === 'object' && !Array.isArray(value) ? value : undefined;
  } catch {
    return undefined;
  }
}

function updateConfiguration(value: string) {
  configuration.value = value;
  const dimension = parseDimension(value);
  if (!dimension) return;
  skillName.value = typeof dimension.title === 'string' ? dimension.title : '';
  purpose.value = typeof dimension.purpose === 'string' ? dimension.purpose : '';
  keywords.value = Array.isArray(dimension.page_keywords)
    ? dimension.page_keywords.filter((keyword) => typeof keyword === 'string').join('\n')
    : '';
}

function updateMetadata(field: 'page_keywords' | 'purpose' | 'title', value: string) {
  const dimension = parseDimension(configuration.value);
  if (!dimension) return;
  dimension[field] = field === 'page_keywords' ? value.split(/\r?\n/) : value;
  updateConfiguration(JSON.stringify(dimension, null, 2));
}

function choose(version: number) {
  selected.value = version;
  const entry = activeSkill.value?.packageUrl ? activeSkill.value.version : versions.value.find((item) => item.version === version);
  content.value = entry?.content ?? '';
  const dimension = activeSkill.value?.versionNote
    ? activeSkill.value.dimension
    : entry?.dimension ?? coreDimension;
  originalConfiguration.value = JSON.stringify(dimension, null, 2);
  updateConfiguration(originalConfiguration.value);
  note.value = '';
}

function openSkill(row: SkillRow, edit = false) {
  activeSkill.value = row;
  editing.value = edit;
  choose(row.version.version);
  editorVisible.value = true;
}

async function persist(rollback = false) {
  if (!current.value || selected.value == null) return;
  const dimension = parseDimension(configuration.value);
  if (!rollback) {
    if (!dimension || !Array.isArray(dimension.page_keywords)) {
      message.error('请输入有效的 dimension.json，并填写证据页关键词数组');
      return;
    }
    dimension.page_keywords = dimension.page_keywords.map((value) =>
      typeof value === 'string' ? value.trim() : value,
    ).filter((value) => value !== '');
  }
  busy.value = true;
  try {
    if (rollback) {
      await requestClient.post(path + '/versions/' + selected.value + '/rollback', {}, {
        params: { currentVersion: current.value.version },
      });
    } else {
      await requestClient.put(path, { version: current.value.version, content: content.value, note: note.value, dimension });
    }
    await tableApi.query();
    if (current.value) choose(current.value.version);
    message.success('新版本已生效');
  } finally {
    busy.value = false;
  }
}

function restore() {
  Modal.confirm({
    title: '以此历史版本创建新版本？',
    okText: '确认回退',
    cancelText: '取消',
    onOk: () => persist(true),
  });
}

function download(filename: 'SKILL.md' | 'dimension.json') {
  const value = filename === 'SKILL.md' ? content.value : configuration.value;
  const file = new Blob([value], { type: 'text/plain;charset=utf-8' });
  downloadByData(file, filename);
}
</script>

<template>
  <Page auto-content-height>
    <BasicTable table-title="投行撰写 Skill 列表">
      <template #toolbar-tools>
        <Button @click="tableApi.query()">刷新</Button>
      </template>

      <template #order="{ row }">
        <Tag color="blue">{{ row.order }}</Tag>
      </template>
      <template #type="{ row }">
        <Tag :color="row.versionNote ? 'default' : 'gold'">
          {{ row.versionNote ? '专项' : '核心' }}
        </Tag>
      </template>
      <template #code="{ row }">
        <span class="font-mono text-xs">{{ row.code }}</span>
      </template>
      <template #purpose="{ row }">
        <Tooltip :title="row.purpose">
          <span class="line-clamp-2">{{ row.purpose }}</span>
        </Tooltip>
      </template>
      <template #action="{ row }">
        <Space>
          <Button type="link" @click="openSkill(row)">查看</Button>
          <Button v-if="!row.versionNote" type="link" @click="openSkill(row, true)">修改</Button>
        </Space>
      </template>
    </BasicTable>

    <Modal
      v-model:open="editorVisible"
      :closable="!busy"
      :footer="null"
      :mask-closable="!busy"
      :title="(editing ? '修改 ' : '查看 ') + (activeSkill?.name ?? '')"
      width="min(1100px, 95vw)"
    >
      <div v-if="activeSkill && current" class="max-h-[72vh] overflow-y-auto px-1">
        <div class="mb-4 flex flex-wrap items-center justify-between gap-3">
          <Space wrap>
            <label for="prospectus-skill-version">版本</label>
            <Select
              v-if="!activeSkill.versionNote"
              id="prospectus-skill-version"
              :value="selected"
              :options="choices"
              :disabled="busy"
              style="min-width: 220px"
              @change="(value) => choose(Number(value))"
            />
            <Tag v-else>V{{ selected }}</Tag>
          </Space>
          <Space wrap>
            <Button v-if="activeSkill.packageUrl" :href="activeSkill.packageUrl" :download="activeSkill.code + '.zip'">下载完整 Skill 包</Button>
            <Button :disabled="busy" @click="download('SKILL.md')">下载 SKILL.md</Button>
            <Button :disabled="busy" @click="download('dimension.json')">下载 dimension.json</Button>
            <Button v-if="editing && historical" :loading="busy" @click="restore">回退到此版本</Button>
            <Button
              v-if="editing && !historical"
              type="primary"
              :loading="busy"
              :disabled="content === current.content && configuration === originalConfiguration"
              @click="persist()"
            >
              保存新版本
            </Button>
          </Space>
        </div>
        <Alert v-if="editing && !historical" class="mb-4" show-icon type="info"
          message="保留「通用取数与来源」及第二、五、六、七章标题。保存后，撰写说明和配置将一同生成新版本。" />
        <Form layout="vertical">
          <div class="grid gap-x-4 sm:grid-cols-3">
            <Form.Item label="Skill 编码" class="sm:col-span-2" required>
              <Input :value="activeSkill.code" disabled />
            </Form.Item>
            <Form.Item label="执行顺序" required>
              <Input :value="activeSkill.order" disabled />
            </Form.Item>
          </div>
          <Form.Item label="Skill 名称" required>
            <Input :value="skillName" :readonly="readOnly"
              @update:value="updateMetadata('title', $event)" />
          </Form.Item>
          <Form.Item label="撰写目标" required>
            <Input.TextArea :value="purpose" :rows="2" :readonly="readOnly"
              @update:value="updateMetadata('purpose', $event)" />
          </Form.Item>
          <Form.Item label="证据页关键词" required>
            <Input.TextArea :value="keywords" :rows="3" :readonly="readOnly"
              placeholder="每行一个关键词" @update:value="updateMetadata('page_keywords', $event)" />
          </Form.Item>
          <Form.Item label="Skill 执行说明（SKILL.md）" required>
            <Input.TextArea v-model:value="content" aria-label="Skill 执行说明（SKILL.md）"
              :rows="12" :readonly="readOnly" :maxlength="24000" />
          </Form.Item>
          <Form.Item label="完整结构化配置（dimension.json）" required>
            <Input.TextArea :value="configuration" aria-label="完整结构化配置（dimension.json）"
              :rows="14" :readonly="readOnly" class="font-mono"
              @update:value="updateConfiguration" />
          </Form.Item>
          <Form.Item v-if="editing && !historical" label="变更说明">
            <Input v-model:value="note" :maxlength="200" :disabled="busy" />
          </Form.Item>
        </Form>
      </div>
    </Modal>
  </Page>
</template>
