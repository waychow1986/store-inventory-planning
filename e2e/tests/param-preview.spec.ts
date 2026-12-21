import { expect, test, type Page } from '@playwright/test';
import {
  Api,
  confirmPreview,
  currentVersion,
  findBatch,
  getParam,
  latestSuccessful,
  loginUi,
  plannerSwitch,
  previewParam,
  setHold,
  setParam,
  triggerAndWait,
  triggerBatch,
  waitBatch,
  waitNoActive,
  type ParamValues,
} from '../support/app';
import { checkEnv, PLANNER_A, PLANNER_B } from '../support/env';

/** Feature 002 单条影响预览：只修改门店 S010 的 P001～P005（S010-P030 只预览不确认），见计划 7.6。 */
const STORE = 'S010';
const PREVIEW_DIALOG = '保存前确认：这次修改的影响';

test.beforeAll(() => checkEnv());

function values(p: { safetyDays: number | null; cycleDays: number | null; moq: number | null }): ParamValues {
  return { safetyDays: p.safetyDays!, cycleDays: p.cycleDays!, moq: p.moq! };
}

function bump(v: number, max = 60) {
  return v >= max ? v - 1 : v + 1;
}

async function openEdit(page: Page, product: string) {
  await page.goto('/params');
  await page.getByLabel('门店').selectOption(STORE);
  await page.getByRole('textbox', { name: '商品' }).fill(product);
  await page.getByRole('button', { name: '查询' }).click();
  await page.getByRole('button', { name: new RegExp(`^(编辑|设置参数) ${STORE}-${product}$`) }).click();
}

async function ensureSuccessfulBatch(api: Api) {
  if (!(await latestSuccessful(api))) await triggerAndWait(api);
}

async function historyCount(api: Api, product: string) {
  return (await api.json<unknown[]>(`/api/params/${STORE}/${product}/history`)).length;
}

async function batchQty(api: Api, batchNo: string, product: string) {
  const d = await api.json<{ items: { productCode: string; suggestedQty: number; status: string }[] }>(
    `/api/suggestions?batchNo=${batchNo}&storeCode=${STORE}&keyword=${product}`,
  );
  return d.items.find((s) => s.productCode === product) ?? null;
}

