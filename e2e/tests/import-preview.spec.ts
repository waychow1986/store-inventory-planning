import { expect, test, type Page } from '@playwright/test';
import {
  Api,
  csv,
  currentVersion,
  getParam,
  HEADER,
  latestSuccessful,
  loginUi,
  plannerSwitch,
  setParam,
  triggerAndWait,
  type ParamValues,
} from '../support/app';
import { checkEnv, PLANNER_A, PLANNER_B } from '../support/env';

/** Feature 002 导入影响预览：只修改门店 S010 的 P006～P010（计划 7.6）。 */
const STORE = 'S010';
const PRODUCTS = ['P006', 'P007', 'P008', 'P009'];
const SAME = 'P010';

test.beforeAll(() => checkEnv());

function values(p: { safetyDays: number | null; cycleDays: number | null; moq: number | null }): ParamValues {
  return { safetyDays: p.safetyDays!, cycleDays: p.cycleDays!, moq: p.moq! };
}

async function snapshot(api: Api) {
  const m: Record<string, ParamValues> = {};
  for (const p of [...PRODUCTS, SAME]) m[p] = values(await getParam(api, STORE, p));
  return m;
}

async function restore(api: Api, orig: Record<string, ParamValues>) {
  for (const [p, v] of Object.entries(orig)) await setParam(api, STORE, p, v);
}

/** 文件：P006～P009 改安全库存天数，P010 与现值相同。 */
function file(orig: Record<string, ParamValues>, delta = 1) {
  const rows: (string | number)[][] = [HEADER];
  for (const p of PRODUCTS) {
    const v = orig[p];
    rows.push([STORE, p, v.safetyDays >= 59 ? v.safetyDays - delta : v.safetyDays + delta, v.cycleDays, v.moq]);
  }
  rows.push([STORE, SAME, orig[SAME].safetyDays, orig[SAME].cycleDays, orig[SAME].moq]);
  return csv(rows);
}

async function upload(page: Page, name: string, buffer: Buffer) {
  const resp = page.waitForResponse((r) => r.url().endsWith('/api/param-imports') && r.request().method() === 'POST');
  await page.getByLabel('选择文件').setInputFiles({ name, mimeType: 'text/csv', buffer });
  await page.getByRole('button', { name: '开始校验并导入' }).click();
  return (await resp).json();
}

async function recentStatus(api: Api, id: number) {
  return (await api.json<{ id: number; status: string }[]>('/api/param-imports?limit=50')).find((r) => r.id === id)?.status;
}

