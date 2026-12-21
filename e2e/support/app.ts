import { expect, request as pwRequest, type APIRequestContext, type Page } from '@playwright/test';
import { baseUrl, PLANNER_A, testSupportToken } from './env';

type Planner = typeof PLANNER_A;

/** 经页面登录。 */
export async function loginUi(page: Page, who: Planner = PLANNER_A, path = '/params') {
  await page.goto(path);
  await expect(page).toHaveURL(/\/login/);
  await page.getByRole('textbox', { name: '账号' }).fill(who.login);
  await page.getByLabel('密码').fill(who.password());
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('navigation', { name: '主导航' })).toBeVisible();
}

/** 已登录的接口客户端（带会话 Cookie 与 CSRF）。 */
export class Api {
  private constructor(readonly ctx: APIRequestContext) {}

  static async login(who: Planner = PLANNER_A): Promise<Api> {
    const ctx = await pwRequest.newContext({ baseURL: baseUrl(), ignoreHTTPSErrors: true });
    const api = new Api(ctx);
    const r = await api.post('/api/auth/login', { loginName: who.login, password: who.password() });
    expect(r.status(), '接口登录').toBe(200);
    return api;
  }

  static async forPage(page: Page): Promise<Api> {
    return new Api(page.request);
  }

  async csrf(): Promise<string> {
    let token = (await this.ctx.storageState()).cookies.find((c) => c.name === 'XSRF-TOKEN')?.value;
    if (!token) {
      await this.ctx.get('/api/auth/csrf');
      token = (await this.ctx.storageState()).cookies.find((c) => c.name === 'XSRF-TOKEN')?.value;
    }
    return token ?? '';
  }

  async get(path: string) {
    return this.ctx.get(path);
  }

  async json<T = any>(path: string): Promise<T> {
    const r = await this.ctx.get(path);
    expect(r.ok(), `GET ${path}`).toBeTruthy();
    return (await r.json()) as T;
  }

  async post(path: string, data: unknown = {}) {
    return this.ctx.post(path, { data, headers: { 'X-XSRF-TOKEN': await this.csrf() } });
  }

  async put(path: string, data: unknown) {
    return this.ctx.put(path, { data, headers: { 'X-XSRF-TOKEN': await this.csrf() } });
  }

  async upload(fileName: string, buffer: Buffer) {
    return this.ctx.post('/api/param-imports', {
      multipart: { file: { name: fileName, mimeType: 'application/octet-stream', buffer } },
      headers: { 'X-XSRF-TOKEN': await this.csrf() },
    });
  }

  async dispose() {
    await this.ctx.dispose();
  }
}

/** 测试环境造数入口。 */
export async function support(api: APIRequestContext, method: 'POST' | 'PUT', path: string, data: unknown = {}) {
  const r = await api.fetch(`/api/test-support/${path}`, { method, data, headers: { 'X-Test-Support-Token': testSupportToken() } });
  expect(r.status(), `造数入口 ${path}`).toBeLessThan(300);
  return r.status() === 200 ? r.json() : null;
}

export async function setHold(api: APIRequestContext, held: boolean) {
  await support(api, 'PUT', 'calc-hold', { held });
}

export interface BatchJson {
  batchNo: string;
  status: string;
  triggerType: string;
  triggeredByName: string | null;
  startedAt: string | null;
  completedAt: string | null;
  paramVersionNo: number | null;
  missingParamCount: number | null;
  suggestionCount: number | null;
  failureReason: string | null;
  skippedNote: string | null;
}

/** 等当前活动批次结束（最多 2 分钟），避免与同时执行的冒烟用例冲突。 */
export async function waitNoActive(api: Api) {
  await expect
    .poll(async () => (await api.json<{ active: BatchJson | null }>('/api/batches')).active, { timeout: 120_000, intervals: [1000] })
    .toBeNull();
}

export async function findBatch(api: Api, batchNo: string): Promise<BatchJson> {
  const list = await api.json<{ items: BatchJson[] }>('/api/batches?size=200');
  const b = list.items.find((x) => x.batchNo === batchNo);
  if (!b) throw new Error(`批次 ${batchNo} 不在列表中`);
  return b;
}

/** 批次在批次页（按开始时间倒序、每页 size 条）中所在的页码。 */
export async function pageOfBatch(api: Api, batchNo: string, size: number): Promise<number> {
  for (let p = 1; p <= 50; p++) {
    const list = await api.json<{ items: BatchJson[] }>(`/api/batches?size=${size}&page=${p}`);
    if (list.items.some((x) => x.batchNo === batchNo)) return p;
    if (list.items.length < size) break;
  }
  throw new Error(`批次 ${batchNo} 不在列表中`);
}

export async function waitBatch(api: Api, batchNo: string, status: string, timeout = 90_000) {
  await expect.poll(async () => (await findBatch(api, batchNo)).status, { timeout, intervals: [1000] }).toBe(status);
  return findBatch(api, batchNo);
}

/** 经接口触发一批（先等活动批次结束；被同时执行的用例抢先时重试）。 */
export async function triggerBatch(api: Api): Promise<string> {
  for (let i = 0; i < 5; i++) {
    await waitNoActive(api);
    const r = await api.post('/api/batches', {});
    if (r.status() === 201) return (await r.json()).batchNo as string;
    expect(r.status()).toBe(409);
  }
  throw new Error('无法触发批次');
}

export async function triggerAndWait(api: Api): Promise<string> {
  const no = await triggerBatch(api);
  await waitBatch(api, no, 'SUCCEEDED');
  return no;
}

export interface ParamItem {
  storeCode: string;
  productCode: string;
  missing: boolean;
  safetyDays: number | null;
  cycleDays: number | null;
  moq: number | null;
}

export async function getParam(api: Api, store: string, product: string): Promise<ParamItem> {
  const d = await api.json<{ items: ParamItem[] }>(`/api/params?storeCode=${store}&keyword=${product}`);
  const it = d.items.find((x) => x.productCode === product);
  if (!it) throw new Error(`没有门店商品 ${store}-${product}`);
  return it;
}

export async function setParam(api: Api, store: string, product: string, v: { safetyDays: number; cycleDays: number; moq: number }) {
  const r = await api.put(`/api/params/${store}/${product}`, v);
  expect(r.status()).toBe(200);
  return r.json();
}

export async function currentVersion(api: Api): Promise<number> {
  return (await api.json<{ currentVersion: { versionNo: number } }>('/api/params/summary')).currentVersion.versionNo;
}

export function csv(rows: (string | number)[][]): Buffer {
  return Buffer.from('﻿' + rows.map((r) => r.join(',')).join('\r\n') + '\r\n', 'utf8');
}

export const HEADER = ['门店编码', '商品编码', '安全库存天数', '补货周期', '最小起订量'];
