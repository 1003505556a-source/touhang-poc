<script setup lang="ts">
import type {
  Block,
  Chapter,
  Detail,
  Id,
  Material,
  ModelOption,
  Project,
  ProjectInput,
  ProspectusSkillChoice,
} from '#/api/business/prospectus';

import { computed, onMounted, onUnmounted, reactive, ref } from 'vue';
import { Page } from '@vben/common-ui';
import {
  Alert, Button, CheckboxGroup, Empty, Form, Input, message, Modal, Progress, Select,
  Space, Spin, TabPane, Tabs, Tag,
} from 'ant-design-vue';
import {
  prospectusArchive, prospectusCreate, prospectusDetail, prospectusDownloadMaterial,
  prospectusHistory, prospectusHistoricalDraft,
  prospectusEdit, prospectusExport, prospectusFinancialData, prospectusGenerate, prospectusModel,
  prospectusModels, prospectusProjects, prospectusRetry, prospectusReview, prospectusReviewAll, prospectusSkills, prospectusUpload,
} from '#/api/business/prospectus';
import { downloadByData } from '#/utils/file/download';

const projects = ref<Project[]>([]);
const models = ref<ModelOption[]>([]);
const detail = ref<Detail>();
const chapterId = ref('');
const editor = ref<Chapter>();
const editorRevision = ref(0);
const dirty = ref(false);
const tab = ref('materials');
const loading = ref(false);
const busy = ref(false);
const showCreate = ref(false);
const rewriteOpen = ref(false);
const rewriteIds = ref<string[]>([]);
const skills = ref<ProspectusSkillChoice[]>([]);
const selectedSkill = ref('default');
const chapterOptions = [
  { value: '二', label: '第二章 · 发行人相关风险' },
  { value: '五', label: '第五章 · 发行人主营业务' },
  { value: '六', label: '第六章 · 发行人主要财务状况' },
  { value: '七', label: '第七章 · 直接债务融资工具发行及偿还' },
];
const selectedChapters = ref<string[]>([]);
const hasDefaultDraft = computed(() =>
  detail.value?.project.hasDraft && detail.value.chapters.some((chapter) => !chapter.id.startsWith('skill-')));
const skillOptions = computed(() => !hasTemplate.value
  ? [{ label: '按本期底稿首次撰写', value: 'materials' }]
  : skills.value.map((skill) => ({
  label: `${skill.id === 'default' ? '投行撰写 · 四处重点' : skill.name}（v${skill.version}）`,
  value: skill.id,
})));
const form = reactive<Partial<ProjectInput>>({ name: '', period: '' });
const templateUpload = ref<HTMLInputElement>();
const sourceUpload = ref<HTMLInputElement>();
let timer: ReturnType<typeof setTimeout> | undefined;
let destroyed = false;

const running = computed(() => detail.value?.job.state === 'RUNNING');
const hasTemplate = computed(() => detail.value?.materials.some((item) => item.kind === 'TEMPLATE'));
const ready = computed(() => {
  const current = detail.value;
  if (!current || !current.materials.every((item) => item.state === 'READY')
    || !current.materials.some((item) => item.kind === 'SOURCE')) return false;
  return hasTemplate.value
    ? current.chapters.length > 0
    : current.materials.some((item) => item.kind === 'SOURCE');
});
const reviewedCount = computed(() => detail.value?.chapters.filter((item) => item.reviewed).length || 0);
const activeModel = computed(() => models.value.find((model) => String(model.id) === String(detail.value?.project.modelId)));
const modelChoices = computed(() => models.value.map((item) => ({
  value: item.id,
  label: item.name + (item.configured ? '' : '（待配置）'),
})));
const rewriteChoices = computed(() => detail.value?.chapters.filter((chapter) => !chapter.id.startsWith('skill-'))
  .filter((item) => /^第\s*[二五六七2567]\s*章/.test(item.title))
  .map((item) => ({ value: item.id, label: item.title })) || []);
const materialStates: Record<string, { label: string; color: string }> = {
  PENDING: { label: '等待解析', color: 'default' },
  PARSING: { label: '正在解析', color: 'processing' },
  READY: { label: '已解析', color: 'success' },
  FAILED: { label: '解析失败', color: 'error' },
};

