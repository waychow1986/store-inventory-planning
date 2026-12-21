import type { ImpactItem, ParamValues, SuggestionStatusCode } from '../api/types';
import { SUGGESTION_STATUS } from '../lib/labels';

/** 三项参数的简写：安全天数 / 补货周期 / 起订量。 */
export function paramStr(p: ParamValues | null): string {
  return p ? `${p.safetyDays} / ${p.cycleDays} / ${p.moq}` : '（空）';
}

/** 差值：增加为警示色、减少为绿色、不变为灰色（LF-003）。 */
export function Diff({ value }: { value: number | null }) {
  if (value == null) return <span className="muted">—</span>;
  if (value === 0) return <span className="diff-zero">0</span>;
  return <span className={value > 0 ? 'diff-up' : 'diff-down'}>{value > 0 ? `+${value}` : value}</span>;
}

export function SuggestionStatusTag({ status }: { status: SuggestionStatusCode | null }) {
  if (!status) return <span className="muted">—</span>;
  const s = SUGGESTION_STATUS[status];
  return <span className={`tag ${status === 'PENDING' ? 'gray' : status === 'ADJUSTED' ? 'orange' : 'green'}`}>{s?.text ?? status}</span>;
}

export function Estimated() {
  return <span className="est">估算</span>;
}

export function NotInBatch() {
  return <span className="muted">该批未参与计算</span>;
}

/** 单条影响预览中的明细表（一个门店商品）。 */
export function ImpactTable({ item }: { item: ImpactItem }) {
  return (
    <div className="table-wrap">
      <table className="grid compact" aria-label="影响明细">
        <thead>
          <tr>
            <th>门店</th>
            <th>商品</th>
            <th className="num">
              当前库存<div className="small muted">该批记录</div>
            </th>
            <th className="num">建议库存 改前</th>
            <th className="num">
              改后
              <Estimated />
            </th>
            <th className="num">建议补货量 改前</th>
            <th className="num">
              改后
              <Estimated />
            </th>
            <th className="num">差值</th>
            <th>该批建议状态</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td>
              {item.storeCode}
              <div className="small muted">{item.storeName}</div>
            </td>
            <td>
              {item.productCode}
              <div className="small muted">{item.productName}</div>
            </td>
            <td className="num">{item.currentStock ?? '—'}</td>
            <td className="num">{item.inBatch ? item.suggestedStockBefore : <NotInBatch />}</td>
            <td className="num">{item.suggestedStockAfter ?? '—'}</td>
            <td className="num">{item.inBatch ? item.qtyBefore : <NotInBatch />}</td>
            <td className="num">
              <b>{item.qtyAfter ?? '—'}</b>
            </td>
            <td className="num">
              <Diff value={item.qtyDiff} />
            </td>
            <td>
              <SuggestionStatusTag status={item.suggestionStatus} />
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  );
}
