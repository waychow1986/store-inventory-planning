/** 页面日期时间显示：浏览器自带 Intl.DateTimeFormat（zh-CN），按业务时区显示。 */
export const BUSINESS_TIME_ZONE = 'Asia/Shanghai';

const full = new Intl.DateTimeFormat('zh-CN', {
  timeZone: BUSINESS_TIME_ZONE,
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hourCycle: 'h23',
});

function parts(d: Date): Record<string, string> {
  const out: Record<string, string> = {};
  for (const p of full.formatToParts(d)) out[p.type] = p.value;
  return out;
}

/** 精确到秒：2026-12-20 10:32:05 */
export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  const p = parts(d);
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}:${p.second}`;
}

/** 摘要处精确到分钟：2026-12-20 10:32 */
export function formatMinute(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  const p = parts(d);
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}`;
}

/** 只显示时分：02:00 */
export function formatHourMinute(iso: string | null | undefined): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  const p = parts(d);
  return `${p.hour}:${p.minute}`;
}

/**
 * 输入框中的数字：整数与能被 JS 数字表示的小数转为数字，空串为 null；
 * 其余（含转成数字会丢掉小数部分的小数，如 7.0000000000000001）原样交后端判为“不是整数”。
 */
export function toJsonNumber(raw: string): number | string | null {
  const v = raw.trim();
  if (v === '') return null;
  if (/^[+-]?\d+(\.0*)?$/.test(v)) {
    // 整数写法：转数字。超出安全整数范围的值必然超出各字段的允许范围（上限为 int），精度损失不改变判定
    const n = Number(v.replace(/\.0*$/, ''));
    return Number.isFinite(n) ? n : v;
  }
  if (/^[+-]?(\d+\.\d*|\.\d+)$/.test(v)) {
    // 小数：转成数字后仍是小数才转（7.0000000000000001 会被 double 变成 7，原样交后端）
    const n = Number(v);
    return Number.isFinite(n) && !Number.isInteger(n) ? n : v;
  }
  return v;
}
