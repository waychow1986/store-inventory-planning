import { expect, test } from '@playwright/test';
import ExcelJS from 'exceljs';
import { Api, csv, currentVersion, getParam, HEADER, loginUi, setParam } from '../support/app';
import { checkEnv, PLANNER_A } from '../support/env';

test.beforeAll(() => checkEnv());

async function xlsx(rows: (string | number | null)[][], sheets = 1): Promise<Buffer> {
  const wb = new ExcelJS.Workbook();
  const ws = wb.addWorksheet('参数');
  rows.forEach((r) => ws.addRow(r));
  for (let i = 1; i < sheets; i++) wb.addWorksheet(`其他${i}`).addRow(['x']);
  return Buffer.from(await wb.xlsx.writeBuffer());
}

async function choose(page: import('@playwright/test').Page, name: string, buffer: Buffer) {
  await page.getByLabel('选择文件').setInputFiles({ name, mimeType: 'application/octet-stream', buffer });
  await page.getByRole('button', { name: '开始校验并导入' }).click();
}

test('AC4：有错误时逐行列出全部错误，参数、版本与历史都不变', async ({ page }) => {
  const api = await Api.login();
  const before = await getParam(api, 'S009', 'P027');
  const v0 = await currentVersion(api);
  await loginUi(page, PLANNER_A, '/imports');
  const file = csv([
    HEADER,
    ['S009', 'P027', 20, 7, 0],
    ['S099', 'P001', 5, 7, 0],
    ['S001', 'P099', 5, 7, 0],
    ['S002', 'P003', 75, 0, -6],
    ['S009', 'P027', 21, 7, 0],
    ['S004', 'P010', '7.5', '一周', ''],
  ]);
  await choose(page, '错误示例.csv', file);
  const alert = page.getByRole('alert');
  await expect(alert).toContainText('导入未生效');
  await expect(alert).toContainText('6 行中有');
  await expect(alert).toContainText('6 行');
  const errors = page.getByRole('table', { name: '错误清单' });
  await expect(errors.locator('tbody tr')).toHaveCount(10);
  await expect(errors).toContainText('门店不存在');
  await expect(errors).toContainText('商品不存在');
  await expect(errors).toContainText('需在 0～60 之间（允许 0～60 的整数），当前为 75');
  await expect(errors).toContainText('不能为负数（允许不小于 0 的整数），当前为 -6');
  await expect(errors).toContainText('同一门店商品在文件中重复出现（第 2、6 行）');
  await expect(errors).toContainText('必须是整数（允许 0～60 的整数），当前为 7.5');
  expect(await currentVersion(api)).toBe(v0);
  expect(await getParam(api, 'S009', 'P027')).toEqual(before);
  const [dl] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '下载错误清单' }).click()]);
  expect(dl.suggestedFilename()).toBe('错误示例_错误清单.xlsx');
  const recent = page.getByRole('table', { name: '最近导入' });
  await expect(recent.locator('tbody tr').first()).toContainText('错误示例.csv');
  await expect(recent.locator('tbody tr').first()).toContainText('未生效');
  await api.dispose();
});

test('AC5：全部通过时一次生效，版本加一，历史来源为导入文件与行号；AC-105 最近导入', async ({ page }) => {
  const api = await Api.login();
  const a = await getParam(api, 'S009', 'P026');
  const b = await getParam(api, 'S009', 'P025');
  const v0 = await currentVersion(api);
  try {
    await loginUi(page, PLANNER_A, '/imports');
    const na = (a.safetyDays! % 50) + 1;
    const file = await xlsx([
      ['备注', '最小起订量', '补货周期', '商品编码', '门店编码', '安全库存天数'],
      ['列顺序不同、多余列忽略', a.moq, a.cycleDays, 'P026', 'S009', na],
      [null, null, null, null, null, null],
      ['与现值相同', b.moq, b.cycleDays, 'P025', 'S009', b.safetyDays],
    ]);
    await choose(page, '参数调整_e2e.xlsx', file);
    // Feature 002：校验通过且有改动时先出影响预览，确认导入后才一次生效
    await expect(page.getByRole('region', { name: '导入影响预览' })).toBeVisible();
    await expect(page.getByLabel('导入进度')).toContainText('3 查看影响');
    await page.getByRole('button', { name: '确认导入' }).click();
    await expect(page.getByRole('status').filter({ hasText: '导入成功，已一次生效' })).toContainText(`v${v0} → v${v0 + 1}`);
    expect(await currentVersion(api)).toBe(v0 + 1);
    expect((await getParam(api, 'S009', 'P026')).safetyDays).toBe(na);
    const hist = await api.json<any[]>('/api/params/S009/P026/history');
    expect(hist[0]).toMatchObject({ sourceType: 'IMPORT', importFileName: '参数调整_e2e.xlsx', importRowNo: 2, versionNo: v0 + 1, changedByName: PLANNER_A.name });
    const histB = await api.json<any[]>('/api/params/S009/P025/history');
    expect(histB.find((h) => h.versionNo === v0 + 1)).toBeUndefined();
    await page.getByRole('button', { name: '再导入一个文件' }).click();
    const recent = page.getByRole('table', { name: '最近导入' });
    await expect(recent.locator('tbody tr').first()).toContainText('参数调整_e2e.xlsx');
    await expect(recent.locator('tbody tr').first()).toContainText(`v${v0 + 1}`);
  } finally {
    await setParam(api, 'S009', 'P026', { safetyDays: a.safetyDays!, cycleDays: a.cycleDays!, moq: a.moq! });
    await api.dispose();
  }
});

