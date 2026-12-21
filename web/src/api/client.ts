export interface FieldErrorItem {
  field: string;
  code: string;
  message: string;
}

export class ApiError extends Error {
  status: number;
  code: string;
  param?: string;
  fieldErrors?: FieldErrorItem[];
  body: Record<string, unknown>;

  constructor(status: number, body: Record<string, unknown>) {
    super(typeof body.message === 'string' ? body.message : '系统暂时无法完成操作，请稍后重试');
    this.status = status;
    this.code = typeof body.code === 'string' ? body.code : 'UNKNOWN';
    this.param = typeof body.param === 'string' ? body.param : undefined;
    this.fieldErrors = Array.isArray(body.fieldErrors) ? (body.fieldErrors as FieldErrorItem[]) : undefined;
    this.body = body;
  }
}

type UnauthorizedHandler = (code: string) => void;
let unauthorizedHandler: UnauthorizedHandler | null = null;

export function setUnauthorizedHandler(fn: UnauthorizedHandler | null) {
  unauthorizedHandler = fn;
}

export function getCookie(name: string): string | null {
  const parts = document.cookie ? document.cookie.split('; ') : [];
  for (const p of parts) {
    const idx = p.indexOf('=');
    if (p.slice(0, idx) === name) return decodeURIComponent(p.slice(idx + 1));
  }
  return null;
}

async function ensureCsrf(force = false): Promise<string> {
  let token = getCookie('XSRF-TOKEN');
  if (!token || force) {
    await fetch('/api/auth/csrf', { credentials: 'same-origin' });
    token = getCookie('XSRF-TOKEN');
  }
  return token ?? '';
}

export interface RequestOptions {
  method?: string;
  body?: unknown;
  /** 后台自动刷新：不计为“操作”。 */
  background?: boolean;
  /** 不触发全局的未登录处理（登录页、启动检查使用）。 */
  skipAuthRedirect?: boolean;
}

async function parseBody(res: Response): Promise<Record<string, unknown>> {
  const text = await res.text();
  if (!text) return {};
  try {
    return JSON.parse(text) as Record<string, unknown>;
  } catch {
    return {};
  }
}

export async function api<T>(path: string, opts: RequestOptions = {}, retried = false): Promise<T> {
  const method = (opts.method ?? 'GET').toUpperCase();
  const headers: Record<string, string> = { Accept: 'application/json' };
  let body: BodyInit | undefined;
  if (opts.body instanceof FormData) {
    body = opts.body;
  } else if (opts.body !== undefined) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(opts.body);
  }
  if (method !== 'GET' && method !== 'HEAD') {
    headers['X-XSRF-TOKEN'] = await ensureCsrf();
  }
  if (opts.background) headers['X-Background-Refresh'] = '1';
  let res: Response;
  try {
    res = await fetch(path, { method, headers, body, credentials: 'same-origin' });
  } catch {
    throw new ApiError(0, { code: 'NETWORK', message: '网络连接失败，请检查网络后重试' });
  }
  if (res.ok) {
    if (res.status === 204) return undefined as T;
    return (await parseBody(res)) as T;
  }
  const data = await parseBody(res);
  const err = new ApiError(res.status, data);
  if (res.status === 403 && err.code === 'CSRF_REJECTED' && !retried) {
    await ensureCsrf(true);
    return api<T>(path, opts, true);
  }
  if (res.status === 413 && !data.code) {
    throw new ApiError(413, { code: 'TOO_LARGE', message: '文件超过上限：文件大小不能超过 10 MB' });
  }
  if (res.status === 401 && !opts.skipAuthRedirect && unauthorizedHandler) {
    unauthorizedHandler(err.code);
  }
  throw err;
}

export function qs(params: Record<string, string | number | undefined | null>): string {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') sp.set(k, String(v));
  }
  const s = sp.toString();
  return s ? `?${s}` : '';
}
