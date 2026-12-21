import type { Batch } from '../api/types';
import { BATCH_STATUS } from '../lib/labels';

export function BatchStatusTag({ b }: { b: Batch }) {
  const m = BATCH_STATUS[b.status];
  const note = b.status === 'FAILED' ? b.failureReason : b.status === 'SKIPPED' ? b.skippedNote : null;
  return (
    <>
      <span className={`tag ${m.tag}`}>
        {b.status === 'RUNNING' && <span className="spin" aria-hidden="true" />}
        {m.text}
      </span>
      {note && (
        <div className="small" style={{ whiteSpace: 'normal', maxWidth: 280, color: b.status === 'FAILED' ? '#b42318' : '#6b7280' }}>
          {note}
        </div>
      )}
    </>
  );
}
