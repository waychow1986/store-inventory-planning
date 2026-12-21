import { useEffect, useState } from 'react';
import { api, ApiError } from '../api/client';
import type { HistoryEntry, HistoryValues, ParamItem } from '../api/types';
import { formatDateTime } from '../lib/format';
import { EmptyState } from './EmptyState';
import { Modal } from './Modal';

const KEYS: (keyof HistoryValues)[] = ['safetyDays', 'cycleDays', 'moq'];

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

export function ParamHistoryDrawer({ item, onClose }: { item: ParamItem; onClose: () => void }) {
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
            按时间倒序，共 {rows.length} 条。改前值为空表示新建参数。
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
