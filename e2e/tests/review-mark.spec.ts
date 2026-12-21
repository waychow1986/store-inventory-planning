import { expect, test, type Page } from '@playwright/test';
import ExcelJS from 'exceljs';
import { Api, getParam, latestSuccessful, loginUi, setParam, triggerAndWait, type ParamValues } from '../support/app';
import { checkEnv, PLANNER_A } from '../support/env';

/**
 * Feature 002 “参数已变，建议复核”：只对本用例在最近成功批次中自己处理的 S010-P011～P020 断言（计划 7.6）。
 * P011 已确认后改参数（有标记）；P012 已确认、参数不改（无标记）；P013 已调整后改参数（无标记）；
 * P014 待确认、改参数（无标记）；P015 先改参数后确认（AC-104，有标记）；P016 已确认后改回原值（意图假设 7，有标记）。
 */
const STORE = 'S010';
const PRODUCTS = ['P011', 'P012', 'P013', 'P014', 'P015', 'P016'];
const REVIEW = '参数已变，建议复核';

test.beforeAll(() => checkEnv());

interface Sug {
  id: number;
  productCode: string;
  status: string;
  suggestedQty: number;
  confirmedQty: number | null;
  moq: number;
  review: { batchParamVersion: number; latestChange: { versionNo: number; changedByName: string }; currentSameAsBatch: boolean } | null;
}

function values(p: { safetyDays: number | null; cycleDays: number | null; moq: number | null }): ParamValues {
  return { safetyDays: p.safetyDays!, cycleDays: p.cycleDays!, moq: p.moq! };
}

async function sugs(api: Api, batchNo: string, extra = '') {
  const d = await api.json<{ items: Sug[] }>(`/api/suggestions?batchNo=${batchNo}&storeCode=${STORE}&size=200${extra}`);
  const m: Record<string, Sug> = {};
  for (const s of d.items) m[s.productCode] = s;
  return m;
}

/** 点“导出 Excel”并下载；下载链接会打开下载页，下载后回到原页面。 */
async function exportAndDownload(page: Page) {
  const back = page.url();
  await page.getByRole('button', { name: '导出 Excel' }).click();
  const dialog = page.getByRole('dialog', { name: '导出补货建议' });
  const [dl] = await Promise.all([page.waitForEvent('download'), dialog.getByRole('link', { name: '下载文件' }).click()]);
  const wb = new ExcelJS.Workbook();
  await wb.xlsx.readFile(await dl.path());
  await page.goto(back);
  await expect(page.getByRole('table', { name: '补货建议' }).locator('tbody tr').first()).toBeVisible();
  return { ws: wb.worksheets[0] };
}

function rows(ws: ExcelJS.Worksheet, skip: number[] = []) {
  const out: string[] = [];
  ws.eachRow((r, n) => {
    if (!skip.includes(n)) out.push(JSON.stringify((r.values as unknown[]).slice(1)));
  });
  return out;
}

/** 建立场景；最近成功批次在中途被同时运行的用例换掉时返回 null（调用方重做，计划 K-3）。 */
async function scenario(api: Api, page: Page, orig: Record<string, ParamValues>) {
  const no = await triggerAndWait(api);
  let s = await sugs(api, no);
  await api.post(`/api/suggestions/${s.P011.id}/confirmation`);
  await api.post(`/api/suggestions/${s.P012.id}/confirmation`);
  await api.post(`/api/suggestions/${s.P016.id}/confirmation`);
  await api.put(`/api/suggestions/${s.P013.id}/adjustment`, { quantity: s.P013.suggestedQty + s.P013.moq + 3 });

  // 修改参数前导出一次（只按门店 S010），用于和之后的导出逐格比较
  await page.goto(`/suggestions?batch=${no}&store=${STORE}`);
  await expect(page.getByRole('table', { name: '补货建议' }).locator('tbody tr').first()).toBeVisible();
  const before = await exportAndDownload(page);

  for (const p of ['P011', 'P013', 'P014', 'P015']) await setParam(api, STORE, p, { ...orig[p], moq: orig[p].moq + 11 });
  await setParam(api, STORE, 'P016', { ...orig.P016, moq: orig.P016.moq + 11 });
  await setParam(api, STORE, 'P016', orig.P016);
  s = await sugs(api, no);
  await api.post(`/api/suggestions/${s.P015.id}/confirmation`);
  if ((await latestSuccessful(api)) !== no) return null;
  return { no, before };
}