function errorText(error: unknown) {
  return error instanceof Error ? error.message : '操作失败，请重试';
}

async function run(action: () => Promise<void>) {
  busy.value = true;
  try {
    await action();
  } catch (error) {
    message.error(errorText(error));
  } finally {
    busy.value = false;
  }
}

async function loadLists() {
  loading.value = true;
  try {
    [projects.value, models.value] = await Promise.all([prospectusProjects(), prospectusModels()]);
  } catch (error) {
    message.error(errorText(error));
  } finally {
    loading.value = false;
  }
}

function resetEditor() {
  const chapter = detail.value?.chapters.find((item) => item.id === chapterId.value)
    ?? detail.value?.chapters[0];
  chapterId.value = chapter?.id || '';
  editor.value = chapter ? JSON.parse(JSON.stringify(chapter)) as Chapter : undefined;
  editorRevision.value = detail.value?.revision || 0;
  dirty.value = false;
}

function planPoll() {
  clearTimeout(timer);
  if (!detail.value || destroyed) return;
  const needsRefresh = running.value || detail.value.materials.some((item) =>
    item.state === 'PENDING' || item.state === 'PARSING');
  if (needsRefresh) timer = setTimeout(() => {
    refresh().catch(() => {
      timer = setTimeout(() => { refresh().catch(() => undefined); }, 4000);
    });
  }, 2400);
}

async function refresh() {
  const id = detail.value?.project.id;
  if (id == null) return;
  const wasRunning = running.value;
  const next = await prospectusDetail(id);
  if (detail.value?.project.id !== id || destroyed) return;
  const changed = next.revision !== detail.value.revision || next.chapters.length !== detail.value.chapters.length;
  detail.value = next;
  if (changed && !dirty.value) resetEditor();
  if (wasRunning && next.job.state === 'READY') tab.value = 'draft';
  planPoll();
}

async function refreshStatus() {
  await run(async () => {
    models.value = await prospectusModels();
    await refresh();
  });
}

function discardCheck(action: () => void) {
  if (!dirty.value) {
    action();
    return;
  }
  Modal.confirm({
    title: '放弃本章未保存的修改？',
    okText: '放弃修改',
    cancelText: '继续编辑',
    onOk: action,
  });
}

function openProject(id: Id) {
  discardCheck(() => {
    void run(async () => {
      clearTimeout(timer);
      const next = await prospectusDetail(id);
      detail.value = next;
      chapterId.value = '';
      tab.value = next.project.hasDraft ? 'draft' : 'materials';
      resetEditor();
      planPoll();
    });
  });
}

function closeProject() {
  discardCheck(() => {
    clearTimeout(timer);
    detail.value = undefined;
    editor.value = undefined;
    dirty.value = false;
    void loadLists();
  });
}

function jumpToHeading(id: string) {
  document.getElementById('prospectus-block-' + id)?.scrollIntoView({ block: 'start' });
}

function chooseChapter(chapter: Chapter) {
  if (chapterId.value === chapter.id) return;
  discardCheck(() => {
    chapterId.value = chapter.id;
    resetEditor();
  });
}

async function create() {
  if (!form.name?.trim() || !form.period?.trim() || form.modelId == null) {
    message.warning('请填写项目名称、报告期和撰写模型');
    return;
  }
  await run(async () => {
    const id = await prospectusCreate({ name: form.name!.trim(), period: form.period!.trim(), modelId: form.modelId! });
    showCreate.value = false;
    form.name = '';
    form.period = '';
    form.modelId = undefined;
    const next = await prospectusDetail(id);
    detail.value = next;
    tab.value = 'materials';
    resetEditor();
  });
}

async function setModel(value: Id) {
  const id = detail.value?.project.id;
  if (id == null || value === detail.value?.project.modelId) return;
  await run(async () => {
    await prospectusModel(id, value);
    await refresh();
    message.success('撰写模型已更新');
  });
}

