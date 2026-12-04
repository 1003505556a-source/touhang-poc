import { requestClient } from '#/api/request';

const root = '/business/prospectus';

export type Id = number | string;

export interface ModelOption {
  id: Id;
  name: string;
  provider: string;
  configured: boolean;
}

export interface ProjectInput {
  name: string;
  period: string;
  modelId: Id;
}

export interface Project extends ProjectInput {
  id: Id;
  jobState: string;
  hasDraft: boolean;
  updatedAt: string;
}

export interface Material {
  id: Id;
  name: string;
  kind: 'TEMPLATE' | 'SOURCE';
  state: string;
  message?: string;
}

export interface Block {
  id: string;
  kind: 'heading' | 'text' | 'table';
  text: string;
  rows: null | string[][];
  missing: boolean;
  note: string;
  sources: string[];
  outlineLevel?: number | null;
}

export interface Chapter {
  id: string;
  title: string;
  blocks: Block[];
  reviewed: boolean;
  sourceRevision: null | number;
}

export interface Detail {
  project: Project;
  revision: number;
  materialRevision: number;
  materials: Material[];
  chapters: Chapter[];
  job: {
    state: string;
    progress: number;
    total: number;
    message: string;
    tokens: number;
    elapsedMs: number;
    canResume: boolean;
  };
}

const projects = root + '/projects';

export const prospectusModels = () => requestClient.get<ModelOption[]>(root + '/models');
export const prospectusProjects = () => requestClient.get<Project[]>(projects);
export const prospectusDetail = (id: Id) => requestClient.get<Detail>(projects + '/' + id);
export const prospectusCreate = (data: ProjectInput) => requestClient.post<Id>(projects, data);
export const prospectusModel = (id: Id, modelId: Id) =>
  requestClient.put(projects + '/' + id + '/model', { modelId });

export function prospectusUpload(id: Id, kind: Material['kind'], file: File) {
  const body = new FormData();
  body.append('kind', kind);
  body.append('file', file);
  return requestClient.post<Id>(projects + '/' + id + '/materials', body, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 120_000,
  });
}

export const prospectusArchive = (id: Id, material: Id) =>
  requestClient.delete(projects + '/' + id + '/materials/' + material);

export const prospectusRetry = (id: Id, material: Id) =>
  requestClient.post(projects + '/' + id + '/materials/' + material + '/retry');

export interface ProspectusSkillChoice {
  id: string;
  name: string;
  version: number;
}

export const prospectusSkills = () =>
  requestClient.get<ProspectusSkillChoice[]>(root + '/skills');

export const prospectusFinancialData = (id: Id) =>
  requestClient.get<Record<string, unknown>>(projects + '/' + id + '/financial-data');

export const prospectusGenerate = (id: Id, chapters: string[], resume = false, skillId?: string) =>
  requestClient.post(projects + '/' + id + '/generate', { chapters, resume, skillId });

export const prospectusEdit = (id: Id, chapter: string, revision: number, blocks: Block[]) =>
  requestClient.put(projects + '/' + id + '/chapters/' + chapter, {
    revision,
    blocks: blocks.filter((block) => block.kind !== 'heading')
      .map(({ id, text, rows }) => ({ id, text, rows })),
  });

export const prospectusReviewAll = (id: Id, revision: number) =>
  requestClient.put<number>(projects + '/' + id + '/review', { revision });

export const prospectusReview = (id: Id, chapter: string, revision: number, reviewed: boolean) =>
  requestClient.put(projects + '/' + id + '/chapters/' + chapter + '/review', { revision, reviewed });

export interface DraftVersion {
  revision: number;
  elapsedMs: number | null;
  createdAt: string;
}

export const prospectusHistory = (id: Id) =>
  requestClient.get<DraftVersion[]>(projects + '/' + id + '/history');

export const prospectusHistoricalDraft = (id: Id, revision: number) =>
  requestClient.get<{ version: DraftVersion; chapters: Chapter[] }>(projects + '/' + id + '/history/' + revision);

export const prospectusExport = (id: Id, version?: number) =>
  requestClient.get<Blob>(projects + '/' + id + '/export', {
    params: { version },
    responseType: 'blob',
    timeout: 120_000,
    isTransformResponse: false,
  });

export const prospectusDownloadMaterial = (id: Id, material: Id) =>
  requestClient.get<Blob>(projects + '/' + id + '/materials/' + material + '/download', {
    responseType: 'blob',
    timeout: 120_000,
    isTransformResponse: false,
  });

