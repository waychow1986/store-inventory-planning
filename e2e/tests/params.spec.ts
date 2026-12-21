import { expect, test } from '@playwright/test';
import { Api, currentVersion, getParam, loginUi, setParam } from '../support/app';
import { checkEnv, PLANNER_A } from '../support/env';

const STORE = 'S009';
const PRODUCT = 'P028';
const KEY = `${STORE}-${PRODUCT}`;

test.beforeAll(() => checkEnv());

test('AC1～AC3：查找、修改并保存、校验失败不变、没有改动、修改历史', async ({ page }) => {
  const api = await Api.login();
  const original = await getParam(api, STORE, PRODUCT);
  expect(original.missing).toBe(false);
  try {
    await loginUi(page);
    await page.getByLabel('门店').selectOption(STORE);
    await page.getByRole('textbox', { name: '商品' }).fill(PRODUCT);
    await page.getByRole('button', { name: '查询' }).click();
    const table = page.getByRole('table', { name: '计划参数' });
    await expect(table.locator('tbody tr')).toHaveCount(1);
    await expect(table.locator('tbody tr').first()).toContainText(`${STORE} `);

    // AC2：不合规不保存，字段处指出原因与范围，版本不变
    const v0 = await currentVersion(api);
    await page.getByRole('button', { name: `编辑 ${KEY}` }).click();
    const dialog = page.getByRole('dialog', { name: '编辑参数' });
    await dialog.getByRole('textbox', { name: '安全库存天数' }).fill('61');
    await dialog.getByRole('textbox', { name: '补货周期' }).fill('');
    await dialog.getByRole('textbox', { name: '最小起订量' }).fill('2.5');
    await dialog.getByRole('button', { name: '下一步：查看影响' }).click();
    await expect(dialog.getByRole('alert')).toHaveText('保存不成功，请修改标红的字段。参数保持原值。');
    await expect(dialog.getByRole('textbox', { name: '安全库存天数' })).toHaveAttribute('aria-invalid', 'true');
    await expect(dialog).toContainText('安全库存天数需在 0～60 之间（允许 0～60 的整数）');
    await expect(dialog).toContainText('补货周期不能为空');
    await expect(dialog).toContainText('最小起订量必须是整数（允许不小于 0 的整数）');
    expect(await currentVersion(api)).toBe(v0);

    // AC1/AC3：保存成功后列表显示新值，版本加一，历史新增一条
    const newSafety = original.safetyDays === 30 ? 31 : 30;
    await dialog.getByRole('textbox', { name: '安全库存天数' }).fill(String(newSafety));
    await dialog.getByRole('textbox', { name: '补货周期' }).fill(String(original.cycleDays));
    await dialog.getByRole('textbox', { name: '最小起订量' }).fill(String(original.moq));
    await dialog.getByRole('button', { name: '下一步：查看影响' }).click();
    // Feature 002：先出影响预览，确认后才保存；成功提示常驻页面
    await page.getByRole('dialog', { name: '保存前确认：这次修改的影响' }).getByRole('button', { name: '确认保存' }).click();
    await expect(page.getByRole('status').filter({ hasText: '已保存' })).toContainText(/v\d+ → v\d+/);
    await expect(table.locator('tbody tr').first()).toContainText(String(newSafety));
    await expect(table.locator('tbody tr').first()).toContainText(PLANNER_A.name);
    const v1 = await currentVersion(api);
    expect(v1).toBeGreaterThan(v0);

    await page.getByRole('button', { name: `历史 ${KEY}` }).click();
    const hist = page.getByRole('table', { name: '修改历史' });
    const top = hist.locator('tbody tr').first();
    await expect(top).toContainText(PLANNER_A.name);
    await expect(top).toContainText('单条保存');
    await expect(top).toContainText(`v${v1}`);
    await expect(top).toContainText(`${original.safetyDays} → ${newSafety}`);
    await page.getByRole('button', { name: '关闭', exact: true }).click();

    // FR-016：三项都没变，提示没有改动，版本不变
    await page.getByRole('button', { name: `编辑 ${KEY}` }).click();
    await page.getByRole('dialog', { name: '编辑参数' }).getByRole('button', { name: '下一步：查看影响' }).click();
    await expect(page.getByText('没有改动，未保存。参数版本不变。')).toBeVisible();
    expect(await currentVersion(api)).toBe(v1);

    // AC1（细化）：按参数状态筛选缺少参数
    await page.getByRole('button', { name: '重置' }).click();
    await page.getByLabel('参数状态').selectOption('MISSING');
    await page.getByRole('button', { name: '查询' }).click();
    await expect(table.locator('tbody tr').first()).toContainText('缺少参数，不参与计算');
    await expect(page.getByRole('button', { name: /^删除/ })).toHaveCount(0);
  } finally {
    await setParam(api, STORE, PRODUCT, { safetyDays: original.safetyDays!, cycleDays: original.cycleDays!, moq: original.moq! });
    await api.dispose();
  }
});