async function upload(event: Event, kind: Material['kind']) {
  const input = event.target as HTMLInputElement;
  const files = Array.from(input.files || []);
  input.value = '';
  const id = detail.value?.project.id;
  if (id == null || !files.length) return;
  await run(async () => {
    try {
      for (const file of files) await prospectusUpload(id, kind, file);
      message.success('已上传，正在解析材料');
    } finally {
      await refresh();
    }
  });
}

function removeMaterial(item: Material) {
  const id = detail.value?.project.id;
  if (id == null) return;
  Modal.confirm({
    title: '从本期材料中移除？',
    content: item.name,
    okText: '移除',
    cancelText: '取消',
    onOk: () => run(async () => {
      await prospectusArchive(id, item.id);
      await refresh();
    }),
  });
}

async function retryMaterial(item: Material) {
  const id = detail.value?.project.id;
  if (id == null) return;
  await run(async () => {
    await prospectusRetry(id, item.id);
    await refresh();
  });
}

async function downloadMaterial(item: Material) {
  const id = detail.value?.project.id;
  if (id == null) return;
  await run(async () => {
    downloadByData(await prospectusDownloadMaterial(id, item.id), item.name);
  });
}

async function askGenerate() {
  if (dirty.value) {
    message.warning('请先保存本章修改');
    return;
  }
  if (!hasTemplate.value) {
    selectedSkill.value = 'materials';
    selectedChapters.value = chapterOptions.map((item) => item.value);
    rewriteOpen.value = true;
    return;
  }
  await run(async () => {
    skills.value = await prospectusSkills();
    selectedSkill.value = skills.value.find((item) => item.id === 'latest')?.id
      ?? skills.value.find((item) => item.id === 'renewal')?.id
      ?? 'default';
    selectedChapters.value = chapterOptions.map((item) => item.value);
    rewriteIds.value = rewriteChoices.value.some((item) => item.value === chapterId.value) ? [chapterId.value] : [];
    rewriteOpen.value = true;
  });
}

async function startGeneration(chapters: string[], resume = false) {
  const id = detail.value?.project.id;
  if (id == null) return;
  const skillId = resume ? undefined : selectedSkill.value;
  const useDefault = skillId === 'default';
  const selectByNumber = skillId === 'latest' || skillId === 'materials';
  if (selectByNumber && !selectedChapters.value.length) {
    message.warning('请选择至少一个撰写章节');
    return;
  }
  if (useDefault && hasDefaultDraft.value && !chapters.length) {
    message.warning('请选择至少一个要重写的章节');
    return;
  }
  await run(async () => {
    const target = selectByNumber ? selectedChapters.value : useDefault && hasDefaultDraft.value ? chapters : [];
    await prospectusGenerate(id, target, resume, skillId);
    rewriteOpen.value = false;
    await refresh();
    message.success(resume ? '已继续撰写剩余章节' : '已提交撰写任务');
  });
}

async function downloadFinancialData() {
  const project = detail.value?.project;
  if (!project) return;
  await run(async () => {
    const data = await prospectusFinancialData(project.id);
    const json = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json;charset=utf-8' });
    downloadByData(json, `${project.id}-财务底稿取数.json`);
  });
}

async function save() {
  const id = detail.value?.project.id;
  const chapter = editor.value;
  if (id == null || !chapter) return;
  await run(async () => {
    await prospectusEdit(id, chapter.id, editorRevision.value, chapter.blocks);
    dirty.value = false;
    await refresh();
    resetEditor();
    message.success('章节已保存');
  });
}

async function review() {
  const id = detail.value?.project.id;
  const chapter = editor.value;
  if (id == null || !chapter) return;
  const reviewed = !chapter.reviewed;
  const action = () => run(async () => {
    await prospectusReview(id, chapter.id, editorRevision.value, reviewed);
    await refresh();
    resetEditor();
    message.success(reviewed ? '本章已审核' : '已撤销本章审核');
  });
  if (reviewed) {
    Modal.confirm({
      title: '确认本章审核通过？',
      content: '请确认你已核对本章正文、表格及缺资料标记。',
      okText: '确认审核',
      cancelText: '取消',
      onOk: action,
    });
  } else {
    await action();
  }
}

