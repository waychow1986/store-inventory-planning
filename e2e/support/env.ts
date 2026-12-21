/** 端到端用例的环境：访问地址与测试身份都取自注入的环境变量，缺任何一个即失败（只写名称，不输出值）。 */
function required(name: string): string {
  const v = process.env[name];
  if (!v) throw new Error(`缺少环境变量 ${name}`);
  return v;
}

export function baseUrl(): string {
  return (process.env.AIDH_SERVICE_WEB_URL ?? '').replace(/\/$/, '');
}

export const PLANNER_A = { login: 'e2e-planner-a', name: '测试计划员甲', password: () => required('AIDH_SECRET_E2E_PLANNER_A_PASSWORD') };
export const PLANNER_B = { login: 'e2e-planner-b', name: '测试计划员乙', password: () => required('AIDH_SECRET_E2E_PLANNER_B_PASSWORD') };
export const testSupportToken = () => required('AIDH_SECRET_TEST_SUPPORT_TOKEN');

export function checkEnv() {
  required('AIDH_SERVICE_WEB_URL');
  PLANNER_A.password();
  PLANNER_B.password();
  testSupportToken();
}
