import { expect, test } from '@playwright/test';
import ExcelJS from 'exceljs';
import { Api, loginUi, support, triggerAndWait } from '../support/app';
import { checkEnv, PLANNER_A } from '../support/env';

test.beforeAll(() => checkEnv());

const STATUS: Record<string, string> = { PENDING: '待确认', ADJUSTED: '已调整', CONFIRMED: '已确认' };

test('AC16：按当前批次与筛选导出，链接 1 小时内可下载且与页面一致；未登录先登录后继续；过期显示失效', async ({ page, browser }) => {
  const api = await Api.login();
  const batchNo = await triggerAndWait(api);
  const first = (await api.json(`/api/suggestions?batchNo=${batchNo}&storeCode=S002&size=1`)).items[0];
  await api.put(`/api/suggestions/${first.id}/adjustment`, { quantity: first.suggestedQty + first.moq + 1 });

  await loginUi(page, PLANNER_A, `/suggestions?batch=${batchNo}&store=S002`);
  await expect(page.getByRole('table', { name: '补货建议' }).locator('tbody tr').first()).toBeVisible();
  await page.getByRole('button', { name: '导出 Excel' }).click();
  const dialog = page.getByRole('dialog', { name: '导出补货建议' });
  await expect(dialog).toContainText(`补货建议_${batchNo}_S002.xlsx`);
  await expect(dialog).toContainText('门店 S002');
  await expect(dialog).toContainText('1 小时');
  const href = await dialog.getByRole('link', { name: '下载文件' }).getAttribute('href');
  expect(href).toMatch(/^\/exports\/[0-9a-f-]{36}$/);
  const [download] = await Promise.all([page.waitForEvent('download'), dialog.getByRole('link', { name: '下载文件' }).click()]);
  expect(download.suggestedFilename()).toBe(`补货建议_${batchNo}_S002.xlsx`);

  const wb = new ExcelJS.Workbook();
  await wb.xlsx.readFile(await download.path());
  const ws = wb.worksheets[0];
  expect(ws.getCell('B1').value).toBe(batchNo);
  expect(String(ws.getCell('B3').value)).toContain('门店 S002');
  expect(ws.getCell('B4').value).toBe(PLANNER_A.name);
  expect((ws.getRow(7).values as unknown[]).slice(1)).toEqual([
    '门店编码', '门店名称', '商品编码', '商品名称', '当前库存', '建议库存', '建议补货量', '调整后数量', '状态', '日均预测需求', '安全库存天数', '补货周期', '最小起订量',
  ]);
  const pageData = (await api.json(`/api/suggestions?batchNo=${batchNo}&storeCode=S002&size=200`)).items;
  const fileRows: unknown[][] = [];
  ws.eachRow((r, n) => {
    if (n > 7) fileRows.push((r.values as unknown[]).slice(1));
  });
  expect(fileRows).toHaveLength(pageData.length);
  pageData.forEach((s: any, i: number) => {
    const r = fileRows[i];
    expect([r[0], r[2], r[4], r[5], r[6], r[7] ?? null, r[8]]).toEqual([
      s.storeCode, s.productCode, s.currentStock, s.suggestedStock, s.suggestedQty, s.adjustedQty, STATUS[s.status],
    ]);
    expect(Number(r[9]).toFixed(2)).toBe(s.avgDailyDemand);
  });

  // 未登录打开链接：先到登录页，登录后继续下载
  const anon = await browser.newContext({ acceptDownloads: true });
  const p2 = await anon.newPage();
  await p2.goto(href!);
  await expect(p2).toHaveURL(/\/login\?returnTo=%2Fexports%2F/);
  await p2.getByRole('textbox', { name: '账号' }).fill(PLANNER_A.login);
  await p2.getByLabel('密码').fill(PLANNER_A.password());
  const [d2] = await Promise.all([p2.waitForEvent('download'), p2.getByRole('button', { name: '登录' }).click()]);
  expect(d2.suggestedFilename()).toBe(`补货建议_${batchNo}_S002.xlsx`);
  await anon.close();

  // 超过 1 小时：显示“下载链接已失效”
  await support(api.ctx, 'POST', `exports/${href!.split('/').pop()}/expire`);
  await page.goto(href!);
  await expect(page.getByRole('heading', { name: '下载链接已失效' })).toBeVisible();
  await expect(page.getByRole('link', { name: '去补货建议页' })).toBeVisible();
  const file = await api.get(`/api${href}/file`);
  expect(file.status()).toBe(410);
  await api.dispose();
});