async function reviewAll() {
  const current = detail.value;
  if (!current || running.value || busy.value || dirty.value) return;
  await run(async () => {
    const count = await prospectusReviewAll(current.project.id, current.revision);
    await refresh();
    resetEditor();
    message.success(`已审核 ${count} 个章节`);
  });
}

function addRow(block: Block) {
  const rows = block.rows;
  if (!rows?.length) return;
  const columns = Math.max(...rows.map((row) => row.length));
  rows.push(Array.from({ length: columns }, () => ''));
  dirty.value = true;
}

function deleteRow(block: Block, index: number) {
  if (!block.rows || index === 0 || block.rows.length < 2) return;
  block.rows.splice(index, 1);
  dirty.value = true;
}

const historyOpen = ref(false);
const historyVersions = ref<Awaited<ReturnType<typeof prospectusHistory>>>([]);
const historyPreview = ref<Awaited<ReturnType<typeof prospectusHistoricalDraft>>>();

async function openHistory() {
  const id = detail.value?.project.id;
  if (!id) return;
  await run(async () => {
    historyVersions.value = await prospectusHistory(id);
    historyPreview.value = undefined;
    historyOpen.value = true;
  });
}

async function viewHistory(revision: number) {
  const id = detail.value?.project.id;
  if (!id) return;
  await run(async () => {
    historyPreview.value = await prospectusHistoricalDraft(id, revision);
  });
}

