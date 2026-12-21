import { expect, test } from '@playwright/test';
import {
  Api,
  findBatch,
  getParam,
  loginUi,
  setHold,
  setParam,
  support,
  triggerAndWait,
  triggerHeldBatch,
  waitBatch,
  waitNoActive,
  type ParamValues,
} from '../support/app';
import { checkEnv, PLANNER_A } from '../support/env';

/** Feature 002 事后追溯：只修改门店 S010 的 P021～P025（计划 7.6）。 */
const STORE = 'S010';

test.beforeAll(() => checkEnv());

function values(p: { safetyDays: number | null; cycleDays: number | null; moq: number | null }): ParamValues {
  return { safetyDays: p.safetyDays!, cycleDays: p.cycleDays!, moq: p.moq! };
}

interface History {
  versionNo: number;
  firstUse: { kind: string; batchNo: string | null; batchStatus: string | null };
}

async function history(api: Api, product: string) {
  return api.json<History[]>(`/api/params/${STORE}/${product}/history`);
}

test('AC12、AC13：保存后“尚未被计算批次使用”，之后新建的第一批用上；两批之间连续改两次，较早那条为已被替代', async ({ page }) => {
  const api = await Api.login();
  const orig = await getParam(api, STORE, 'P021');
  try {
    await waitNoActive(api);
    const first = await setParam(api, STORE, 'P021', { ...values(orig), moq: orig.moq! + 7 });
    const second = await setParam(api, STORE, 'P021', { ...values(orig), moq: orig.moq! + 8 });
    let h = await history(api, 'P021');
    expect(h[0]).toMatchObject({ versionNo: second.versionAfter, firstUse: { kind: 'NOT_YET_USED' } });
    expect(h[1]).toMatchObject({ versionNo: first.versionAfter, firstUse: { kind: 'SUPERSEDED' } });

    await loginUi(page);
    await page.getByLabel('门店').selectOption(STORE);
    await page.getByRole('textbox', { name: '商品' }).fill('P021');
    await page.getByRole('button', { name: '查询' }).click();
    await page.getByRole('button', { name: `历史 ${STORE}-P021` }).click();
    const table = page.getByRole('table', { name: '修改历史' });
    await expect(table.locator('thead')).toContainText('首次用上的批次');
    await expect(table.locator('tbody tr').nth(0)).toContainText('尚未被计算批次使用');
    await expect(table.locator('tbody tr').nth(1)).toContainText('未被任何批次使用（已被后续修改替代）');
    await page.getByRole('button', { name: '关闭', exact: true }).click();

    const no = await triggerAndWait(api);
    const b = await findBatch(api, no);
    h = await history(api, 'P021');
    if (b.paramVersionNo! >= second.versionAfter && h[0].firstUse.batchNo !== no) {
      // 同时运行的用例在两次查询之间新建了更早的批次（K-3）：只要求用上的是锁定版本不早于该修改的最早批次
      expect(h[0].firstUse.kind).toBe('USED');
    } else {
      expect(h[0].firstUse).toEqual({ kind: 'USED', batchNo: no, batchStatus: 'SUCCEEDED' });
    }
    expect(h[1].firstUse.kind).toBe('SUPERSEDED');

    await page.getByRole('button', { name: `历史 ${STORE}-P021` }).click();
    await expect(table.locator('tbody tr').nth(0)).toContainText(h[0].firstUse.batchNo!);
    await expect(table.locator('tbody tr').nth(0)).toContainText('成功');
    await expect(table.locator('tbody tr').nth(0).getByRole('link', { name: h[0].firstUse.batchNo! })).toHaveAttribute('href', '/batches');
  } finally {
    await setParam(api, STORE, 'P021', values(orig));
    await api.dispose();
  }
});

test('AC-106、AC11：首次被计算中的批次用上时显示“计算中”，该批超时失败后显示“失败”与说明；批次页与建议概要显示参数版本', async ({ page }) => {
  const api = await Api.login();
  const orig = await getParam(api, STORE, 'P022');
  try {
    // 先保存再触发；该批没有被暂停开关挡住（同一队列上可能有不遵守开关的消费者）时，换一个值重新保存再触发
    let saved: { versionAfter: number } = { versionAfter: -1 };
    const { batchNo: no } = await triggerHeldBatch(api, async (attempt) => {
      saved = await setParam(api, STORE, 'P022', { ...values(orig), moq: orig.moq! + 5 + attempt });
    });
    await waitBatch(api, no, 'RUNNING', 60_000);
    let h = await history(api, 'P022');
    expect(h[0].versionNo).toBe(saved.versionAfter);
    expect(h[0].firstUse).toEqual({ kind: 'USED', batchNo: no, batchStatus: 'RUNNING' });

    await loginUi(page);
    await page.getByLabel('门店').selectOption(STORE);
    await page.getByRole('textbox', { name: '商品' }).fill('P022');
    await page.getByRole('button', { name: '查询' }).click();
    await page.getByRole('button', { name: `历史 ${STORE}-P022` }).click();
    const row = page.getByRole('table', { name: '修改历史' }).locator('tbody tr').first();
    await expect(row).toContainText(no);
    await expect(row).toContainText('计算中');
    await page.getByRole('button', { name: '关闭', exact: true }).click();

    // 让该批超时失败
    await support(api.ctx, 'POST', `batches/${no}/age`, { minutes: 31 });
    await waitBatch(api, no, 'FAILED', 90_000);
    await setHold(api.ctx, false);
    h = await history(api, 'P022');
    expect(h[0].firstUse).toEqual({ kind: 'USED', batchNo: no, batchStatus: 'FAILED' });
    await page.getByRole('button', { name: `历史 ${STORE}-P022` }).click();
    await expect(row).toContainText('失败');
    await expect(row).toContainText('该批失败，没有产生补货建议');
    await page.getByRole('button', { name: '关闭', exact: true }).click();

    // AC11：批次页与补货建议概要显示该批使用的参数版本
    const ok = await triggerAndWait(api);
    const b = await findBatch(api, ok);
    await page.goto('/batches');
    await expect(page.getByRole('table').locator('tbody tr').filter({ hasText: ok }).first()).toContainText(`v${b.paramVersionNo}`);
    await page.goto(`/suggestions?batch=${ok}`);
    await expect(page.locator('.stats').first()).toContainText(`v${b.paramVersionNo}`);
  } finally {
    await setHold(api.ctx, false);
    await setParam(api, STORE, 'P022', values(orig));
    await api.dispose();
  }
});

test('AC-105：本次上线前已有的修改记录同样显示首次用上的批次', async () => {
  const api = await Api.login(PLANNER_A);
  try {
    for (const [s, p] of [['S009', 'P028'], ['S009', 'P026'], ['S008', 'P020']]) {
      const h = await api.json<History[]>(`/api/params/${s}/${p}/history`);
      for (const e of h) expect(['USED', 'NOT_YET_USED', 'SUPERSEDED']).toContain(e.firstUse.kind);
    }
  } finally {
    await api.dispose();
  }
});
