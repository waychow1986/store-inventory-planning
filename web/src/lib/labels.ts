export const BATCH_STATUS: Record<string, { text: string; tag: string }> = {
  QUEUED: { text: '排队中', tag: 'purple' },
  RUNNING: { text: '计算中', tag: 'blue' },
  SUCCEEDED: { text: '成功', tag: 'green' },
  FAILED: { text: '失败', tag: 'red' },
  SKIPPED: { text: '已跳过', tag: 'gray' },
};

export const SUGGESTION_STATUS: Record<string, { text: string; tag: string }> = {
  PENDING: { text: '待确认', tag: 'orange' },
  ADJUSTED: { text: '已调整', tag: 'blue' },
  CONFIRMED: { text: '已确认', tag: 'green' },
};

export function triggerText(triggerType: string, by?: string | null): string {
  return triggerType === 'SCHEDULED' ? '定时' : `手动${by ? ` · ${by}` : ''}`;
}