test('AC3、AC4、AC6：校验通过先出导入影响预览（统计、门店与商品、明细与筛选），确认后一次生效', async ({ page }) => {
  const api = await Api.login();
  const orig = await snapshot(api);
  try {
    if (!(await latestSuccessful(api))) await triggerAndWait(api);
    const v0 = await currentVersion(api);
    await loginUi(page, PLANNER_A, '/imports');
    const up = await upload(page, '影响预览_e2e.csv', file(orig));
    expect(up.status).toBe('PENDING_CONFIRM');
    const region = page.getByRole('region', { name: '导入影响预览' });
    await expect(region).toContainText('校验全部通过，参数还没有生效。');
    await expect(page.getByLabel('导入进度')).toContainText('3 查看影响');
    await expect(page.getByLabel('导入进度')).toContainText('4 确认生效');
    // 参数尚未生效
    expect(await currentVersion(api)).toBe(v0);
    expect(await snapshot(api)).toEqual(orig);
    expect(await recentStatus(api, up.id)).toBe('PENDING_CONFIRM');

    // 统计、只含与现值不同的门店商品
    await expect(region.locator('.stats').first()).toContainText('修改参数4');
    await expect(region.locator('.stats').first()).toContainText('与现值相同1');
    await expect(region.getByRole('list', { name: '涉及的门店' })).toContainText(`${STORE} `);
    await expect(region.getByRole('list', { name: '涉及的门店' })).toContainText('· 4');
    for (const p of PRODUCTS) await expect(region.getByRole('list', { name: '涉及的商品' })).toContainText(p);
    await expect(region.getByRole('list', { name: '涉及的商品' })).not.toContainText(SAME);
    const table = region.getByRole('table', { name: '导入影响明细' });
    await expect(table.locator('tbody tr')).toHaveCount(4);
    await expect(table.locator('tbody tr').first()).toContainText('P006');
    await expect(table).not.toContainText(SAME);

    // AC6：改前 = 该批建议补货量；差值 = 改后 − 改前；会变化条数 = 改后≠改前
    const p = up.preview;
    // 预览绑定发起它的登录会话：明细经页面所在会话读取
    const pageItems = await page.evaluate(async (id) => (await (await fetch(`/api/param-previews/${id}/items`)).json()).items, p.previewId);
    const sug = await api.json<{ items: { productCode: string; suggestedQty: number }[] }>(
      `/api/suggestions?batchNo=${p.compareBatch.batchNo}&storeCode=${STORE}&size=200`,
    );
    let changed = 0;
    for (const it of pageItems) {
      const s = sug.items.find((x) => x.productCode === it.productCode);
      if (s) {
        expect(it.qtyBefore).toBe(s.suggestedQty);
        expect(it.qtyDiff).toBe(it.qtyAfter - it.qtyBefore);
      }
      if (it.qtyChanged) changed++;
    }
    expect(p.impact.changedCount).toBe(changed);

    // 筛选：按门店、只看会变化的
    await region.getByRole('combobox', { name: '按门店筛选' }).selectOption(STORE);
    await expect(table.locator('tbody tr')).toHaveCount(4);
    await region.getByRole('checkbox', { name: '只看建议数量会变化的' }).check();
    await expect(table.locator('tbody tr')).toHaveCount(changed === 0 ? 1 : changed);
    await region.getByRole('checkbox', { name: '只看建议数量会变化的' }).uncheck();

    // AC4：确认导入后生效，版本加 1，每个改动一条历史（文件名与行号）
    const confirmed = page.waitForResponse((r) => r.url().includes('/confirmation'));
    await page.getByRole('button', { name: '确认导入' }).click();
    const result = await (await confirmed).json();
    const notice = page.getByRole('status').filter({ hasText: '导入成功，已一次生效' });
    await expect(notice).toContainText(`v${result.versionBefore} → v${result.versionAfter}`);
    await expect(notice.getByRole('region', { name: '新参数什么时候生效' })).toContainText(`新参数版本 v${result.versionAfter}`);
    expect(result.revisionCount).toBe(4);
    const h = await api.json<any[]>(`/api/params/${STORE}/P007/history`);
    expect(h[0]).toMatchObject({ sourceType: 'IMPORT', importFileName: '影响预览_e2e.csv', importRowNo: 3, versionNo: result.versionAfter });
    expect(h[0].firstUse.kind).toBe('NOT_YET_USED');
    expect((await api.json<any[]>(`/api/params/${STORE}/${SAME}/history`)).find((x) => x.versionNo === result.versionAfter)).toBeUndefined();
    expect(await recentStatus(api, up.id)).toBe('APPLIED');
    await page.waitForTimeout(6000);
    await expect(notice).toBeVisible();
  } finally {
    await restore(api, orig);
    await api.dispose();
  }
});

