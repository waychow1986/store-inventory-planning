import { useId, useRef, useState } from 'react';
import type { ReviewInfo } from '../api/types';
import { formatMinute } from '../lib/format';
import { REVIEW_TEXT } from '../lib/labels';
import { sourceText } from './ParamHistoryDrawer';

/** 说明文字（R10）：本批参数版本、之后最近一次修改（版本、时间、人、来源），现值与本批相同时注明仍算修改过。 */
export function reviewTipText(r: ReviewInfo): string {
  const c = r.latestChange;
  return (
    `本批使用参数版本 v${r.batchParamVersion}；这个门店商品的参数在之后被修改过（最近一次：v${c.versionNo}，${formatMinute(c.changedAt)}，` +
    `${c.changedByName}，${sourceText(c)}）` +
    (r.currentSameAsBatch ? '，现值与本批所用参数相同，但仍算修改过' : '') +
    '。确认数量和“已确认”状态不变。'
  );
}

/** “参数已变，建议复核”标记：悬停或键盘聚焦时显示说明（role=tooltip，aria-describedby 关联）。 */
export function ReviewMark({ review }: { review: ReviewInfo }) {
  const id = useId();
  const ref = useRef<HTMLSpanElement>(null);
  const [pos, setPos] = useState<{ left: number; top: number } | null>(null);
  // 说明框用固定定位，避免被表格的横向滚动容器裁掉
  const show = () => {
    const r = ref.current?.getBoundingClientRect();
    if (r) setPos({ left: Math.max(8, Math.min(r.left, window.innerWidth - 356)), top: r.bottom + 6 });
  };
  const hide = () => setPos(null);
  return (
    <span ref={ref} className="review" tabIndex={0} aria-describedby={id} onMouseEnter={show} onMouseLeave={hide} onFocus={show} onBlur={hide}>
      {REVIEW_TEXT}
      <span id={id} role="tooltip" className="review-tip" hidden={!pos} style={pos ? { left: pos.left, top: pos.top } : undefined}>
        {reviewTipText(review)}
      </span>
    </span>
  );
}
