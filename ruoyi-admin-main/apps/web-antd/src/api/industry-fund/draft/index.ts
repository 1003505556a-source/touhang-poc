import type {
  DraftQuery,
  IndustryFundDraft,
  IndustryFundFieldSuggestion,
  IndustryFundMaterial,
  IndustryFundOption,
  IndustryFundOptionQueryResult,
  IndustryFundOptionTreeNode,
  IndustryFundRecognitionTask,
} from './model';

import type { PageResult } from '#/api/common';

import { useAppConfig } from '@vben/hooks';
import { useAccessStore } from '@vben/stores';

import { requestClient } from '#/api/request';

const root = '/industry-fund/draft';

export function draftList(params: DraftQuery) {
  return requestClient.get<PageResult<IndustryFundDraft>>(`${root}/list`, {
    params,
  });
}

export function draftInfo(id: number | string) {
  return requestClient.get<IndustryFundDraft>(`${root}/${id}`);
}

export function draftAdd(data: IndustryFundDraft) {
  return requestClient.post<number | string>(root, data);
}

export function draftUpdate(data: IndustryFundDraft) {
  return requestClient.putWithMsg<void>(root, data);
}

export function draftRemove(ids: Array<number | string> | number | string) {
  return requestClient.deleteWithMsg<void>(`${root}/${ids}`);
}

export function draftExport(id: number | string) {
  return requestClient.get<Record<string, any>>(`${root}/${id}/export`);
}

export function materialList(draftId: number | string) {
  return requestClient.get<IndustryFundMaterial[]>(
    `${root}/${draftId}/materials`,
  );
}

export function materialBind(
  draftId: number | string,
  ossIds: Array<number | string>,
) {
  return requestClient.post<IndustryFundMaterial[]>(
    `${root}/${draftId}/materials`,
    { ossIds },
  );
}

export function materialReparse(materialId: number | string) {
  return requestClient.postWithMsg<void>(
    `${root}/materials/${materialId}/reparse`,
  );
}

export function materialPreview(materialId: number | string) {
  return requestClient.get<Blob>(`${root}/materials/${materialId}/preview`, {
    responseType: 'blob',
    timeout: 60 * 1000,
    isTransformResponse: false,
  });
}

export function materialRemove(materialId: number | string) {
  return requestClient.deleteWithMsg<void>(`${root}/materials/${materialId}`);
}

export function recognitionStart(draftId: number | string) {
  return requestClient.post<number | string>(`${root}/${draftId}/recognition`);
}

export function recognitionTask(taskId: number | string) {
  return requestClient.get<IndustryFundRecognitionTask>(
    `${root}/recognition/${taskId}`,
  );
}

export async function recognitionLatest(draftId: number | string) {
  const task = await requestClient.get<IndustryFundRecognitionTask | null>(
    `${root}/${draftId}/recognition/latest`,
  );
  // R.ok(null) 序列化时可能省略 data，响应拦截器会返回空对象。
  // 只有包含任务 ID 和合法状态的对象才是真实识别任务。
  const validStatuses = new Set([
    'CANCELLED',
    'COMPLETED',
    'FAILED',
    'RETRIEVING',
    'RUNNING',
    'WAITING',
  ]);
  if (
    !task ||
    typeof task !== 'object' ||
    !task.id ||
    !validStatuses.has(task.status)
  ) {
    return null;
  }
  return task;
}

export async function recognitionEvents(
  taskId: number | string,
  onTask: (task: IndustryFundRecognitionTask) => void,
  signal?: AbortSignal,
) {
  const accessStore = useAccessStore();
  const { apiURL, clientId } = useAppConfig(
    import.meta.env,
    import.meta.env.PROD,
  );
  const response = await fetch(
    `${apiURL}${root}/recognition/${taskId}/events`,
    {
      headers: {
        Accept: 'text/event-stream',
        Authorization: accessStore.accessToken
          ? `Bearer ${accessStore.accessToken}`
          : '',
        ClientID: clientId,
      },
      signal,
    },
  );
  if (!response.ok || !response.body)
    throw new Error(`SSE open failed: ${response.status}`);
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  while (true) {
    const { done, value } = await reader.read();
    if (done) return;
    buffer += decoder.decode(value, { stream: true });
    const events = buffer.split(/\r?\n\r?\n/);
    buffer = events.pop() || '';
    for (const event of events) {
      const data = event
        .split(/\r?\n/)
        .filter((line) => line.startsWith('data:'))
        .map((line) => line.slice(5).trimStart())
        .join('\n');
      if (data) onTask(JSON.parse(data) as IndustryFundRecognitionTask);
    }
  }
}

export function recognitionCancel(taskId: number | string) {
  return requestClient.postWithMsg<void>(
    `${root}/recognition/${taskId}/cancel`,
  );
}

export function recognitionSuggestions(taskId: number | string) {
  return requestClient.get<IndustryFundFieldSuggestion[]>(
    `${root}/recognition/${taskId}/suggestions`,
  );
}

export function recognitionApply(
  taskId: number | string,
  suggestionIds: Array<number | string>,
) {
  return requestClient.postWithMsg<void>(
    `${root}/recognition/${taskId}/apply`,
    { suggestionIds },
  );
}

export function formatExperiencePreview(
  draftId: number | string,
  materialId: number | string,
) {
  return requestClient.post<Record<string, any>>(
    `${root}/${draftId}/format-experience/preview`,
    undefined,
    { params: { materialId } },
  );
}

export function formatExperiencePublish(
  draftId: number | string,
  data: Record<string, any>,
) {
  return requestClient.postWithMsg<number | string>(
    `${root}/${draftId}/format-experience/publish`,
    data,
  );
}

export function formatExperienceList(status?: string) {
  return requestClient.get<Array<Record<string, any>>>(
    `${root}/format-experience/list`,
    { params: { status } },
  );
}

export function formatExperienceStatus(
  experienceId: number | string,
  status: string,
) {
  return requestClient.putWithMsg<void>(
    `${root}/format-experience/${experienceId}/status`,
    undefined,
    { params: { status } },
  );
}

export function formatExperienceRemove(experienceId: number | string) {
  return requestClient.deleteWithMsg<void>(
    `${root}/format-experience/${experienceId}`,
  );
}

export function industryFundOptions(fieldCode: string, keyword?: string) {
  return requestClient.get<IndustryFundOption[]>(
    `${root}/options/${fieldCode}`,
    {
      params: { keyword },
    },
  );
}

export function industryFundOptionTree(fieldCode: string) {
  return requestClient.get<IndustryFundOptionTreeNode[]>(
    `${root}/options/${fieldCode}/tree`,
  );
}

export function industryFundOptionQuery(
  fieldCode: string,
  keyword?: string,
  includeDisabled = false,
) {
  return requestClient.post<IndustryFundOptionQueryResult>(
    `${root}/options/query`,
    {
      fieldCode,
      includeDisabled,
      keyword,
      limit: 500,
    },
  );
}

export function industryFundOptionSave(data: Record<string, any>) {
  return requestClient.postWithMsg<IndustryFundOption>(`${root}/options`, data);
}

export function industryFundOptionRemove(optionId: number | string) {
  return requestClient.deleteWithMsg<void>(`${root}/options/${optionId}`);
}

export function industryFundOptionReset() {
  return requestClient.postWithMsg<number>(`${root}/options/reset-seed`);
}