test('AC4（取消）、AC5：取消导入什么都不改，最近导入为“已取消，未生效”；有错误或全部相同的文件不出预览', async ({ page }) => {
  const api = await Api.login();
  const orig = await snapshot(api);
  try {
    const v0 = await currentVersion(api);
    await loginUi(page, PLANNER_A, '/imports');
    const up = await upload(page, '取消导入_e2e.csv', file(orig));
    await expect(page.getByRole('region', { name: '导入影响预览' })).toBeVisible();
    await page.getByRole('button', { name: '取消导入' }).click();
    await expect(page.getByRole('status').filter({ hasText: '已取消导入。' })).toContainText('参数版本仍为 v');
    expect(await snapshot(api)).toEqual(orig);
    expect(await recentStatus(api, up.id)).toBe('CANCELLED');
    const recent = page.getByRole('table', { name: '最近导入' });
    await expect(recent.locator('tbody tr').filter({ hasText: '取消导入_e2e.csv' }).first()).toContainText('已取消，未生效');
    await expect(recent.locator('tbody tr').filter({ hasText: '取消导入_e2e.csv' }).first()).toContainText('在影响预览中取消');

    await page.getByRole('button', { name: '重新选择文件' }).click();
    const bad = await upload(page, '有错误_e2e.csv', csv([HEADER, [STORE, 'P006', 75, 7, 0]]));
    expect(bad.status).toBe('REJECTED');
    await expect(page.getByRole('table', { name: '错误清单' })).toBeVisible();
    await expect(page.getByRole('region', { name: '导入影响预览' })).toHaveCount(0);
    await page.getByRole('button', { name: '重新选择文件' }).click();
    const same = await upload(page, '全部相同_e2e.csv', csv([HEADER, [STORE, SAME, orig[SAME].safetyDays, orig[SAME].cycleDays, orig[SAME].moq]]));
    expect(same.status).toBe('NO_CHANGE');
    await expect(page.getByText('没有改动：')).toBeVisible();
    await expect(page.getByRole('region', { name: '导入影响预览' })).toHaveCount(0);
    expect(await currentVersion(api)).toBeGreaterThanOrEqual(v0);
    expect(await snapshot(api)).toEqual(orig);
  } finally {
    await restore(api, orig);
    await api.dispose();
  }
});

test('AC17（导入）：确认时参数已被他人修改则不生效，用同一文件重新查看影响后再确认', async ({ page }) => {
  const a = await Api.login(PLANNER_A);
  const b = await Api.login(PLANNER_B);
  const orig = await snapshot(a);
  try {
    await loginUi(page, PLANNER_A, '/imports');
    const up = await upload(page, '冲突_e2e.csv', file(orig, 2));
    await expect(page.getByRole('region', { name: '导入影响预览' })).toBeVisible();
    const saved = await setParam(b, STORE, SAME, { ...orig[SAME], moq: orig[SAME].moq + 1 });
    await page.getByRole('button', { name: '确认导入' }).click();
    const alert = page.getByRole('alert').filter({ hasText: '参数已被他人修改，请重新查看影响后再保存。' });
    await expect(alert).toContainText(`现在是 v${saved.versionAfter}`);
    expect((await getParam(a, STORE, 'P006')).safetyDays).toBe(orig.P006.safetyDays);
    expect(await recentStatus(a, up.id)).toBe('PENDING_CONFIRM');
    const re = page.waitForResponse((r) => r.url().includes(`/api/param-imports/${up.id}/impact-preview`));
    await page.getByRole('button', { name: '重新查看影响' }).click();
    const again = await (await re).json();
    expect(again.id).toBe(up.id);
    await expect(page.getByRole('region', { name: '导入影响预览' })).toBeVisible();
    await page.getByRole('button', { name: '确认导入' }).click();
    await expect(page.getByRole('status').filter({ hasText: '导入成功，已一次生效' })).toBeVisible();
    expect((await getParam(a, STORE, 'P006')).safetyDays).not.toBe(orig.P006.safetyDays);
    expect(await recentStatus(a, up.id)).toBe('APPLIED');
  } finally {
    await restore(a, orig);
    await a.dispose();
    await b.dispose();
  }
});

test('AC-101（导入）：影响估算失败时只能重试或取消导入（计划员乙，“影响估算失败”开关）', async ({ page }) => {
  const b = await Api.login(PLANNER_B);
  const orig = await snapshot(b);
  await plannerSwitch(b.ctx, 'impact-estimate-failure', PLANNER_B.login, 'failing', true);
  try {
    await loginUi(page, PLANNER_B, '/imports');
    const up = await upload(page, '估算失败_e2e.csv', file(orig));
    expect(up.estimateFailed).toBe(true);
    await expect(page.getByRole('alert').filter({ hasText: '暂时无法估算这次导入的影响，参数没有生效。' })).toBeVisible();
    await expect(page.getByRole('button', { name: '重试' })).toBeVisible();
    await expect(page.getByRole('button', { name: '取消导入' })).toBeVisible();
    await expect(page.getByRole('button', { name: '确认导入' })).toHaveCount(0);
    expect(await snapshot(b)).toEqual(orig);
    await plannerSwitch(b.ctx, 'impact-estimate-failure', PLANNER_B.login, 'failing', false);
    await page.getByRole('button', { name: '重试' }).click();
    await expect(page.getByRole('region', { name: '导入影响预览' })).toBeVisible();
    await page.getByRole('button', { name: '取消导入' }).click();
    await expect(page.getByText('已取消导入。')).toBeVisible();
    expect(await snapshot(b)).toEqual(orig);
  } finally {
    await plannerSwitch(b.ctx, 'impact-estimate-failure', PLANNER_B.login, 'failing', false);
    await b.dispose();
  }
});