async function exportWord(version?: number) {
  const project = detail.value?.project;
  if (!project) return;
  await run(async () => {
    const file = await prospectusExport(project.id, version);
    downloadByData(file, (project.name + '-' + project.period + (version === undefined ? '' : '-版本' + version) + '-募集说明书.docx').replace(/[\\/:*?"<>|]/g, '_'));
  });
}

onMounted(loadLists);
onUnmounted(() => {
  destroyed = true;
  clearTimeout(timer);
});
</script>

<template>
  <Page auto-content-height>
    <main class="prospectus">
      <header class="intro">
        <div>
          <p class="context">业务管理</p>
          <h1>投行募集智能撰写</h1>
          <p class="summary">上传本期材料后撰写募集说明书，支持按章节编辑、审核和导出。</p>
        </div>
        <Button v-if="!detail" type="primary" @click="showCreate = true">新建撰写项目</Button>
        <Space v-else wrap>
          <Button v-if="detail.project.hasDraft" :disabled="busy" @click="openHistory">历史稿件</Button>
          <Button :disabled="busy" @click="closeProject">返回项目列表</Button>
          <Button v-if="detail.project.hasDraft"
            :loading="busy" :disabled="dirty" @click="exportWord()">导出 Word</Button>
          <Button type="primary" :disabled="!ready || running || !activeModel?.configured"
            :loading="busy || running" @click="askGenerate">
            {{ hasTemplate ? '选择 Skill 并生成' : '用本期材料生成' }}
          </Button>
        </Space>
      </header>

      <Modal v-model:open="historyOpen" title="历史稿件" :footer="null" width="850px">
        <p v-if="!historyVersions.length">暂无历史稿件</p>
        <p v-for="version in historyVersions" :key="version.revision">
          <Space wrap>
            <span>版本 {{ version.revision }}</span>
            <span>{{ version.createdAt.replace('T', ' ') }}</span>
            <span>{{ version.elapsedMs == null ? '时长未记录' : (version.elapsedMs / 1000).toFixed(1) + ' 秒' }}</span>
            <Button size="small" :disabled="busy" @click="viewHistory(version.revision)">查看</Button>
            <Button size="small" :disabled="busy" @click="exportWord(version.revision)">下载 Word</Button>
          </Space>
        </p>
        <div v-if="historyPreview" style="max-height: 50vh; overflow: auto">
          <h3>版本 {{ historyPreview.version.revision }}预览</h3>
          <section v-for="chapter in historyPreview.chapters" :key="chapter.id">
            <h4>{{ chapter.title }}</h4>
            <div v-for="block in chapter.blocks" :key="block.id">
              <table v-if="block.rows?.length">
                <tbody>
                  <tr v-for="(row, rowIndex) in block.rows" :key="rowIndex">
                    <td v-for="(cell, cellIndex) in row" :key="cellIndex">{{ cell }}</td>
                  </tr>
                </tbody>
              </table>
              <p v-else style="white-space: pre-wrap">{{ block.text }}</p>
            </div>
          </section>
        </div>
      </Modal>

      <Spin v-if="!detail" :spinning="loading || busy">
        <section class="panel">
          <div class="section-heading"><h2>我的撰写项目</h2><Button type="link" @click="loadLists">刷新</Button></div>
          <Empty v-if="projects.length === 0" description="暂无撰写项目" />
          <div v-else class="project-list">
            <button v-for="item in projects" :key="item.id" class="project-row"
              :disabled="busy" @click="openProject(item.id)">
              <span><strong>{{ item.name }}</strong><small>{{ item.period }}</small></span>
              <Tag :color="item.jobState === 'RUNNING' ? 'processing' : item.hasDraft ? 'blue' : 'default'">
                {{ item.jobState === 'RUNNING' ? '撰写中' : item.hasDraft ? '已有初稿' : '待生成' }}
              </Tag>
              <span class="open">打开项目 →</span>
            </button>
          </div>
        </section>
      </Spin>

      <template v-else>
        <section class="project-strip">
          <div><h2>{{ detail.project.name }}</h2><p>{{ detail.project.period }}</p></div>
          <div class="model-picker">
            <label for="prospectus-model">撰写模型</label>
            <Select id="prospectus-model" :value="detail.project.modelId" :options="modelChoices"
              :disabled="running || busy" @change="(value) => setModel(value as Id)" />
          </div>
        </section>
        <Alert v-if="activeModel && !activeModel.configured" class="status-line" type="warning" show-icon
          message="所选模型尚未配置调用信息。可在现有模型管理完成配置后点击「刷新状态」。" />
        <section v-if="running || detail.job.state === 'FAILED' || detail.job.state === 'READY'" class="job-panel">
          <div v-if="detail.job.state === 'FAILED'">
            <Alert type="error" show-icon :message="detail.job.message" />
            <div v-if="detail.job.canResume" class="job-line">
              <span>已保存 {{ detail.job.progress }} / {{ detail.job.total }} 章</span>
              <Button :loading="busy" @click="startGeneration([], true)">继续生成</Button>
            </div>
          </div>
          <template v-else-if="running">
            <div class="job-line"><strong>{{ detail.job.message }}</strong><span>{{ detail.job.progress }} / {{ detail.job.total }} 章</span></div>
            <Progress :percent="Math.round(100 * detail.job.progress / Math.max(1, detail.job.total))" status="active" />
          </template>
          <div v-else class="job-line">
            <strong>本次撰写完成</strong>
            <span>{{ detail.job.total }} 章 · {{ Math.round(detail.job.elapsedMs / 1000) }} 秒<span v-if="detail.job.tokens"> · {{ detail.job.tokens }} Token</span></span>
          </div>
        </section>
        <section class="panel workspace">
          <Tabs v-model:active-key="tab">
            <template #rightExtra>
              <Button type="link" :disabled="busy" @click="refreshStatus">刷新状态</Button>
            </template>
            <TabPane key="materials" tab="项目材料">
              <div class="section-heading materials-heading">
                <div><h2>项目材料</h2><p>上传本期底稿即可按章撰写。可额外上传上期 DOCX，用于沿用原有排版。</p></div>
                <Space wrap>
                  <Button :disabled="running || busy || hasTemplate" @click="templateUpload?.click()">上传上期说明书（可选）</Button>
                  <Button type="primary" :disabled="running || busy" @click="sourceUpload?.click()">上传本期材料</Button>
                  <Button :disabled="!ready || busy" @click="downloadFinancialData">下载财务取数 JSON</Button>
                </Space>
                <input ref="templateUpload" type="file" accept=".docx" hidden @change="upload($event, 'TEMPLATE')" />
                <input ref="sourceUpload" type="file" accept=".pdf,.doc,.docx,.xls,.xlsx,.txt,.csv" multiple hidden @change="upload($event, 'SOURCE')" />
              </div>
              <Empty v-if="!detail.materials.length" description="请上传本期财报或其他撰写材料" />
              <div v-else class="material-list">
                <div v-for="item in detail.materials" :key="item.id" class="material-row">
                  <div class="filename">
                    <strong>{{ item.name }}</strong>
                    <small>{{ item.kind === 'TEMPLATE' ? '上期说明书模板' : '本期材料' }}<span v-if="item.message"> · {{ item.message }}</span></small>
                  </div>
                  <Tag :color="materialStates[item.state]?.color">{{ materialStates[item.state]?.label || item.state }}</Tag>
                  <Space wrap>
                    <Button type="link" size="small" :disabled="busy" @click="downloadMaterial(item)">查看原件</Button>
                    <Button v-if="item.state === 'FAILED'" type="link" size="small"
                      :disabled="running || busy" @click="retryMaterial(item)">重试</Button>
                    <Button v-if="item.kind !== 'TEMPLATE' || !detail.project.hasDraft" type="link" size="small"
                      :disabled="running || busy" @click="removeMaterial(item)">移除</Button>
                  </Space>
                </div>
              </div>
              <div v-if="detail.chapters.length && !detail.project.hasDraft" class="outline-preview">
                <h3>已识别的重点撰写范围（{{ detail.chapters.length }}／4）</h3>
                <div>{{ detail.chapters.map((item) => item.title).join(' · ') }}</div>
              </div>
            </TabPane>
            <TabPane key="draft" tab="草稿与审核">
              <Empty v-if="!detail.project.hasDraft" description="上传本期材料后，选择章节并开始撰写" />
              <div v-else class="editor-grid">
                <aside aria-label="草稿章节">
                  <div class="editor-nav-head">章节 <span>{{ reviewedCount }} / {{ detail.chapters.length }} 已审核</span></div>
                  <div v-for="item in detail.chapters" :key="item.id">
                    <button class="chapter-button" :aria-current="chapterId === item.id ? 'true' : undefined"
                      @click="chooseChapter(item)">
                      <span>{{ item.title }}</span><i v-if="item.reviewed" aria-label="已审核">✓</i>
                    </button>
                    <template v-if="chapterId === item.id">
                      <button v-for="heading in item.blocks.filter((block) => block.outlineLevel != null)"
                        :key="heading.id" type="button" class="outline-link"
                        :style="{ paddingInlineStart: (16 + (heading.outlineLevel ?? 0) * 12) + 'px' }"
                        @click="jumpToHeading(heading.id)">{{ heading.text }}</button>
                    </template>
                  </div>
                </aside>
                <article v-if="editor" class="chapter">
                  <div class="section-heading chapter-heading">
                    <div>
                      <h2>{{ editor.title }}</h2>
                      <Space size="small">
                        <Tag :color="editor.reviewed ? 'success' : 'default'">{{ editor.reviewed ? '已审核' : '待审核' }}</Tag>
                        <Tag v-if="editor.sourceRevision !== detail.materialRevision" color="orange">材料有更新</Tag>
                        <span v-if="dirty" class="unsaved">有未保存的修改</span>
                      </Space>
                    </div>
                    <Space wrap>
                      <Button :disabled="running || busy || !dirty" @click="save">保存修改</Button>
                      <Button :disabled="running || busy || dirty || reviewedCount === detail.chapters.length"
                        @click="reviewAll">一键审核全部章节</Button>
                      <Button type="primary" :disabled="running || busy || dirty"
                        @click="review">{{ editor.reviewed ? '撤销审核' : '本人审核' }}</Button>
                    </Space>
                  </div>
                  <section v-for="block in editor.blocks" :id="'prospectus-block-' + block.id" :key="block.id" class="draft-block">
                    <h3 v-if="block.kind === 'heading'">{{ block.text }}</h3>
                    <template v-else>
                      <div v-if="block.missing" class="missing">
                        <strong>缺资料，AI 自动拟写，待人工核实</strong><span v-if="block.note">{{ block.note }}</span>
                      </div>
                      <Input.TextArea v-if="block.kind === 'text'" v-model:value="block.text"
                        :auto-size="{ minRows: 3 }" :disabled="running" aria-label="编辑正文"
                        @change="dirty = true" />
                      <template v-else-if="block.rows">
                        <div class="edit-table">
                          <table>
                            <tbody>
                              <tr v-for="(row, rowIndex) in block.rows" :key="rowIndex">
                                <td v-for="(_, column) in row" :key="column">
                                  <textarea v-model="row[column]" :disabled="running"
                                    :aria-label="'第' + (rowIndex + 1) + '行第' + (column + 1) + '列'"
                                    rows="2" @input="dirty = true"></textarea>
                                </td>
                                <td class="row-action">
                                  <button v-if="rowIndex > 0" type="button" :disabled="running"
                                    aria-label="删除此行" @click="deleteRow(block, rowIndex)">×</button>
                                </td>
                              </tr>
                            </tbody>
                          </table>
                        </div>
                        <Button type="link" size="small" :disabled="running" @click="addRow(block)">添加表格行</Button>
                      </template>
                      <details v-if="!editor.id.startsWith('client-') && block.sources.length" class="references">
                        <summary>引用的本期材料</summary>
                        <ul><li v-for="source in block.sources" :key="source">{{ source }}</li></ul>
                      </details>
                    </template>
                  </section>
                </article>
              </div>
            </TabPane>
          </Tabs>
        </section>
      </template>

      <Modal v-model:open="showCreate" title="新建撰写项目" ok-text="创建项目" cancel-text="取消"
        :confirm-loading="busy" @ok="create">
        <Form layout="vertical">
          <Form.Item label="项目或发行人名称" required><Input v-model:value="form.name" :maxlength="140" /></Form.Item>
          <Form.Item label="报告期或发行期" required><Input v-model:value="form.period" :maxlength="80" /></Form.Item>
          <Form.Item label="撰写模型" required><Select v-model:value="form.modelId" :options="modelChoices" /></Form.Item>
        </Form>
      </Modal>
      <Modal v-model:open="rewriteOpen" title="选择撰写 Skill" ok-text="开始撰写" cancel-text="取消"
        :confirm-loading="busy" @ok="startGeneration(rewriteIds)">
        <Select v-model:value="selectedSkill" :options="skillOptions" aria-label="撰写 Skill" class="rewrite-select" />
        <template v-if="selectedSkill === 'default'">
          <p class="rewrite-note">按投行撰写规则处理原有重点范围。</p>
          <Select v-if="hasDefaultDraft" v-model:value="rewriteIds" mode="multiple" :options="rewriteChoices"
            placeholder="选择要重写的章节" class="rewrite-select" />
        </template>
        <template v-else-if="selectedSkill === 'latest' || selectedSkill === 'materials'">
          <p class="rewrite-note">默认四章都写，可取消勾选，只撰写需要的章节。</p>
          <CheckboxGroup v-model:value="selectedChapters" :options="chapterOptions" aria-label="选择撰写章节" />
        </template>
        <p v-else-if="selectedSkill === 'renewal'" class="rewrite-note">
          处理从封面到附录的全文。2025 年发行，财务数据使用 2023、2024 年度，缺少本期依据的内容保留原模板。
        </p>
        <p v-else class="rewrite-note">按所选 Skill 处理指定范围，其他内容沿用现有稿件或原模板。</p>
      </Modal>
    </main>
  </Page>
</template>

<style scoped>
.prospectus { padding: 22px 22px 38px; min-height: 100%; }
.intro, .section-heading, .project-strip, .job-line { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.intro { align-items: end; margin-bottom: 21px; }
.context { margin: 0 0 4px; color: hsl(var(--muted-foreground)); font-size: 12px; }
h1 { margin: 0 0 6px; font-size: 30px; font-weight: 700; line-height: 1.24; letter-spacing: -.02em; }
h2 { margin: 0; font-size: 17px; font-weight: 650; }
h3 { font-size: 14px; font-weight: 650; margin: 0 0 6px; }
.summary, .section-heading p, .project-strip p { margin: 3px 0 0; font-size: 13px; color: hsl(var(--muted-foreground)); }
.panel, .project-strip, .job-panel { border: 1px solid hsl(var(--border)); border-radius: 9px; background: hsl(var(--card)); }
.panel { padding: 17px 20px; }
.project-strip, .job-panel { padding: 12px 17px; margin-bottom: 12px; }
.status-line { margin-bottom: 12px; }
.model-picker { min-width: min(285px, 100%); display: grid; gap: 4px; }
.model-picker label { font-size: 12px; color: hsl(var(--muted-foreground)); }
.job-line strong { font-weight: 650; }
.job-line span, .open { color: hsl(var(--muted-foreground)); font-size: 12px; }
.project-list, .material-list { margin-top: 13px; }
.project-row, .material-row { padding: 11px 4px; border-top: 1px solid hsl(var(--border)); display: grid; grid-template-columns: minmax(150px, 1fr) max-content max-content; align-items: center; gap: 16px; }
.project-row { text-align: left; width: 100%; background: none; }
.project-row:hover:not(:disabled) { background: hsl(var(--muted)); }
.project-row strong, .filename strong { display: block; font-weight: 600; overflow-wrap: anywhere; }
.project-row small, .filename small { display: block; color: hsl(var(--muted-foreground)); margin-top: 4px; }
.outline-preview { border-radius: 7px; background: hsl(var(--muted)); padding: 13px; margin-top: 15px; line-height: 1.8; }
.editor-grid { display: grid; grid-template-columns: minmax(194px, 23%) minmax(0, 1fr); align-items: start; gap: 18px; }
.editor-grid aside { border: 1px solid hsl(var(--border)); border-radius: 7px; overflow: hidden; }
.editor-nav-head { padding: 10px; font-weight: 650; border-bottom: 1px solid hsl(var(--border)); display: flex; justify-content: space-between; gap: 6px; }
.editor-nav-head span { font-size: 11px; font-weight: normal; color: hsl(var(--muted-foreground)); }
.chapter-button { width: 100%; padding: 8px 10px; text-align: left; font-size: 13px; display: flex; gap: 5px; justify-content: space-between; }
.chapter-button[aria-current='true'], .chapter-button:hover { background: hsl(var(--muted)); }
.chapter-button[aria-current='true'] { font-weight: 700; }
.chapter-button i { color: #138261; font-style: normal; }
.chapter { min-width: 0; }
.chapter-heading { margin-bottom: 12px; }
.chapter-heading h2 { margin-bottom: 6px; }
.unsaved { font-size: 12px; color: #ab5520; }
.draft-block { margin-bottom: 15px; }
.missing { border-left: 3px solid #d58b2d; background: #fff7e8; color: #774815; padding: 7px 10px; margin-bottom: 7px; font-size: 12px; }
.missing span { display: block; margin-top: 2px; }
.edit-table { max-width: 100%; overflow-x: auto; border: 1px solid hsl(var(--border)); border-radius: 5px; }
.edit-table table { border-collapse: collapse; width: 100%; }
.edit-table td { min-width: 115px; padding: 2px; border-right: 1px solid hsl(var(--border)); border-bottom: 1px solid hsl(var(--border)); }
.edit-table textarea { background: transparent; border: 0; resize: vertical; display: block; width: 100%; font-size: 12px; padding: 3px; }
.edit-table .row-action { width: 26px; min-width: 26px; text-align: center; }
.references { margin: 7px 0 0; font-size: 12px; color: hsl(var(--muted-foreground)); }
.references summary { cursor: pointer; }
.references ul { margin: 5px 0 0 18px; }
.outline-link { display: block; width: 100%; padding-block: 6px; text-align: start; color: inherit; }
.outline-link:hover { color: hsl(var(--primary)); }
.rewrite-note { margin: 8px 0 14px; }
.rewrite-select { width: 100%; }
@media (max-width: 870px) {
  .intro, .materials-heading, .chapter-heading { align-items: start; flex-direction: column; }
  .editor-grid { grid-template-columns: minmax(155px, 24%) minmax(0, 1fr); gap: 9px; }
  .prospectus { padding: 12px; }
}
@media (max-width: 650px) {
  .editor-grid { grid-template-columns: minmax(0, 1fr); }
  .editor-grid aside { max-height: 220px; overflow: auto; }
  .material-row { grid-template-columns: minmax(0, 1fr) max-content; }
  .project-strip { align-items: start; flex-direction: column; }
}
</style>

