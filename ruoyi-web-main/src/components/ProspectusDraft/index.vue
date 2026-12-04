<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import type { Id, ProspectusDetail, ProspectusProject } from '@/api/prospectus';
import {
  createProspectus, downloadProspectus, generateProspectus, prospectusDetail,
  prospectusProjects, removeProspectusMaterial, retryProspectusMaterial, uploadProspectus,
} from '@/api/prospectus';

const visible = ref(false);
const instruction = ref('');
const chapterNumbers = ['二', '五', '六', '七'];
const selectedChapters = ref([...chapterNumbers]);
const pending = ref<File[]>([]);
const detail = ref<ProspectusDetail>();
const projects = ref<ProspectusProject[]>([]);
const activeId = ref<Id>();
const working = ref(false);
const loading = ref(false);
const autoGenerate = ref(false);
const failure = ref('');
const fileInput = ref<HTMLInputElement>();
let timer: ReturnType<typeof setTimeout> | undefined;
let selection = 0;
let disposed = false;

const stateNames = { PENDING: '待解析', PARSING: '解析中', READY: '解析完成', FAILED: '解析失败' };
const running = computed(() => detail.value?.job.state === 'RUNNING');
const parsing = computed(() => detail.value?.materials.some(item => ['PENDING', 'PARSING'].includes(item.state)) ?? false);
const ready = computed(() => !!detail.value?.materials.length && detail.value.materials.every(item => item.state === 'READY'));

function message(error: unknown) {
  return error instanceof Error ? error.message : '操作失败，请重试';
}

function queue(files: File[]) {
  for (const file of files) {
    if (!/\.(pdf|docx?|xlsx?|txt|csv)$/i.test(file.name) || !file.size || file.size > 100 * 1024 * 1024) {
      ElMessage.warning(`${file.name} 无法上传，请检查格式及大小`);
      continue;
    }
    if (!pending.value.some(item => item.name === file.name && item.size === file.size
      && item.lastModified === file.lastModified)) pending.value.push(file);
  }
}

function chooseFiles(event: Event) {
  const input = event.target as HTMLInputElement;
  queue(Array.from(input.files || []));
  input.value = '';
}

async function refreshHistory() {
  try {
    projects.value = await prospectusProjects();
  } catch (error) {
    failure.value = message(error);
  }
}

function clearTimer() {
  if (timer) clearTimeout(timer);
  timer = undefined;
}

function schedule() {
  clearTimer();
  if (disposed || !activeId.value || !visible.value && !autoGenerate.value) return;
  if (autoGenerate.value || running.value || parsing.value) {
    timer = setTimeout(() => { void poll(); }, 2300);
  }
}

async function poll() {
  const id = activeId.value;
  const currentSelection = selection;
  if (id == null) return;
  try {
    const next = await prospectusDetail(id);
    if (disposed || currentSelection !== selection) return;
    const finished = running.value && next.job.state !== 'RUNNING';
    detail.value = next;
    if (autoGenerate.value && !working.value && !running.value && !parsing.value) {
      autoGenerate.value = false;
      if (ready.value) await regenerate();
    }
    if (finished) void refreshHistory();
    schedule();
  } catch (error) {
    if (disposed || currentSelection !== selection) return;
    failure.value = message(error);
    schedule();
  }
}

function reset() {
  selection++;
  clearTimer();
  activeId.value = undefined;
  detail.value = undefined;
  pending.value = [];
  instruction.value = '';
  selectedChapters.value = [...chapterNumbers];
  autoGenerate.value = false;
  failure.value = '';
}

function open(text = '', files: File[] = []) {
  if (text && !working.value && !loading.value && !running.value && !autoGenerate.value && !parsing.value) {
    if (activeId.value) reset();
    instruction.value = text.slice(0, 2000);
    queue(files);
  }
  visible.value = true;
  void refreshHistory();
  if (activeId.value) void poll();
}

async function selectProject(id: Id) {
  if (working.value || loading.value || autoGenerate.value) return;
  reset();
  activeId.value = id;
  loading.value = true;
  await poll();
  loading.value = false;
}

async function regenerate() {
  if (!activeId.value || working.value || running.value || !ready.value || !selectedChapters.value.length) return;
  working.value = true;
  failure.value = '';
  try {
    await generateProspectus(activeId.value, selectedChapters.value);
    await poll();
  } catch (error) {
    failure.value = message(error);
  } finally {
    working.value = false;
  }
}

async function submitFiles() {
  if (!pending.value.length || working.value || running.value) return;
  working.value = true;
  failure.value = '';
  try {
    const id = activeId.value ?? await createProspectus(instruction.value);
    activeId.value = id;
    const files = [...pending.value];
    const failed: string[] = [];
    for (let offset = 0; offset < files.length; offset += 3) {
      const batch = files.slice(offset, offset + 3);
      const results = await Promise.allSettled(batch.map(file => uploadProspectus(id, file)));
      results.forEach((result, index) => {
        const file = batch[index];
        if (result.status === 'fulfilled') pending.value = pending.value.filter(item => item !== file);
        else failed.push(file.name + '：' + message(result.reason));
      });
    }
    autoGenerate.value = failed.length === 0;
    failure.value = failed.join('；');
  } catch (error) {
    failure.value = message(error);
  } finally {
    working.value = false;
    await poll();
    void refreshHistory();
  }
}