test('AC14、AC15、AC-103、AC-104、AC-109、AC-110：最近成功批次中参数改过的已确认建议显示复核标记；条数、只看这些、悬停说明、参数历史；导出不带标记', async ({ page }) => {
  const api = await Api.login();
  const orig: Record<string, ParamValues> = {};
  for (const p of PRODUCTS) orig[p] = values(await getParam(api, STORE, p));
  try {
    await loginUi(page);
    let ctx: Awaited<ReturnType<typeof scenario>> = null;
    for (let i = 0; i < 3 && !ctx; i++) ctx = await scenario(api, page, orig);
    expect(ctx, '最近成功批次被同时运行的用例连续换掉 3 次').not.toBeNull();
    const { no, before } = ctx!;

    // 接口：有无标记、确认数量与状态不变
    const s = await sugs(api, no);
    expect(s.P011.review).not.toBeNull();
    expect(s.P011.status).toBe('CONFIRMED');
    expect(s.P011.confirmedQty).toBe(s.P011.suggestedQty);
    expect(s.P015.review).not.toBeNull();
    expect(s.P016.review?.currentSameAsBatch).toBe(true);
    expect(s.P012.review).toBeNull();
    expect(s.P013.review).toBeNull();
    expect(s.P014.review).toBeNull();

    // 页面：标记、悬停说明、参数历史入口
    await page.goto(`/suggestions?batch=${no}&store=${STORE}`);
    const table = page.getByRole('table', { name: '补货建议' });
    const row = (p: string) => table.locator('tbody tr').filter({ hasText: `${STORE} ` }).filter({ hasText: p });
    await expect(row('P011')).toContainText(REVIEW);
    await expect(row('P011')).toContainText('已确认');
    await expect(row('P015')).toContainText(REVIEW);
    for (const p of ['P012', 'P013', 'P014']) await expect(row(p)).not.toContainText(REVIEW);
    // LF-015：标记在状态标签右侧（同一行），常见桌面宽度下不另起一行
    for (const width of [1366, 1440, 1920]) {
      await page.setViewportSize({ width, height: 900 });
      const tag = await row('P011').locator('td.status-cell .tag').boundingBox();
      const mark = await row('P011').locator('td.status-cell .review').boundingBox();
      expect(tag && mark, `宽 ${width}：状态标签与复核标记都可见`).toBeTruthy();
      expect(Math.abs(mark!.y + mark!.height / 2 - (tag!.y + tag!.height / 2)), `宽 ${width}：复核标记与状态标签在同一行`).toBeLessThan(4);
      expect(mark!.x, `宽 ${width}：复核标记在状态标签右侧`).toBeGreaterThanOrEqual(tag!.x + tag!.width);
    }
    await page.setViewportSize({ width: 1366, height: 900 });
    await row('P011').getByText(REVIEW).hover();
    const tip = page.getByRole('tooltip');
    await expect(tip).toContainText(`本批使用参数版本 v${s.P011.review!.batchParamVersion}`);
    await expect(tip).toContainText(`v${s.P011.review!.latestChange.versionNo}`);
    await expect(tip).toContainText(PLANNER_A.name);
    await expect(tip).toContainText('单条保存');
    await row('P016').getByText(REVIEW).hover();
    await expect(page.getByRole('tooltip')).toContainText('仍算修改过');
    await row('P011').getByRole('button', { name: `参数历史 ${STORE}-P011` }).click();
    await expect(page.getByRole('table', { name: '修改历史' })).toBeVisible();
    await page.getByRole('button', { name: '关闭', exact: true }).click();

    // 条数与“只看这些”：包含本用例带标记的、不包含本用例无标记的
    const ov = await api.json<{ batch: { reviewCount: number } }>(`/api/suggestions/overview?batchNo=${no}`);
    expect(ov.batch.reviewCount).toBeGreaterThanOrEqual(3);
    await page.getByRole('button', { name: '只看这些' }).click();
    await expect(page).toHaveURL(/review=1/);
    await expect(page.getByRole('checkbox', { name: '只看参数已变、建议复核的' })).toBeChecked();
    await page.getByLabel('门店').selectOption(STORE);
    await page.getByRole('button', { name: '查询' }).click();
    await expect(row('P011')).toBeVisible();
    await expect(row('P015')).toBeVisible();
    for (const p of ['P012', 'P013', 'P014']) await expect(row(p)).toHaveCount(0);

    // AC-110：勾选复核筛选后导出，只含带标记的，第 3 行写明筛选条件，各行无标记
    const reviewExport = await exportAndDownload(page);
    expect(String(reviewExport.ws.getCell('B3').value)).toContain(REVIEW);
    const listed = await sugs(api, no, '&reviewNeeded=true');
    const dataRows: string[] = [];
    reviewExport.ws.eachRow((r, n) => {
      if (n > 7) dataRows.push(String(r.getCell(3).value));
    });
    expect(dataRows.sort()).toEqual(Object.keys(listed).sort());
    expect(dataRows).toContain('P011');
    expect(dataRows).not.toContain('P012');
    reviewExport.ws.eachRow((r, n) => {
      if (n > 7) expect(JSON.stringify(r.values)).not.toContain(REVIEW);
    });

    // AC14：不勾选复核筛选的导出与修改参数前一致（除导出时间行）
    await page.getByRole('button', { name: '重置' }).click();
    await expect(page).not.toHaveURL(/review=1/);
    await expect(page.getByRole('checkbox', { name: '只看参数已变、建议复核的' })).not.toBeChecked();
    await page.getByLabel('门店').selectOption(STORE);
    await page.getByRole('button', { name: '查询' }).click();
    await expect(page).toHaveURL(new RegExp(`store=${STORE}`));
    const after = await exportAndDownload(page);
    // P015 在导出之后才确认（AC-104 场景），状态列按设计不同；其余各格一致（第 5 行为导出时间）
    const stable = (ws: ExcelJS.Worksheet) => rows(ws, [5]).filter((r) => !r.includes('"P015"'));
    expect(stable(after.ws)).toEqual(stable(before.ws));
    expect(rows(after.ws).join('')).not.toContain(REVIEW);

    // AC-109：取值不合要求
    const bad = await api.get(`/api/suggestions?batchNo=${no}&reviewNeeded=1`);
    expect(bad.status()).toBe(400);
    expect((await bad.json()).param).toBe('reviewNeeded');

    // AC15、AC-103：新的批次成功后，原批次成为较早批次，不显示标记、条数与勾选项
    const newer = await triggerAndWait(api);
    expect(newer).not.toBe(no);
    const older = await api.get(`/api/suggestions?batchNo=${no}&reviewNeeded=true`);
    expect(older.status()).toBe(400);
    expect((await older.json()).param).toBe('reviewNeeded');
    expect((await sugs(api, no)).P011.review).toBeNull();
    await page.goto(`/suggestions?batch=${no}&store=${STORE}`);
    await expect(page.getByRole('alert')).toContainText('较早批次不显示“参数已变，建议复核”');
    await expect(table.locator('tbody tr').first()).toBeVisible();
    await expect(table).not.toContainText(REVIEW);
    await expect(page.getByRole('button', { name: '只看这些' })).toHaveCount(0);
    await expect(page.getByRole('checkbox', { name: '只看参数已变、建议复核的' })).toHaveCount(0);
  } finally {
    for (const p of PRODUCTS) await setParam(api, STORE, p, orig[p]);
    await api.dispose();
  }
});
