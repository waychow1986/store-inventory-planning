import { formatDateTime, formatMinute, toJsonNumber } from '../lib/format';
import { loginPath } from '../auth/AuthContext';
import { safeReturnTo } from '../pages/LoginPage';
import { BATCH_STATUS, SUGGESTION_STATUS, triggerText } from '../lib/labels';

describe('日期时间显示', () => {
  it('按业务时区显示到秒与分钟', () => {
    expect(formatDateTime('2026-12-20T02:32:05Z')).toBe('2026-12-20 10:32:05');
    expect(formatDateTime('2026-12-20T10:32:05+08:00')).toBe('2026-12-20 10:32:05');
    expect(formatMinute('2026-12-20T10:32:05+08:00')).toBe('2026-12-20 10:32');
    expect(formatDateTime(null)).toBe('—');
  });
});

describe('输入值转换', () => {
  it('整数与小数转数字，空为 null，其余原样交后端判断', () => {
    expect(toJsonNumber(' 12 ')).toBe(12);
    expect(toJsonNumber('7.5')).toBe(7.5);
    expect(toJsonNumber('')).toBeNull();
    expect(toJsonNumber('abc')).toBe('abc');
    expect(toJsonNumber('-5')).toBe(-5);
  });

  it('超出精度或范围的数字原样交后端判断，不在前端丢失精度（评审意见）', () => {
    expect(toJsonNumber('7.0000000000000001')).toBe('7.0000000000000001');
    expect(toJsonNumber('99999999999999999999')).toBe(1e20);
    expect(toJsonNumber('7.000')).toBe(7);
    expect(toJsonNumber('10.0')).toBe(10);
  });
});

describe('登录跳转', () => {
  it('过期与未登录分别带不同参数，回跳地址只接受站内路径', () => {
    expect(loginPath('SESSION_EXPIRED', '/batches')).toBe('/login?reason=expired&returnTo=%2Fbatches');
    expect(loginPath('UNAUTHENTICATED', '/params?x=1')).toBe('/login?returnTo=%2Fparams%3Fx%3D1');
    expect(safeReturnTo('/exports/abc')).toBe('/exports/abc');
    expect(safeReturnTo('//evil.example.com')).toBe('/params');
    expect(safeReturnTo('https://evil.example.com')).toBe('/params');
    expect(safeReturnTo(null)).toBe('/params');
  });

  it('含反斜杠、控制字符或解析后跨源的回跳地址一律不用（评审意见）', () => {
    expect(safeReturnTo('/\\evil.example')).toBe('/params');
    expect(safeReturnTo('/\t/evil.example')).toBe('/params');
    expect(safeReturnTo('/\n/evil.example')).toBe('/params');
    expect(safeReturnTo('/%5Cevil.example')).toBe('/%5Cevil.example');
    expect(safeReturnTo('/suggestions?batchNo=20261220-01')).toBe('/suggestions?batchNo=20261220-01');
    expect(safeReturnTo('/login?reason=expired')).toBe('/params');
  });
});

describe('状态标签', () => {
  it('批次与建议状态的中文名', () => {
    expect(BATCH_STATUS.QUEUED.text).toBe('排队中');
    expect(BATCH_STATUS.SKIPPED.text).toBe('已跳过');
    expect(SUGGESTION_STATUS.ADJUSTED.text).toBe('已调整');
    expect(triggerText('SCHEDULED')).toBe('定时');
    expect(triggerText('MANUAL', '张敏')).toBe('手动 · 张敏');
  });
});