async function updateMaterial(id: Id, retry: boolean) {
  if (!activeId.value || working.value || running.value) return;
  working.value = true;
  failure.value = '';
  try {
    if (retry) await retryProspectusMaterial(activeId.value, id);
    else await removeProspectusMaterial(activeId.value, id);
    autoGenerate.value = true;
  } catch (error) {
    failure.value = message(error);
  } finally {
    working.value = false;
    await poll();
  }
}

async function download() {
  if (!activeId.value || !detail.value) return;
  try {
    await downloadProspectus(activeId.value, detail.value.project.name);
  } catch (error) {
    ElMessage.error(message(error));
  }
}

watch(visible, (open) => {
  if (!open && !autoGenerate.value) clearTimer();
});
onBeforeUnmount(() => {
  disposed = true;
  clearTimer();
});
defineExpose({ open });
</script>

<template>
  <el-dialog v-model="visible" title="生成募集说明书" width="min(680px, 94vw)" append-to-body
    :close-on-click-modal="false" :close-on-press-escape="!working" :show-close="!working">
    <div class="prospectus-draft" v-loading="loading">
      <p>上传本期底稿，选择要撰写的章节。</p>
      <el-checkbox-group v-model="selectedChapters" aria-label="撰写章节"
        :disabled="working || running || autoGenerate">
        <el-checkbox v-for="chapter in chapterNumbers" :key="chapter" :value="chapter">第{{ chapter }}章</el-checkbox>
      </el-checkbox-group>
      <div class="project-selector" v-if="projects.length">
        <el-select :model-value="activeId" placeholder="打开已有撰写任务" aria-label="已有撰写任务"
          :disabled="working || autoGenerate || loading" @change="selectProject">
          <el-option v-for="item in projects" :key="item.id" :value="item.id"
            :label="`${item.name} · 任务 ${item.id}${item.hasDraft ? ' · 可下载' : ''}`" />
        </el-select>
        <el-button :disabled="working || autoGenerate || loading" @click="reset">新建任务</el-button>
      </div>
      <el-input v-if="!activeId" v-model="instruction" type="textarea" :rows="2" maxlength="2000"
        aria-label="撰写要求" placeholder="可补充撰写要求，例如本期范围或重点披露事项" />
      <div class="file-picker">
        <input ref="fileInput" type="file" multiple accept=".pdf,.doc,.docx,.xls,.xlsx,.txt,.csv" hidden @change="chooseFiles">
        <el-button :disabled="working || running || autoGenerate" @click="fileInput?.click()">添加材料</el-button>
        <small>可多选。PDF、Word、Excel、TXT、CSV，单份最多 100 MB。</small>
      </div>
      <ul v-if="pending.length || detail?.materials.length" class="material-list" aria-label="撰写材料">
        <li v-for="(file, index) in pending" :key="`${file.name}-${index}`">
          <span class="file-name">{{ file.name }}</span>
          <el-tag size="small" type="info">待上传</el-tag>
          <el-button link :disabled="working" @click="pending.splice(index, 1)">移除</el-button>
        </li>
        <li v-for="file in detail?.materials ?? []" :key="file.id">
          <span class="file-name" :title="file.message || file.name">{{ file.name }}<small v-if="file.state === 'FAILED' && file.message">{{ file.message }}</small></span>
          <el-tag size="small" :type="file.state === 'FAILED' ? 'danger' : file.state === 'READY' ? 'success' : 'info'">{{ stateNames[file.state] }}</el-tag>
          <el-button v-if="file.state === 'FAILED'" link type="primary" :disabled="working || running" @click="updateMaterial(file.id, true)">重试</el-button>
          <el-button link :disabled="working || running" @click="updateMaterial(file.id, false)">移除</el-button>
        </li>
      </ul>
      <div v-if="running || parsing || detail?.job.state === 'FAILED' || detail?.project.hasDraft" class="draft-status" role="status">
        <span v-if="parsing">正在解析材料，全部就绪后开始撰写。</span>
        <span v-else-if="running">{{ detail?.job.message || '正在撰写' }} · {{ detail?.job.progress }}/{{ detail?.job.total }} 章</span>
        <span v-else-if="detail?.job.state === 'FAILED'">{{ detail?.job.message }}</span>
        <span v-else>Word 文档已生成。</span>
      </div>
      <el-alert v-if="failure" type="error" :title="failure" :closable="false" show-icon />
    </div>
    <template #footer>
      <el-button @click="visible = false" :disabled="working">关闭</el-button>
      <el-button v-if="pending.length" type="primary" :loading="working" :disabled="running || autoGenerate || !selectedChapters.length" @click="submitFiles">上传并生成</el-button>
      <el-button v-else-if="ready && !running && !autoGenerate"
        type="primary" :loading="working" :disabled="!selectedChapters.length" @click="regenerate">生成 Word</el-button>
      <el-button v-if="detail?.project.hasDraft" type="primary" :disabled="running || working || autoGenerate" @click="download">下载 Word</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.prospectus-draft { display: grid; gap: 12px; }
.prospectus-draft p { margin: 0; line-height: 1.6; }
.project-selector, .file-picker { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; }
.project-selector .el-select { flex: 1; min-width: 180px; }
.material-list { padding: 0; margin: 0; max-height: 240px; overflow-y: auto; list-style: none; }
.material-list li { display: flex; align-items: center; gap: 8px; padding: 7px 0; border-bottom: 1px solid var(--el-border-color-lighter); }
.file-name { flex: 1; min-width: 0; overflow-wrap: anywhere; }
.file-name small { display: block; color: var(--el-color-danger); }
.draft-status { padding: 8px 10px; border-radius: 5px; background: var(--el-fill-color-light); }
</style>
