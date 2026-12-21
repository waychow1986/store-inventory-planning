import { expect, test } from '@playwright/test';
import { Api, findBatch, loginUi, pageOfBatch, setHold, support, triggerBatch, triggerHeldBatch, waitBatch, waitNoActive, type BatchJson } from '../support/app';
import { checkEnv } from '../support/env';

test.beforeAll(() => checkEnv());

/** 业务时区下精确到秒的显示，如 2026-12-20 10:32:05（独立于页面代码计算）。 */
function shanghaiSeconds(iso: string): string {
  return new Intl.DateTimeFormat('sv-SE', {
    timeZone: 'Asia/Shanghai',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  }).format(new Date(iso));
}

function nextShanghaiTwoAm(now = new Date()): Date {
  const sh = new Date(now.getTime() + 8 * 3600_000);
  const target = new Date(Date.UTC(sh.getUTCFullYear(), sh.getUTCMonth(), sh.getUTCDate(), 2, 0, 0) - 8 * 3600_000);
  return target.getTime() > now.getTime() ? target : new Date(target.getTime() + 24 * 3600_000);
}

test('AC7：定时任务在 PowerJob 中已注册，下一次触发为北京时间 02:00；经 PowerJob 派发后出现“定时”批次', async ({ page }) => {
  const api = await Api.login();
  await expect.poll(async () => (await api.json('/api/schedule')).registered, { timeout: 120_000 }).toBe(true);
  const s = await api.json('/api/schedule');
  expect(s.enabled).toBe(true);
  expect(s.description).toBe('每天 02:00 自动计算');
  expect(s.nextTriggerAt).toMatch(/T02:00:00\+08:00$/);
  expect(new Date(s.nextTriggerAt).getTime()).toBe(nextShanghaiTwoAm().getTime());

  await waitNoActive(api);
  const before = new Set((await api.json<{ items: BatchJson[] }>('/api/batches?size=200')).items.map((b) => b.batchNo));
  await support(api.ctx, 'POST', 'scheduled-trigger');
  let created: BatchJson | undefined;
  await expect
    .poll(
      async () => {
        created = (await api.json<{ items: BatchJson[] }>('/api/batches?size=200')).items.find((b) => !before.has(b.batchNo) && b.triggerType === 'SCHEDULED');
        return created?.batchNo ?? null;
      },
      { timeout: 120_000, intervals: [2000] },
    )
    .not.toBeNull();
  await waitBatch(api, created!.batchNo, 'SUCCEEDED');
  await loginUi(page, undefined, '/batches');
  const row = page.getByRole('table', { name: '计算批次' }).locator('tr', { hasText: created!.batchNo });
  await expect(row).toContainText('定时');
  await expect(row).toContainText('成功');
  await expect(page.getByText('定时计算：每天 02:00 自动计算。')).toBeVisible();
  await api.dispose();
});

test('AC8、AC9：手动触发先确认，列表立即出现排队中的批次，状态自动刷新为成功并显示各项信息', async ({ page }) => {
  const api = await Api.login();
  await waitNoActive(api);
  await loginUi(page, undefined, '/batches');
  await page.getByRole('button', { name: '手动触发计算' }).click();
  const dialog = page.getByRole('dialog', { name: '手动触发计算' });
  const preview = await api.json('/api/batches/trigger-preview');
  await expect(dialog).toContainText(`v${preview.currentParamVersion}`);
  await expect(dialog).toContainText(`${preview.missingParamCount} 个门店商品，不参与计算`);
  await dialog.getByRole('button', { name: '开始计算' }).click();
  const created = page.getByText(/已创建批次 \d{8}-\d{2,}，正在后台计算/);
  await expect(created).toBeVisible();
  // 批次号取自提示：列表可能还没刷新，第一行仍是之前的批次
  const batchNo = (await created.innerText()).match(/\d{8}-\d{2,}/)![0];
  const table = page.getByRole('table', { name: '计算批次' });
  const first = table.locator('tbody tr').first();
  await expect(first.locator('td').first()).toHaveText(batchNo);
  await expect(first).toContainText('手动');
  // 不点刷新，10 秒自动刷新后显示成功
  await expect(first).toContainText('成功', { timeout: 60_000 });
  const b = await findBatch(api, batchNo);
  // AC9：每一列与接口返回值一致（时间按业务时区 Asia/Shanghai、精确到秒显示）
  const cells = first.locator('td');
  await expect(cells.nth(1)).toHaveText(`手动 · ${b.triggeredByName}`);
  await expect(cells.nth(2)).toHaveText('成功');
  expect(b.startedAt).toBeTruthy();
  expect(b.completedAt).toBeTruthy();
  await expect(cells.nth(3)).toHaveText(shanghaiSeconds(b.startedAt!));
  await expect(cells.nth(4)).toHaveText(shanghaiSeconds(b.completedAt!));
  await expect(cells.nth(5)).toHaveText(`v${b.paramVersionNo}`);
  expect(b.missingParamCount).not.toBeNull();
  await expect(cells.nth(6)).toHaveText(String(b.missingParamCount));
  await expect(cells.nth(7)).toHaveText(String(b.suggestionCount));
  await expect(first.getByRole('link', { name: `查看建议 ${batchNo}` })).toBeVisible();
  await api.dispose();
});

