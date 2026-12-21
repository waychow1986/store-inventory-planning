import { expect, test } from '@playwright/test';
import { Api, csv, getParam, HEADER, importAndConfirm, setHold, setParam, support, triggerAndWait, triggerBatch, waitBatch, waitNoActive } from '../support/app';
import { checkEnv } from '../support/env';

test.beforeAll(() => checkEnv());

interface S {
  id: number;
  storeCode: string;
  productCode: string;
  currentStock: number;
  forecastFrom: string;
  forecastSum: number;
  safetyDays: number;
  cycleDays: number;
  moq: number;
  suggestedStock: number;
  suggestedQty: number;
  adjustedQty: number | null;
  status: string;
  moqApplied: boolean;
}

async function suggestions(api: Api, batchNo: string, extra = ''): Promise<S[]> {
  const out: S[] = [];
  for (let page = 1; page < 10; page++) {
    const d = await api.json<{ items: S[]; total: number }>(`/api/suggestions?batchNo=${batchNo}&size=200&page=${page}${extra}`);
    out.push(...d.items);
    if (out.length >= d.total) break;
  }
  return out;
}

function expected(sum: number, safety: number, cycle: number, moq: number, stock: number) {
  const suggestedStock = Math.ceil((sum * (safety + cycle)) / cycle - 1e-9);
  const raw = suggestedStock - stock;
  return { suggestedStock, suggestedQty: raw <= 0 ? 0 : raw < moq ? moq : raw };
}

test('AC10：建议库存与补货量与按公式手工计算的结果一致（含补货量为 0 与按起订量补足）', async () => {
  const api = await Api.login();
  const no = await triggerAndWait(api);
  const all = await suggestions(api, no);
  const batch = (await api.json('/api/batches?size=50')).items.find((b: { batchNo: string }) => b.batchNo === no);
  expect(all.length).toBe(batch.suggestionCount);
  const zero = all.find((s) => s.suggestedQty === 0);
  const moq = all.find((s) => s.moqApplied);
  const normal = all.filter((s) => s.suggestedQty > 0 && !s.moqApplied).slice(0, 6);
  const sample = [zero, moq, ...normal].filter(Boolean) as S[];
  expect(zero, '有补货量为 0 的建议').toBeTruthy();
  for (const s of sample) {
    const inputs = await api.json(`/api/store-products/${s.storeCode}/${s.productCode}/inputs?from=${s.forecastFrom}&days=${s.cycleDays}`);
    const sum = inputs.forecast.reduce((a: number, d: { quantity: number }) => a + d.quantity, 0);
    expect(inputs.forecast).toHaveLength(s.cycleDays);
    const e = expected(sum, s.safetyDays, s.cycleDays, s.moq, inputs.currentStock);
    expect({ key: `${s.storeCode}-${s.productCode}`, ...e }).toEqual({ key: `${s.storeCode}-${s.productCode}`, suggestedStock: s.suggestedStock, suggestedQty: s.suggestedQty });
  }
  await api.dispose();
});

test('AC11：修改参数后，下一次开始的批次使用新版本与新值', async () => {
  const api = await Api.login();
  const orig = await getParam(api, 'S008', 'P020');
  try {
    const saved = await setParam(api, 'S008', 'P020', { safetyDays: orig.safetyDays === 25 ? 26 : 25, cycleDays: 9, moq: 3 });
    const no = await triggerAndWait(api);
    const b = (await api.json('/api/batches?size=50')).items.find((x: { batchNo: string }) => x.batchNo === no);
    expect(b.paramVersionNo).toBeGreaterThanOrEqual(saved.versionAfter);
    const s = (await suggestions(api, no, '&storeCode=S008&keyword=P020')).find((x) => x.productCode === 'P020')!;
    expect(s.safetyDays).toBe(orig.safetyDays === 25 ? 26 : 25);
    expect(s.cycleDays).toBe(9);
    expect(s.moq).toBe(3);
  } finally {
    await setParam(api, 'S008', 'P020', { safetyDays: orig.safetyDays!, cycleDays: orig.cycleDays!, moq: orig.moq! });
    await api.dispose();
  }
});

