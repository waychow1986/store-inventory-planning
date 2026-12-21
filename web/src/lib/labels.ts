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

/** 导入记录结果（BR-9）：两种未生效的结果用灰色标签并附说明（LF-013）。 */
export const IMPORT_PENDING_TEXT = '未确认，未生效';
export const IMPORT_CANCELLED_TEXT = '已取消，未生效';
export const IMPORT_PENDING_NOTE = '看完影响预览后没有确认就离开了页面，视为取消';
export const IMPORT_CANCELLED_NOTE = '在影响预览中取消';

export const REVIEW_TEXT = '参数已变，建议复核';

export const FIRST_USE_NOT_YET = '尚未被计算批次使用';
export const FIRST_USE_SUPERSEDED = '未被任何批次使用（已被后续修改替代）';
