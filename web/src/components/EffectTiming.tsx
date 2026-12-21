import { Link } from 'react-router';
import type { EffectTiming as Timing } from '../api/types';
import { formatMinute } from '../lib/format';

const ACTIVE_TEXT: Record<string, string> = { QUEUED: '排队', RUNNING: '计算' };

/**
 * “与计算的先后”（预览中）/“新参数什么时候生效”（保存后）（FR-018、LF-008）：
 * 活动批次、新版本从哪一批开始生效、下一次定时计算、跳过补句、保存不自动计算。
 */
export function EffectTiming({ timing, mode }: { timing: Timing; mode: 'preview' | 'saved' }) {
  const title = mode === 'preview' ? '与计算的先后' : '新参数什么时候生效';
  const a = timing.activeBatch;
  const s = timing.schedule;
  return (
    <section className="timing" aria-label={title}>
      <h3>{title}</h3>
      <ul>
        <li>
          {a ? (
            <>
              批次 <b>{a.batchNo}</b> 正在{ACTIVE_TEXT[a.status] ?? '计算'}，使用参数版本 <b>v{a.paramVersionNo}</b>。
              <b>新参数不影响这一批，从之后新建的批次开始生效。</b>
            </>
          ) : (
            '当前没有批次在排队或计算中。'
          )}
        </li>
        <li>
          {mode === 'preview' ? (
            <>
              确认后生成参数版本 <b>v{timing.nextVersion}</b>（当前 v{timing.currentVersion}），从保存之后新建的第一个计算批次开始生效（定时或手动触发都算）。
            </>
          ) : (
            <>
              新参数版本 <b>v{timing.currentVersion}</b> 从之后新建的第一个计算批次开始生效（定时或手动触发都算）。
            </>
          )}
        </li>
        <li>
          {s.available && s.nextTriggerAt ? (
            <>
              下一次定时计算：<b>{formatMinute(s.nextTriggerAt)}</b>（{s.description}）。
              {a && <span className="muted">如果到时批次 {a.batchNo} 仍在计算，这次定时计算会被跳过。</span>}
            </>
          ) : (
            <span className="warn-text">暂时无法获取下一次定时计算时间。</span>
          )}
        </li>
        <li>
          保存参数不会自动开始计算。<Link to="/batches">去计算批次</Link>
        </li>
      </ul>
    </section>
  );
}
