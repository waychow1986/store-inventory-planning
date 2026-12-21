import { expect, test } from '@playwright/test';
import { loginUi, support } from '../support/app';
import { checkEnv, PLANNER_A } from '../support/env';

test.beforeAll(() => checkEnv());

test('AC19：未登录先到登录页，账号或密码错误统一提示，登录后回到原页面，修改人显示登录的计划员', async ({ page }) => {
  await page.goto('/batches');
  await expect(page).toHaveURL(/\/login\?returnTo=%2Fbatches/);
  await expect(page.getByText('忘记密码或没有账号，请联系系统管理员')).toBeVisible();
  await page.getByRole('textbox', { name: '账号' }).fill(PLANNER_A.login);
  await page.getByLabel('密码').fill('wrong-password-123');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('alert')).toHaveText('账号或密码错误，请重新输入');
  await page.getByRole('textbox', { name: '账号' }).fill('no-such-planner-x');
  await page.getByLabel('密码').fill('wrong-password-123');
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('alert')).toHaveText('账号或密码错误，请重新输入');
  await page.getByRole('textbox', { name: '账号' }).fill(PLANNER_A.login);
  await page.getByLabel('密码').fill(PLANNER_A.password());
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page).toHaveURL(/\/batches$/);
  await expect(page.getByRole('heading', { name: '计算批次' })).toBeVisible();
  await expect(page.locator('.topbar')).toContainText(`${PLANNER_A.name}（计划员）`);
  await expect(page.getByRole('status', { name: '当前参数版本' })).toContainText(/当前参数版本 v\d+/);
});

for (const evil of ['%2F%5Cevil.example', '%2F%09%2Fevil.example']) {
  test(`AC19：登录链接带站外回跳地址（${evil}）时，登录后留在本系统`, async ({ page, baseURL }) => {
    await page.goto(`/login?returnTo=${evil}`);
    await page.getByRole('textbox', { name: '账号' }).fill(PLANNER_A.login);
    await page.getByLabel('密码').fill(PLANNER_A.password());
    await page.getByRole('button', { name: '登录' }).click();
    await expect(page.getByRole('heading', { name: '计划参数' })).toBeVisible();
    expect(new URL(page.url()).origin).toBe(new URL(baseURL!).origin);
    await expect(page).toHaveURL(/\/params$/);
  });
}

test('AC-107：退出后回到登录页，再打开任何页面都要求重新登录且不提示过期', async ({ page }) => {
  await loginUi(page);
  await page.getByRole('button', { name: '退出' }).click();
  await expect(page).toHaveURL(/\/login$/);
  await page.goto('/suggestions');
  await expect(page).toHaveURL(/\/login\?returnTo=%2Fsuggestions/);
  await expect(page.getByText('登录已过期')).toHaveCount(0);
  const me = await page.request.get('/api/auth/me');
  expect(me.status()).toBe(401);
  expect((await me.json()).code).toBe('UNAUTHENTICATED');
});

for (const mode of ['IDLE', 'PURGED'] as const) {
  test(`FR-003：连续 2 小时没有操作后（${mode}）再操作转到登录页并提示过期，重新登录回到原页面`, async ({ page }) => {
    await loginUi(page, PLANNER_A, '/imports');
    await expect(page.getByRole('heading', { name: '参数导入' })).toBeVisible();
    await support(page.request, 'POST', 'session/expire', { mode });
    await page.getByRole('link', { name: '计算批次' }).click();
    await expect(page).toHaveURL(/\/login\?reason=expired&returnTo=%2Fbatches/);
    await expect(page.getByRole('alert')).toContainText('登录已过期，请重新登录');
    await page.getByRole('textbox', { name: '账号' }).fill(PLANNER_A.login);
    await page.getByLabel('密码').fill(PLANNER_A.password());
    await page.getByRole('button', { name: '登录' }).click();
    await expect(page).toHaveURL(/\/batches$/);
  });
}