test('AC6：类型不对、空文件、缺列、读不了、超限时整体不生效并提示原因', async ({ page }) => {
  const api = await Api.login();
  const v0 = await currentVersion(api);
  await loginUi(page, PLANNER_A, '/imports');
  const cases: [string, Buffer, string][] = [
    ['参数.txt', Buffer.from('x'), '文件类型不支持。只能上传 .xlsx 或 .csv 文件'],
    ['空.csv', Buffer.alloc(0), '文件中没有数据行'],
    ['空.xlsx', Buffer.alloc(0), '文件中没有数据行'],
    ['只有表头.csv', csv([HEADER]), '文件中没有数据行'],
    ['空工作表.xlsx', await xlsx([]), '文件中没有数据行'],
    ['缺列.csv', csv([['门店编码', '商品编码', '安全库存天数', '补货天数'], ['S001', 'P001', 1, 1]]), '缺少必需的列：补货周期、最小起订量'],
    ['损坏.xlsx', Buffer.from('not a zip file'), '文件无法读取，请确认是有效的 .xlsx 或 .csv 文件'],
  ];
  for (const [name, buf, msg] of cases) {
    await choose(page, name, buf);
    await expect(page.getByRole('alert')).toContainText(msg);
    await page.getByRole('button', { name: '重新选择文件' }).click();
  }
  const rows: (string | number)[][] = [HEADER];
  for (let i = 0; i < 5001; i++) rows.push(['S001', 'P001', 1, 1, 1]);
  await choose(page, '超行数.csv', csv(rows));
  await expect(page.getByRole('alert')).toContainText('文件超过上限：数据行数不能超过 5,000 行');
  expect(await currentVersion(api)).toBe(v0);

  // 不经页面直接提交超过 12 MB 的文件：网页服务处拒绝，提示一致
  const big = await api.upload('超大.csv', Buffer.alloc(12.5 * 1024 * 1024, 0x61));
  expect(big.status()).toBe(413);
  expect((await big.json()).message).toBe('文件超过上限：文件大小不能超过 10 MB');
  // 10 MB 多一点：后端给出同样提示并留下导入记录
  const over = await api.upload('略超.csv', Buffer.alloc(10 * 1024 * 1024 + 100, 0x61));
  expect(over.status()).toBe(200);
  expect(await over.json()).toMatchObject({ status: 'REJECTED', rejectCode: 'TOO_LARGE', message: '文件超过上限：文件大小不能超过 10 MB' });
  expect(await currentVersion(api)).toBe(v0);
  await api.dispose();
});

test('AC-106：两种模板可下载，填好合规数据后能通过校验', async ({ page }) => {
  const api = await Api.login();
  const p = await getParam(api, 'S009', 'P024');
  try {
    await loginUi(page, PLANNER_A, '/imports');
    const [x] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '下载 .xlsx 模板' }).click()]);
    expect(x.suggestedFilename()).toBe('参数导入模板.xlsx');
    const [c] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: '下载 .csv 模板' }).click()]);
    expect(c.suggestedFilename()).toBe('参数导入模板.csv');
    const wb = new ExcelJS.Workbook();
    await wb.xlsx.readFile(await x.path());
    const ws = wb.worksheets[0];
    expect((ws.getRow(1).values as unknown[]).slice(1)).toEqual(HEADER);
    ws.addRow(['S009', 'P024', p.safetyDays, p.cycleDays, p.moq]);
    await choose(page, '模板填写.xlsx', Buffer.from(await wb.xlsx.writeBuffer()));
    await expect(page.getByText(/没有改动：|校验全部通过，参数还没有生效/).first()).toBeVisible();
    if (await page.getByRole('button', { name: '取消导入' }).isVisible()) await page.getByRole('button', { name: '取消导入' }).click();
  } finally {
    await api.dispose();
  }
});

test('LF-008 手机宽 390：错误清单含很长、不可断行的原值时，页面不横向溢出，错误表自己横向滚动', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const api = await Api.login();
  try {
    const v0 = await currentVersion(api);
    await loginUi(page, PLANNER_A, '/imports');
    const long = '7.0000000000000001';
    const file = await xlsx([HEADER, ['S001', 'P001', long, long, long], ['S001', 'P002', '1e400', '1e400', '1e400']]);
    await choose(page, '长原值_e2e.xlsx', file);
    const errors = page.getByRole('table', { name: '错误清单' });
    await expect(errors).toContainText(`当前为 ${long}`);
    const m = await page.evaluate(() => {
      const wrap = document.querySelector('table[aria-label="错误清单"]')!.parentElement!;
      return { doc: document.documentElement.scrollWidth, vw: document.documentElement.clientWidth, wrapW: wrap.clientWidth, wrapScroll: wrap.scrollWidth };
    });
    expect(m.doc, '整页不应出现横向滚动').toBeLessThanOrEqual(m.vw);
    expect(m.wrapW).toBeLessThanOrEqual(m.vw);
    const btn = await page.getByRole('button', { name: '下载错误清单' }).boundingBox();
    expect(btn!.x + btn!.width).toBeLessThanOrEqual(m.vw);
    expect(await currentVersion(api)).toBe(v0);
  } finally {
    await api.dispose();
  }
});
