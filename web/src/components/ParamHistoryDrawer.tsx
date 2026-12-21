import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { api, ApiError } from '../api/client';
import type { FirstUse, HistoryEntry, HistoryValues } from '../api/types';
import { formatDateTime } from '../lib/format';
import { BATCH_STATUS, FIRST_USE_NOT_YET, FIRST_USE_SUPERSEDED } from '../lib/labels';
import { EmptyState } from './EmptyState';
import { Modal } from './Modal';

const KEYS: (keyof HistoryValues)[] = ['safetyDays', 'cycleDays', 'moq'];

/** 修改历史抽屉的对象：门店商品的编码与名称（计划参数页、补货建议页共用）。 */
export interface StoreProductRef {
  storeCode: string;
  storeName: string;
  productCode: string;
  productName: string;
}

function Cell({ h, k }: { h: HistoryEntry; k: keyof HistoryValues }) {
  const a = h.after[k];
  if (h.before && h.before[k] === a) {
    return <td className="num muted">{a}</td>;
  }
  return (
    <td className="num">
      {h.before == null ? <span className="muted">（空）</span> : <span className="strike">{h.before[k]}</span>} → <b>{a}</b>
    </td>
  );
}

export function sourceText(h: Pick<HistoryEntry, 'sourceType' | 'importFileName' | 'importRowNo'>): string {
  if (h.sourceType === 'IMPORT') return `导入：${h.importFileName ?? ''} 第 ${h.importRowNo ?? '?'} 行`;
  return '单条保存';
}

/** “首次用上的批次”单元格（FR-022、LF-009）。 */
export function FirstUseCell({ f }: { f: FirstUse | undefined }) {
  if (!f) return <span className="muted">—</span>;
  if (f.kind === 'USED' && f.batchNo) {
    const st = BATCH_STATUS[f.batchStatus ?? ''];
    return (
      <>
        <Link to="/batches">{f.batchNo}</Link> {st && <span className={`tag ${st.tag}`}>{st.text}</span>}
        {f.batchStatus === 'FAILED' && <div className="small muted">该批失败，没有产生补货建议</div>}
      </>
    );
  }
  if (f.kind === 'SUPERSEDED') return <span className="muted">{FIRST_USE_SUPERSEDED}</span>;
  return (
    <>
      <span className="tag gray">{FIRST_USE_NOT_YET}</span>
      <div className="small muted">将由之后新建的第一个批次使用</div>
    </>
  );
}

export function ParamHistoryDrawer({ item, onClose }: { item: StoreProductRef; onClose: () => void }) {
  const [rows, setRows] = useState<HistoryEntry[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api<HistoryEntry[]>(`/api/params/${encodeURIComponent(item.storeCode)}/${encodeURIComponent(item.productCode)}/history`)
      .then(setRows)
      .catch((e: unknown) => setError(e instanceof ApiError ? e.message : '加载失败'));
  }, [item.storeCode, item.productCode]);

  return (
    <Modal title="修改历史" onClose={onClose} drawer ariaLabel="修改历史">
      <div className="kv">
        <div className="k">门店</div>
        <div>
          {item.storeCode} {item.storeName}
        </div>
        <div className="k">商品</div>
        <div>
          {item.productCode} {item.productName}
        </div>
      </div>
      {error && (
        <div className="alert error" role="alert">
          {error}
        </div>
      )}
      {rows == null && !error && <div className="loading">正在加载……</div>}
      {rows && (
        <>
          <div className="small muted" style={{ marginBottom: 8 }}>
            按时间倒序，共 {rows.length} 条。改前值为空表示新建参数。“首次用上的批次”：创建时锁定的参数版本中，这个门店商品的参数正好是这条修改的批次里最早的一个；已跳过的定时记录不算，失败的批次算并显示状态。
          </div>
          <div className="table-wrap">
            <table className="grid" aria-label="修改历史">
              <thead>
                <tr>
                  <th>修改时间</th>
                  <th>修改人</th>
                  <th>来源</th>
                  <th>参数版本</th>
                  <th className="num">安全库存天数</th>
                  <th className="num">补货周期</th>
                  <th className="num">最小起订量</th>
                  <th>首次用上的批次</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((h, i) => (
                  <tr key={i}>
                    <td>{formatDateTime(h.changedAt)}</td>
                    <td>{h.changedByName}</td>
                    <td className="wrap">{sourceText(h)}</td>
                    <td>v{h.versionNo}</td>
                    {KEYS.map((k) => (
                      <Cell key={k} h={h} k={k} />
                    ))}
                    <td className="wrap">
                      <FirstUseCell f={h.firstUse} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {rows.length === 0 && <EmptyState icon="🕘">还没有修改记录</EmptyState>}
        </>
      )}
    </Modal>
  );
}
