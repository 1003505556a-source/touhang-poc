<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';

import { Page } from '@vben/common-ui';
import { Button, Input, message, Modal, Table } from 'ant-design-vue';

import { requestClient } from '#/api/request';

interface ChapterSkill {
  chapter: string;
  code: string;
  content: string;
  title: string;
  version: number;
}

const path = '/skill/prospectus/chapters';
const skills = ref<ChapterSkill[]>([]);
const active = ref<ChapterSkill>();
const content = ref('');
const visible = ref(false);
const loading = ref(false);
const saving = ref(false);
const canSave = computed(() => !!content.value.trim() && content.value !== active.value?.content);
const columns = [
  { title: '章节 Skill', dataIndex: 'title' },
  { title: '编码', dataIndex: 'code' },
  { title: '生效版本', key: 'version', width: 115 },
  { title: '操作', key: 'action', width: 100 },
];

async function refresh() {
  loading.value = true;
  try {
    skills.value = await requestClient.get<ChapterSkill[]>(path);
  } finally {
    loading.value = false;
  }
}

function edit(skill: ChapterSkill) {
  active.value = skill;
  content.value = skill.content;
  visible.value = true;
}

async function save() {
  const skill = active.value;
  if (!skill || !canSave.value || saving.value) return;
  saving.value = true;
  try {
    const updated = await requestClient.put<ChapterSkill>(
      path + '/' + encodeURIComponent(skill.chapter),
      { version: skill.version, content: content.value },
    );
    skills.value = skills.value.map((item) => item.chapter === updated.chapter ? updated : item);
    visible.value = false;
    message.success('新版本已生效');
  } finally {
    saving.value = false;
  }
}

onMounted(() => void refresh());
</script>

<template>
  <Page auto-content-height>
    <Table :columns="columns" :data-source="skills" :loading="loading" :pagination="false" row-key="chapter">
      <template #title>
        <div class="flex items-center justify-between">
          <h2>投行章节 Skill</h2>
          <Button :loading="loading" @click="refresh">刷新</Button>
        </div>
      </template>
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'version'">V{{ record.version }}</template>
        <Button v-else-if="column.key === 'action'" type="link" @click="edit(record as ChapterSkill)">修改</Button>
      </template>
    </Table>

    <Modal
      v-model:open="visible"
      :title="active?.title"
      ok-text="保存新版本"
      cancel-text="取消"
      :confirm-loading="saving"
      :ok-button-props="{ disabled: !canSave }"
      :mask-closable="!saving"
      :closable="!saving"
      width="min(1050px, 95vw)"
      @ok="save"
    >
      <p class="mb-3">生效版本 V{{ active?.version }}。新发起的撰写任务使用保存后的规则。</p>
      <Input.TextArea
        v-model:value="content"
        aria-label="Skill Markdown"
        class="font-mono"
        :disabled="saving"
        :rows="21"
      />
    </Modal>
  </Page>
</template>
