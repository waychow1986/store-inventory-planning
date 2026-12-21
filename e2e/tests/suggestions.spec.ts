import { expect, test } from '@playwright/test';
import { Api, loginUi, triggerAndWait } from '../support/app';
import { checkEnv, PLANNER_A, PLANNER_B } from '../support/env';

test.beforeAll(() => checkEnv());

interface S {
  id: number;
  storeCode: string;
  productCode: string;
  moq: number;
  suggestedQty: number;
  status: string;
}

async function pending(api: Api, batchNo: string, store: string): Promise<S[]> {
  return (await api.json(`/api/suggestions?batchNo=${batchNo}&storeCode=${store}&status=PENDING&size=50`)).items;
}

test('AC14、AC15、AC21、AC-103、AC-104：默认最近成功批次、筛选、调整与记录、确认、批量确认、较早批次只读', async ({ page }) => {
  const api = await Api.login();
  const older = await triggerAndWait(api);
  const latest = await triggerAndWait(api);
  await loginUi(page, PLANNER_A, '/suggestions');
  await expect(page.getByLabel('批次')).toHaveValue(latest);
  const table = page.getByRole('table', { name: '补货建议' });
  await expect(table.locator('tbody tr').first()).toBeVisible();

  // 筛选：门店 + 商品 + 状态
  await page.getByLabel('门店', { exact: true }).selectOption('S005');
  await page.getByRole('textbox', { name: '商品' }).fill('P01');
  await page.getByRole('button', { name: '查询' }).click();
  await expect(page).toHaveURL(/store=S005/);
  const rows = table.locator('tbody tr');
  await expect(rows).toHaveCount(10);
  for (const t of await rows.allInnerTexts()) {
    expect(t).toContain('S005');
    expect(t).toMatch(/P01\d/);
  }

  const list = await pending(api, latest, 'S005');
  const withMoq = list.find((s) => s.moq >= 6 && s.productCode.startsWith('P01'))!;
  const key = `${withMoq.storeCode}-${withMoq.productCode}`;
  // AC15：不合规不保存
  await page.getByRole('button', { name: `调整 ${key}` }).click();
  const dlg = page.getByRole('dialog', { name: '调整数量' });
  for (const [v, msg] of [
    ['1.5', '调整后数量必须是整数'],
    ['-1', '调整后数量不能为负数'],
    [String(withMoq.moq - 1), `调整后数量需为 0 或不小于最小起订量 ${withMoq.moq}`],
  ]) {
    await dlg.getByRole('textbox', { name: '调整后数量' }).fill(v);
    await dlg.getByRole('button', { name: '保存' }).click();
    await expect(dlg.getByRole('alert')).toContainText(msg);
  }
  const newQty = withMoq.suggestedQty + withMoq.moq;
  await dlg.getByRole('textbox', { name: '调整后数量' }).fill(String(newQty));
  await dlg.getByRole('button', { name: '保存' }).click();
  const row = table.locator('tbody tr').filter({ has: page.getByRole('button', { name: `记录 ${key}` }) });
  await expect(row).toContainText('已调整');
  await expect(row.locator('.strike')).toHaveText(String(withMoq.suggestedQty));
  await expect(row).toContainText(String(newQty));
  // AC21：调整记录
  await page.getByRole('button', { name: `记录 ${key}` }).click();
  const log = page.getByRole('table', { name: '调整记录' });
  await expect(log.locator('tbody tr').first()).toContainText(PLANNER_A.name);
  await expect(log.locator('tbody tr').first()).toContainText(String(withMoq.suggestedQty));
  await expect(log.locator('tbody tr').first()).toContainText(String(newQty));
  await page.getByRole('button', { name: '关闭' }).click();
  // 确认后不能再调整
  await page.getByRole('button', { name: `确认 ${key}` }).click();
  const cd = page.getByRole('dialog', { name: '确认补货建议' });
  await expect(cd).toContainText('确认后不能再调整。确认只标记状态，不会下发采购单或调拨单。');
  await expect(cd).toContainText(`（调整后，原建议 ${withMoq.suggestedQty}）`);
  await cd.getByRole('button', { name: '确认' }).click();
  await expect(row).toContainText('已确认');
  await expect(page.getByRole('button', { name: `调整 ${key}` })).toHaveCount(0);
  await expect(page.getByRole('checkbox', { name: `选择 ${key}` })).toBeDisabled();

  // AC-103：勾选多条批量确认
  const others = list.filter((s) => s.id !== withMoq.id && s.productCode.startsWith('P01')).slice(0, 2);
  for (const o of others) await page.getByRole('checkbox', { name: `选择 ${o.storeCode}-${o.productCode}` }).check();
  await page.getByRole('button', { name: '批量确认（2）' }).click();
  await page.getByRole('dialog', { name: '确认补货建议' }).getByRole('button', { name: '确认' }).click();
  for (const o of others) {
    await expect(table.locator('tbody tr').filter({ has: page.getByRole('button', { name: `记录 ${o.storeCode}-${o.productCode}` }) })).toContainText('已确认');
  }
  const after = await api.json(`/api/suggestions?batchNo=${latest}&storeCode=S005&status=CONFIRMED&size=50`);
  const ids = after.items.map((s: S) => s.id);
  for (const o of others) expect(ids).toContain(o.id);

  // AC14：切换到较早批次；AC-104：只读，导出仍可用
  await page.getByLabel('批次').selectOption(older);
  await expect(page.getByRole('alert')).toContainText('这是较早的批次');
  await expect(page.getByRole('alert')).toContainText('只能查看和导出，不能确认或调整');
  await expect(page.getByRole('checkbox')).toHaveCount(0);
  await expect(page.getByRole('button', { name: /^确认 / })).toHaveCount(0);
  await expect(page.getByRole('button', { name: /^调整 / })).toHaveCount(0);
  await expect(page.getByRole('button', { name: '导出 Excel' })).toBeEnabled();
  await api.dispose();
});