test('AC-102：预览时离开导入页先询问；站内跳转显示规定文字，刷新与关闭出现浏览器自带的离开询问；离开后为“未确认，未生效”', async ({ page, context }) => {
  const api = await Api.login();
  const orig = await snapshot(api);
  try {
    const v0 = await currentVersion(api);
    await loginUi(page, PLANNER_A, '/imports');
    await expect(page.getByText('离开本页视为取消').first()).toBeHidden();
    const up = await upload(page, '离开_e2e.csv', file(orig));
    await expect(page.getByRole('region', { name: '导入影响预览' })).toContainText('离开本页视为取消');

    // 站内跳转：选“取消”留在本页，预览不变
    const messages: string[] = [];
    page.once('dialog', (d) => {
      messages.push(d.message());
      void d.dismiss();
    });
    await page.getByRole('navigation', { name: '主导航' }).getByRole('link', { name: '计算批次' }).click();
    await expect.poll(() => messages.length).toBe(1);
    expect(messages[0]).toBe('离开将放弃本次导入，参数不会生效');
    await expect(page).toHaveURL(/\/imports/);
    await expect(page.getByRole('region', { name: '导入影响预览' })).toBeVisible();
    // 选“确定”离开
    page.once('dialog', (d) => void d.accept());
    await page.getByRole('navigation', { name: '主导航' }).getByRole('link', { name: '计算批次' }).click();
    await expect(page).toHaveURL(/\/batches/);
    expect(await recentStatus(api, up.id)).toBe('PENDING_CONFIRM');

    // 刷新：浏览器自带的离开询问（文字由浏览器决定，按产品负责人决定不检查文字）
    await page.goto('/imports');
    const up2 = await upload(page, '刷新_e2e.csv', file(orig));
    await expect(page.getByRole('region', { name: '导入影响预览' })).toBeVisible();
    await page.getByRole('region', { name: '导入影响预览' }).click({ position: { x: 5, y: 5 } });
    const types: string[] = [];
    page.once('dialog', (d) => {
      types.push(d.type());
      void d.accept();
    });
    await page.reload();
    expect(types).toEqual(['beforeunload']);
    expect(await recentStatus(api, up2.id)).toBe('PENDING_CONFIRM');

    // 关闭
    const p2 = await context.newPage();
    await p2.goto('/imports');
    await upload(p2, '关闭_e2e.csv', file(orig));
    await expect(p2.getByRole('region', { name: '导入影响预览' })).toBeVisible();
    await p2.getByRole('region', { name: '导入影响预览' }).click({ position: { x: 5, y: 5 } });
    const closing = new Promise<string>((resolve) => p2.once('dialog', (d) => {
      resolve(d.type());
      void d.accept();
    }));
    await p2.close({ runBeforeUnload: true });
    expect(await closing).toBe('beforeunload');

    expect(await snapshot(api)).toEqual(orig);
    expect(await currentVersion(api)).toBeGreaterThanOrEqual(v0);
    await page.goto('/imports');
    const row = page.getByRole('table', { name: '最近导入' }).locator('tbody tr').filter({ hasText: '离开_e2e.csv' }).first();
    await expect(row).toContainText('未确认，未生效');
    await expect(row).toContainText('看完影响预览后没有确认就离开了页面，视为取消');
  } finally {
    await restore(api, orig);
    await api.dispose();
  }
});