test('AC12：一批开始后再单条修改或导入参数，该批全部建议仍按开始时锁定的版本计算', async () => {
  const api = await Api.login();
  const a = await getParam(api, 'S007', 'P019');
  const b = await getParam(api, 'S007', 'P018');
  await waitNoActive(api);
  await setHold(api.ctx, true);
  try {
    const no = await triggerBatch(api);
    await waitBatch(api, no, 'RUNNING', 60_000);
    await setParam(api, 'S007', 'P019', { safetyDays: 57, cycleDays: 29, moq: 997 });
    // Feature 002：导入预览后确认，结果为“成功”（APPLIED）
    const imp = await importAndConfirm(api, '计算中导入.csv', csv([HEADER, ['S007', 'P018', 58, 28, 998]]));
    expect(imp.upload.status).toBe('PENDING_CONFIRM');
    const rec = (await api.json<{ id: number; status: string }[]>('/api/param-imports?limit=10')).find((x) => x.id === imp.upload.id);
    expect(rec?.status).toBe('APPLIED');
    await setHold(api.ctx, false);
    await waitBatch(api, no, 'SUCCEEDED');
    const all = await suggestions(api, no);
    expect(all.filter((s) => s.moq === 997 || s.moq === 998 || s.safetyDays === 57 || s.safetyDays === 58)).toHaveLength(0);
    const sa = all.find((s) => s.storeCode === 'S007' && s.productCode === 'P019')!;
    expect([sa.safetyDays, sa.cycleDays, sa.moq]).toEqual([a.safetyDays, a.cycleDays, a.moq]);
    const next = await triggerAndWait(api);
    const sn = (await suggestions(api, next, '&storeCode=S007&keyword=P01')).filter((s) => s.productCode === 'P019' || s.productCode === 'P018');
    expect(sn.map((s) => s.moq).sort()).toEqual([997, 998]);
  } finally {
    await setHold(api.ctx, false);
    await setParam(api, 'S007', 'P019', { safetyDays: a.safetyDays!, cycleDays: a.cycleDays!, moq: a.moq! });
    await setParam(api, 'S007', 'P018', { safetyDays: b.safetyDays!, cycleDays: b.cycleDays!, moq: b.moq! });
    await api.dispose();
  }
});

test('AC13：同一批的结果重复送达后，建议条数与数量不变，确认和调整不被覆盖', async () => {
  const api = await Api.login();
  const no = await triggerAndWait(api);
  const before = await suggestions(api, no, '&storeCode=S006');
  const adj = before.find((s) => s.moq <= 1 && s.status === 'PENDING')!;
  const conf = before.find((s) => s.id !== adj.id && s.status === 'PENDING')!;
  expect((await api.put(`/api/suggestions/${adj.id}/adjustment`, { quantity: adj.suggestedQty + 7 })).status()).toBe(200);
  expect((await api.post(`/api/suggestions/${conf.id}/confirmation`, {})).status()).toBe(200);
  const total = (await api.json(`/api/suggestions?batchNo=${no}`)).total;
  await support(api.ctx, 'POST', `batches/${no}/redeliver-result`);
  await support(api.ctx, 'POST', `batches/${no}/redeliver-result`);
  await new Promise((r) => setTimeout(r, 5000));
  expect((await api.json(`/api/suggestions?batchNo=${no}`)).total).toBe(total);
  const after = await suggestions(api, no, '&storeCode=S006');
  const keys = after.map((s) => `${s.storeCode}-${s.productCode}`);
  expect(new Set(keys).size).toBe(keys.length);
  expect(after.find((s) => s.id === adj.id)).toMatchObject({ status: 'ADJUSTED', adjustedQty: adj.suggestedQty + 7, suggestedQty: adj.suggestedQty });
  expect(after.find((s) => s.id === conf.id)).toMatchObject({ status: 'CONFIRMED', suggestedQty: conf.suggestedQty });
  for (const s of before) {
    expect(after.find((x) => x.id === s.id)!.suggestedStock).toBe(s.suggestedStock);
  }
  await api.dispose();
});

test('AC17、AC20：缺少参数的门店商品不出现在建议中，缺少数大于 0；补上一个后之后的批次出现建议、缺少数减一', async () => {
  const api = await Api.login();
  const summary = await api.json('/api/params/summary');
  expect(summary.totalCount).toBeGreaterThanOrEqual(250);
  const missing = await api.json(`/api/params?paramStatus=MISSING&size=200`);
  expect(missing.total).toBeGreaterThan(0);
  const target = missing.items[0];
  const no1 = await triggerAndWait(api);
  const b1 = (await api.json('/api/batches?size=50')).items.find((b: { batchNo: string }) => b.batchNo === no1);
  expect(b1.missingParamCount).toBeGreaterThan(0);
  const keys1 = new Set((await suggestions(api, no1)).map((s) => `${s.storeCode}-${s.productCode}`));
  for (const m of missing.items) expect(keys1.has(`${m.storeCode}-${m.productCode}`)).toBe(false);
  try {
    await setParam(api, target.storeCode, target.productCode, { safetyDays: 3, cycleDays: 3, moq: 0 });
    const no2 = await triggerAndWait(api);
    const b2 = (await api.json('/api/batches?size=50')).items.find((b: { batchNo: string }) => b.batchNo === no2);
    expect(b2.missingParamCount).toBe(b1.missingParamCount - 1);
    const s = await suggestions(api, no2, `&storeCode=${target.storeCode}&keyword=${target.productCode}`);
    expect(s.find((x) => x.productCode === target.productCode)).toBeTruthy();
  } finally {
    await support(api.ctx, 'POST', `store-products/${target.storeCode}/${target.productCode}/clear-parameter`);
    await api.dispose();
  }
});