test('AC-108：两个页面打开同一条建议，一方先确认后另一方再调整或确认不生效', async ({ browser }) => {
  const api = await Api.login();
  const latest = await triggerAndWait(api);
  const target = (await pending(api, latest, 'S004')).find((s) => s.moq === 0) ?? (await pending(api, latest, 'S004'))[0];
  const key = `${target.storeCode}-${target.productCode}`;
  const ctxA = await browser.newContext();
  const ctxB = await browser.newContext();
  const a = await ctxA.newPage();
  const b = await ctxB.newPage();
  await loginUi(a, PLANNER_A, `/suggestions?store=S004`);
  await loginUi(b, PLANNER_B, `/suggestions?store=S004`);
  await a.getByRole('button', { name: `确认 ${key}` }).click();
  await a.getByRole('dialog', { name: '确认补货建议' }).getByRole('button', { name: '确认' }).click();
  await expect(a.getByRole('table', { name: '补货建议' }).locator('tbody tr').filter({ has: a.getByRole('button', { name: `记录 ${key}` }) })).toContainText('已确认');
  await b.getByRole('button', { name: `调整 ${key}` }).click();
  await b.getByRole('dialog', { name: '调整数量' }).getByRole('textbox', { name: '调整后数量' }).fill(String(target.suggestedQty + 10));
  await b.getByRole('dialog', { name: '调整数量' }).getByRole('button', { name: '保存' }).click();
  await expect(b.getByText('这条建议已确认，不能再调整')).toBeVisible();
  const log = await api.json(`/api/suggestions/${target.id}/adjustments`);
  expect(log.confirmedByName).toBe(PLANNER_A.name);
  expect(log.adjustments).toHaveLength(0);
  const s = (await api.json(`/api/suggestions?batchNo=${latest}&storeCode=S004&size=50`)).items.find((x: S) => x.id === target.id);
  expect(s.confirmedQty).toBe(target.suggestedQty);
  await ctxA.close();
  await ctxB.close();
  await api.dispose();
});

test('AC-109：地址中带不存在的批次号时提示“批次不存在”，不显示其他批次的建议', async ({ page }) => {
  await loginUi(page, PLANNER_A, '/suggestions?batch=20990101-99');
  await expect(page.getByRole('alert')).toContainText('批次不存在');
  await expect(page.getByRole('table', { name: '补货建议' })).toHaveCount(0);
});