function minute(iso: string) {
  const p: Record<string, string> = {};
  for (const x of new Intl.DateTimeFormat('zh-CN', {
    timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  }).formatToParts(new Date(iso))) p[x.type] = x.value;
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}`;
}

test('AC1、AC2、AC4、AC6、AC10、AC16、R1：预览不改数据，返回修改保留输入，确认后才保存，估算与新批次一致', async ({ page }) => {
  const api = await Api.login();
  const product = 'P001';
  const orig = await getParam(api, STORE, product);
  try {
    await ensureSuccessfulBatch(api);
    const next = { ...values(orig), safetyDays: bump(orig.safetyDays!) };

    // AC6：改前 = 该批建议补货量；差值 = 改后 − 改前；会变化条数 = 改后≠改前
    const p = await previewParam(api, STORE, product, next);
    const cb = p.preview.compareBatch;
    const sug = await batchQty(api, cb.batchNo, product);
    expect(p.preview.item.qtyBefore).toBe(sug!.suggestedQty);
    expect(p.preview.item.qtyDiff).toBe(p.preview.item.qtyAfter - p.preview.item.qtyBefore);
    expect(p.preview.impact.changedCount).toBe(p.preview.item.qtyAfter !== p.preview.item.qtyBefore ? 1 : 0);
    expect((await api.post(`/api/param-previews/${p.preview.previewId}/cancellation`)).status()).toBe(200);

    await loginUi(page);
    const v0 = await currentVersion(api);
    const h0 = await historyCount(api, product);
    const s0 = await batchQty(api, cb.batchNo, product);
    await openEdit(page, product);
    const edit = page.getByRole('dialog', { name: '编辑参数' });
    await expect(edit).toContainText('提交后先显示这次修改的影响，此时还没有保存。');
    await edit.getByRole('textbox', { name: '安全库存天数' }).fill(String(next.safetyDays));
    await edit.getByRole('button', { name: '下一步：查看影响' }).click();

    // AC1：先出预览，不保存
    const dlg = page.getByRole('dialog', { name: PREVIEW_DIALOG });
    await expect(dlg).toContainText('参数还没有保存');
    await expect(dlg).toContainText(`${STORE} `);
    await expect(dlg).toContainText(product);
    await expect(dlg.getByRole('table', { name: '要保存的修改' })).toContainText(String(next.safetyDays));
    const impact = dlg.getByRole('table', { name: '影响明细' });
    await expect(impact).toContainText('估算');
    const shownBatch = (await dlg.textContent())!.match(/(\d{8}-\d{2,3})（最近一次成功的批次/)![1];
    expect((await findBatch(api, shownBatch)).status).toBe('SUCCEEDED');
    await expect(dlg).toContainText(/该批中会变化的建议\s*[01]\s*条/);
    await expect(dlg.getByRole('region', { name: '与计算的先后' })).toBeVisible();

    // AC2：预览期间不改数据
    await expect(page.getByRole('status', { name: '当前参数版本' })).toContainText(`v${v0}`);
    expect(await currentVersion(api)).toBe(v0);
    expect(values(await getParam(api, STORE, product))).toEqual(values(orig));
    expect(await historyCount(api, product)).toBe(h0);

    // R1：返回修改保留刚填的值
    await dlg.getByRole('button', { name: '返回修改' }).click();
    await expect(page.getByRole('dialog', { name: '编辑参数' }).getByRole('textbox', { name: '安全库存天数' })).toHaveValue(String(next.safetyDays));
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();

    // 取消：什么都不改
    await page.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('button', { name: '取消' }).click();
    await expect(page.getByText(/已取消。参数没有保存，参数版本仍为 v\d+。/)).toBeVisible();
    expect(values(await getParam(api, STORE, product))).toEqual(values(orig));
    expect(await historyCount(api, product)).toBe(h0);
    const s1 = await batchQty(api, cb.batchNo, product);
    expect([s1!.suggestedQty, s1!.status]).toEqual([s0!.suggestedQty, s0!.status]);

    // AC4：确认后才保存；成功提示常驻，含 v原 → v新 与“新参数什么时候生效”
    await openEdit(page, product);
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('textbox', { name: '安全库存天数' }).fill(String(next.safetyDays));
    const preview2 = page.waitForResponse((r) => r.url().includes(`/api/params/${STORE}/${product}/impact-preview`));
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();
    const estimated = (await (await preview2).json()).preview.item;
    const confirmed = page.waitForResponse((r) => r.url().includes('/confirmation'));
    await page.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('button', { name: '确认保存' }).click();
    const result = await (await confirmed).json();
    const notice = page.getByRole('status').filter({ hasText: '已保存' });
    await expect(notice).toContainText(`v${result.versionBefore} → v${result.versionAfter}`);
    await expect(notice).toContainText('修改历史新增 1 条');
    await expect(notice.getByRole('region', { name: '新参数什么时候生效' })).toContainText(`新参数版本 v${result.versionAfter}`);
    expect(result.versionAfter).toBe(result.versionBefore + 1);
    expect(await historyCount(api, product)).toBe(h0 + 1);
    await page.waitForTimeout(6000);
    await expect(notice).toBeVisible();
    await notice.getByRole('button', { name: '关闭提示' }).click();
    await expect(notice).toBeHidden();

    // AC10、AC16：此后第一个新建批次使用提示中的新版本；同一业务日期下建议补货量等于“改后”
    const no = await triggerAndWait(api);
    const b = await findBatch(api, no);
    expect(b.paramVersionNo!).toBeGreaterThanOrEqual(result.versionAfter);
    if (b.paramVersionNo === result.versionAfter) test.info().annotations.push({ type: 'AC10', description: `批次 ${no} 使用 v${b.paramVersionNo}` });
    const ov = await api.json<{ batch: { batchNo: string } }>(`/api/suggestions/overview?batchNo=${no}`);
    expect(ov.batch.batchNo).toBe(no);
    const sNew = await batchQty(api, no, product);
    if (cb.calcDate === new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Shanghai' })) {
      expect(sNew!.suggestedQty).toBe(estimated.qtyAfter);
    }
  } finally {
    await setParam(api, STORE, product, values(orig));
    await api.dispose();
  }
});

test('AC5：三项都与现值相同，提示没有改动，不出预览', async ({ page }) => {
  const api = await Api.login();
  const v0 = await currentVersion(api);
  await loginUi(page);
  await openEdit(page, 'P002');
  await page.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();
  await expect(page.getByText('没有改动，未保存。参数版本不变。')).toBeVisible();
  await expect(page.getByRole('dialog', { name: PREVIEW_DIALOG })).toHaveCount(0);
  expect(await currentVersion(api)).toBeGreaterThanOrEqual(v0);
  await api.dispose();
});

test('AC17、AC-107、AC-108、AC-109：他人修改后确认不保存；重复确认只保存一次；不能确认别人的预览；明细筛选取值不合要求', async ({ page }) => {
  const a = await Api.login(PLANNER_A);
  const b = await Api.login(PLANNER_B);
  const p2 = await getParam(a, STORE, 'P002');
  const p3 = await getParam(a, STORE, 'P003');
  try {
    // AC17（单条）
    await loginUi(page);
    await openEdit(page, 'P002');
    const newSafety = bump(p2.safetyDays!);
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('textbox', { name: '安全库存天数' }).fill(String(newSafety));
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();
    await expect(page.getByRole('dialog', { name: PREVIEW_DIALOG })).toContainText('参数还没有保存');
    const saved = await setParam(b, STORE, 'P003', { ...values(p3), moq: p3.moq! + 1 });
    await page.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('button', { name: '确认保存' }).click();
    const edit = page.getByRole('dialog', { name: '编辑参数' });
    await expect(edit.getByRole('alert')).toContainText('参数已被他人修改，请重新查看影响后再保存。');
    await expect(edit.getByRole('alert')).toContainText(`现在为 v${saved.versionAfter}`);
    await expect(edit.getByRole('textbox', { name: '安全库存天数' })).toHaveValue(String(newSafety));
    expect((await getParam(a, STORE, 'P002')).safetyDays).toBe(p2.safetyDays);
    await edit.getByRole('button', { name: '重新查看影响' }).click();
    await expect(page.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('region', { name: '与计算的先后' })).toBeVisible();
    await page.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('button', { name: '取消' }).click();

    // AC-108：乙不能确认或取消甲的预览
    const pa = await previewParam(a, STORE, 'P002', { ...values(p2), cycleDays: p2.cycleDays === 30 ? 29 : p2.cycleDays! + 1 });
    const id = pa.preview.previewId;
    expect((await confirmPreview(b, id)).status()).toBe(404);
    expect((await b.post(`/api/param-previews/${id}/cancellation`)).status()).toBe(404);
    expect((await b.get(`/api/param-previews/${id}/items`)).status()).toBe(404);

    // AC-109：明细筛选取值不合要求
    const bad = await a.get(`/api/param-previews/${id}/items?changedOnly=yes`);
    expect(bad.status()).toBe(400);
    expect((await bad.json()).param).toBe('changedOnly');
    const badStore = await a.get(`/api/param-previews/${id}/items?storeCode=S999`);
    expect(badStore.status()).toBe(400);
    expect((await badStore.json()).param).toBe('storeCode');

    // AC-107：甲连续两次确认，版本只加 1、历史只新增一次
    const h0 = await historyCount(a, 'P002');
    const first = await confirmPreview(a, id);
    if (first.status() === 409) {
      test.info().annotations.push({ type: 'K-3', description: '同时运行的用例改了参数版本，重复确认场景跳过' });
    } else {
      expect(first.status()).toBe(200);
      const r1 = await first.json();
      const r2 = await (await confirmPreview(a, id)).json();
      expect(r2.duplicate).toBe(true);
      expect(r2.versionAfter).toBe(r1.versionAfter);
      expect(await historyCount(a, 'P002')).toBe(h0 + 1);
    }
  } finally {
    await setParam(a, STORE, 'P002', values(p2));
    await setParam(a, STORE, 'P003', values(p3));
    await a.dispose();
    await b.dispose();
  }
});

test('AC7：还没有已完成的批次时，预览写明无法估算，仍可确认保存（计划员乙，“视为没有成功批次”开关）', async ({ page }) => {
  const b = await Api.login(PLANNER_B);
  const orig = await getParam(b, STORE, 'P005');
  await plannerSwitch(b.ctx, 'no-successful-batch', PLANNER_B.login, 'enabled', true);
  try {
    await loginUi(page, PLANNER_B);
    await openEdit(page, 'P005');
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('textbox', { name: '最小起订量' }).fill(String(orig.moq! + 3));
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();
    const dlg = page.getByRole('dialog', { name: PREVIEW_DIALOG });
    await expect(dlg).toContainText('还没有已完成的计算批次，无法估算建议变化');
    await expect(dlg).toContainText(`${STORE} `);
    await expect(dlg).toContainText('P005');
    await expect(dlg.getByRole('table', { name: '影响明细' })).toHaveCount(0);
    await dlg.getByRole('button', { name: '确认保存' }).click();
    await expect(page.getByRole('status').filter({ hasText: '已保存' })).toContainText(/v\d+ → v\d+/);
    expect((await getParam(b, STORE, 'P005')).moq).toBe(orig.moq! + 3);
  } finally {
    await plannerSwitch(b.ctx, 'no-successful-batch', PLANNER_B.login, 'enabled', false);
    await setParam(b, STORE, 'P005', values(orig));
    await b.dispose();
  }
});

test('AC9：没有批次在计算时写明下一次定时计算时间，与批次页一致；读不到时写明无法获取', async ({ page, browser }) => {
  const a = await Api.login();
  const b = await Api.login(PLANNER_B);
  const orig = await getParam(a, STORE, 'P004');
  try {
    const schedule = await a.json<{ registered: boolean; nextTriggerAt: string | null; description: string }>('/api/schedule');
    const p = await previewParam(a, STORE, 'P004', { ...values(orig), safetyDays: bump(orig.safetyDays!) });
    expect(p.preview.timing.schedule.nextTriggerAt).toBe(schedule.nextTriggerAt);
    expect(p.preview.timing.nextVersion).toBe(p.preview.timing.currentVersion + 1);
    await a.post(`/api/param-previews/${p.preview.previewId}/cancellation`);

    await loginUi(page);
    await openEdit(page, 'P004');
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('textbox', { name: '安全库存天数' }).fill(String(bump(orig.safetyDays!)));
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();
    const region = page.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('region', { name: '与计算的先后' });
    await expect(region).toContainText('从保存之后新建的第一个计算批次开始生效');
    if (schedule.registered && schedule.nextTriggerAt) {
      await expect(region).toContainText(`下一次定时计算：${minute(schedule.nextTriggerAt)}（${schedule.description}）`);
      await page.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('button', { name: '取消' }).click();
      await page.goto('/batches');
      await expect(page.getByText(`定时计算：${schedule.description}`)).toBeVisible();
    }

    // 计划员乙：读不到定时规则
    await plannerSwitch(b.ctx, 'schedule-unavailable', PLANNER_B.login, 'unavailable', true);
    try {
      const ctxB = await browser.newContext();
      const pb = await ctxB.newPage();
      await loginUi(pb, PLANNER_B);
      await openEdit(pb, 'P004');
      await pb.getByRole('dialog', { name: '编辑参数' }).getByRole('textbox', { name: '安全库存天数' }).fill(String(bump(orig.safetyDays!)));
      await pb.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();
      await expect(pb.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('region', { name: '与计算的先后' })).toContainText(
        '暂时无法获取下一次定时计算时间',
      );
      await pb.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('button', { name: '取消' }).click();
      await ctxB.close();
    } finally {
      await plannerSwitch(b.ctx, 'schedule-unavailable', PLANNER_B.login, 'unavailable', false);
    }
  } finally {
    await setParam(a, STORE, 'P004', values(orig));
    await a.dispose();
    await b.dispose();
  }
});

test('AC8：有批次在计算时，预览与保存后的提示写明该批与所用版本、不影响这一批；该批完成后仍为保存前版本', async ({ page }) => {
  const api = await Api.login();
  const orig = await getParam(api, STORE, 'P004');
  await waitNoActive(api);
  await setHold(api.ctx, true);
  try {
    const no = await triggerBatch(api);
    const running = await waitBatch(api, no, 'RUNNING', 60_000);
    await loginUi(page);
    await openEdit(page, 'P004');
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('textbox', { name: '最小起订量' }).fill(String(orig.moq! + 2));
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();
    const region = page.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('region', { name: '与计算的先后' });
    await expect(region).toContainText(`批次 ${no} 正在计算，使用参数版本 v${running.paramVersionNo}。新参数不影响这一批，从之后新建的批次开始生效。`);
    const sched = await api.json<{ registered: boolean; nextTriggerAt: string | null }>('/api/schedule');
    if (sched.registered && sched.nextTriggerAt) await expect(region).toContainText(`如果到时批次 ${no} 仍在计算，这次定时计算会被跳过。`);
    await page.getByRole('dialog', { name: PREVIEW_DIALOG }).getByRole('button', { name: '确认保存' }).click();
    const after = page.getByRole('status').filter({ hasText: '已保存' }).getByRole('region', { name: '新参数什么时候生效' });
    await expect(after).toContainText(`批次 ${no} 正在计算，使用参数版本 v${running.paramVersionNo}。新参数不影响这一批`);
    await setHold(api.ctx, false);
    const done = await waitBatch(api, no, 'SUCCEEDED');
    expect(done.paramVersionNo).toBe(running.paramVersionNo);
  } finally {
    await setHold(api.ctx, false);
    await setParam(api, STORE, 'P004', values(orig));
    await api.dispose();
  }
});

test('AC-101：影响估算失败时只能重试或取消，不能保存（计划员乙，“影响估算失败”开关）', async ({ page }) => {
  const b = await Api.login(PLANNER_B);
  const orig = await getParam(b, STORE, 'P003');
  const v0 = await currentVersion(b);
  await plannerSwitch(b.ctx, 'impact-estimate-failure', PLANNER_B.login, 'failing', true);
  try {
    await loginUi(page, PLANNER_B);
    await openEdit(page, 'P003');
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('textbox', { name: '安全库存天数' }).fill(String(bump(orig.safetyDays!)));
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();
    const dlg = page.getByRole('dialog', { name: PREVIEW_DIALOG });
    await expect(dlg.getByRole('alert')).toContainText('暂时无法估算这次修改的影响，参数没有保存。');
    await expect(dlg.getByRole('button', { name: '重试' })).toBeVisible();
    await expect(dlg.getByRole('button', { name: '取消' })).toBeVisible();
    await expect(dlg.getByRole('button', { name: '确认保存' })).toHaveCount(0);
    expect(values(await getParam(b, STORE, 'P003'))).toEqual(values(orig));
    expect(await currentVersion(b)).toBeGreaterThanOrEqual(v0);
    await plannerSwitch(b.ctx, 'impact-estimate-failure', PLANNER_B.login, 'failing', false);
    await dlg.getByRole('button', { name: '重试' }).click();
    await expect(dlg.getByRole('button', { name: '确认保存' })).toBeVisible();
    await dlg.getByRole('button', { name: '取消' }).click();
    expect(values(await getParam(b, STORE, 'P003'))).toEqual(values(orig));
  } finally {
    await plannerSwitch(b.ctx, 'impact-estimate-failure', PLANNER_B.login, 'failing', false);
    await b.dispose();
  }
});

test('AC6（细化）：对比批次中未参与计算的门店商品，改前为“该批未参与计算”，计入新增参与计算（S010-P030 只预览不确认）', async ({ page }) => {
  const api = await Api.login();
  try {
    const p30 = await getParam(api, STORE, 'P030');
    test.skip(!p30.missing, 'S010-P030 已有参数');
    await ensureSuccessfulBatch(api);
    await loginUi(page);
    await openEdit(page, 'P030');
    const edit = page.getByRole('dialog', { name: '设置参数（新建）' });
    await edit.getByRole('textbox', { name: '安全库存天数' }).fill('7');
    await edit.getByRole('textbox', { name: '补货周期' }).fill('7');
    await edit.getByRole('textbox', { name: '最小起订量' }).fill('12');
    await edit.getByRole('button', { name: '下一步：查看影响' }).click();
    const dlg = page.getByRole('dialog', { name: PREVIEW_DIALOG });
    await expect(dlg.getByRole('table', { name: '影响明细' })).toContainText('该批未参与计算');
    await expect(dlg).toContainText('新增参与计算 1 条');
    await expect(dlg.getByRole('table', { name: '要保存的修改' })).toContainText('（空）');
    await dlg.getByRole('button', { name: '取消' }).click();
    expect((await getParam(api, STORE, 'P030')).missing).toBe(true);
  } finally {
    await api.dispose();
  }
});