test('AC18、AC-101、AC-102：已有批次在计算时手动触发被拒、定时记“已跳过”；超时判失败，迟到结果不写入', async ({ page }) => {
  const api = await Api.login();
  try {
    // 确认该批确实被暂停开关挡在“计算中”（同一队列上可能有不遵守开关的消费者）
    const { batchNo: no } = await triggerHeldBatch(api);
    await waitBatch(api, no, 'RUNNING', 60_000);
    await loginUi(page, undefined, '/batches');
    await expect(page.getByRole('status', { name: '活动批次' })).toContainText(no);
    const count = (await api.json('/api/batches')).total;
    await page.getByRole('button', { name: '手动触发计算' }).click();
    await expect(page.getByRole('alert')).toContainText('已有批次在计算');
    expect((await api.json('/api/batches')).total).toBe(count);
    expect((await api.post('/api/batches', {})).status()).toBe(409);

    await support(api.ctx, 'POST', 'scheduled-trigger');
    await expect
      .poll(async () => (await api.json<{ items: BatchJson[] }>('/api/batches?size=50')).items.find((b) => b.status === 'SKIPPED' && b.skippedNote?.includes(no))?.triggerType ?? null, {
        timeout: 120_000,
        intervals: [2000],
      })
      .toBe('SCHEDULED');
    await page.getByRole('button', { name: '刷新' }).click();
    const skipped = page.getByRole('table', { name: '计算批次' }).locator('tr', { hasText: `批次 ${no} 仍在计算，本次定时计算未执行` });
    await expect(skipped).toContainText('已跳过');
    await expect(skipped).toContainText('定时');

    await support(api.ctx, 'POST', `batches/${no}/age`, { minutes: 31 });
    const failed = await waitBatch(api, no, 'FAILED', 60_000);
    expect(failed.failureReason).toBe('计算超时未完成，本批没有产生补货建议，请重新触发计算');
    await setHold(api.ctx, false);
    await page.waitForTimeout(5000);
    expect((await findBatch(api, no)).status).toBe('FAILED');
    const ok = await api.json<{ batchNo: string }[]>('/api/batches/successful');
    expect(ok.find((b) => b.batchNo === no)).toBeUndefined();
    await page.getByRole('button', { name: '刷新' }).click();
    // 开始时间被调早 31 分钟后，重复执行积累的较新批次可能把它挤到后面的页：按接口算出所在页，逐页翻过去
    const targetPage = await pageOfBatch(api, no, 20);
    for (let p = 2; p <= targetPage; p++) {
      await page.getByRole('navigation', { name: '分页' }).getByRole('link', { name: `第 ${p} 页` }).click();
      await expect(page.getByRole('navigation', { name: '分页' }).locator('[aria-current="page"]')).toHaveText(String(p));
    }
    await expect(page.getByRole('table', { name: '计算批次' }).locator('tbody tr').filter({ has: page.getByRole('cell', { name: no, exact: true }) })).toContainText('计算超时未完成');
    // 失败批次不占名额，可立即重新触发
    const again = await triggerBatch(api);
    await waitBatch(api, again, 'SUCCEEDED');
  } finally {
    await setHold(api.ctx, false);
    await api.dispose();
  }
});
