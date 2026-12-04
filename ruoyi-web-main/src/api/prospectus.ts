import { useUserStore } from '@/stores/modules/user';

export type Id = string | number;

export interface ProspectusProject {
  id: Id;
  name: string;
  period: string;
  jobState: string;
  hasDraft: boolean;
}

export interface ProspectusMaterial {
  id: Id;
  name: string;
  state: 'PENDING' | 'PARSING' | 'READY' | 'FAILED';
  message?: string;
}

export interface ProspectusDetail {
  project: ProspectusProject;
  materials: ProspectusMaterial[];
  job: { state: string; progress: number; total: number; message?: string };
}

const base = `${import.meta.env.VITE_API_URL}/chat/prospectus/projects`;

async function request(path = '', options: RequestInit = {}) {
  const user = useUserStore();
  const headers = new Headers(options.headers);
  headers.set('Authorization', `Bearer ${user.token || ''}`);
  headers.set('ClientID', import.meta.env.VITE_CLIENT_ID);
  return fetch(base + path, { ...options, headers });
}

async function unwrap<T>(response: Response): Promise<T> {
  if (response.status === 413) throw new Error('文件超过单份 100 MB 上传限制');
  const body = await response.json().catch(() => null);
  if (response.status === 401 || body?.code === 401) {
    useUserStore().handleAuthExpired('/chat');
    throw new Error('登录状态已失效，请重新登录');
  }
  if (!response.ok || body?.code !== 200) {
    throw new Error(body?.msg || '请求失败，请重试');
  }
  return body.data as T;
}

const target = (id: Id) => '/' + encodeURIComponent(String(id));
export const prospectusProjects = async () => unwrap<ProspectusProject[]>(await request());
export const prospectusDetail = async (id: Id) => unwrap<ProspectusDetail>(await request(target(id)));
export const createProspectus = async (text: string) => unwrap<Id>(await request('', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ request: text }),
}));
export async function uploadProspectus(id: Id, file: File) {
  const body = new FormData();
  body.append('file', file, file.name);
  return unwrap<Id>(await request(target(id) + '/materials', { method: 'POST', body }));
}
export const generateProspectus = async (id: Id, chapters: string[]) => unwrap<void>(
  await request(target(id) + '/generate', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ chapters }),
  }),
);
export const retryProspectusMaterial = async (id: Id, material: Id) => unwrap<void>(
  await request(target(id) + '/materials' + target(material) + '/retry', { method: 'POST' }),
);
export const removeProspectusMaterial = async (id: Id, material: Id) => unwrap<void>(
  await request(target(id) + '/materials' + target(material), { method: 'DELETE' }),
);
export async function downloadProspectus(id: Id, name: string) {
  const response = await request(target(id) + '/download');
  if (!response.ok || !response.headers.get('Content-Type')?.includes('wordprocessingml')) {
    await unwrap(response);
    throw new Error('文档尚未生成');
  }
  const url = URL.createObjectURL(await response.blob());
  const link = document.createElement('a');
  link.href = url;
  link.download = `${name.replace(/[<>:"/\\|?*]/g, '').replace(/定向募集说明书$/, '') || '发行人'}-定向募集说明书.docx`;
  document.body.append(link);
  try {
    link.click();
  } finally {
    link.remove();
    // Keep the file available while the browser's save dialog is open.
    setTimeout(() => URL.revokeObjectURL(url), 5 * 60_000);
  }
}
