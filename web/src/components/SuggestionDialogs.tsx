import { useEffect, useState } from 'react';
import { api, ApiError } from '../api/client';
import type { AdjustmentLog, ExportCreated, Suggestion } from '../api/types';
import { formatDateTime, formatMinute, toJsonNumber } from '../lib/format';
import { SUGGESTION_STATUS } from '../lib/labels';
import { EmptyState } from './EmptyState';
import { Modal } from './Modal';

function spName(s: Suggestion) {
  return `${s.storeCode} ${s.storeName} / ${s.productCode} ${s.productName}`;
}

export function currentQty(s: Suggestion) {
  return s.adjustedQty ?? s.suggestedQty;
}

export function AdjustDialog({
  s,
  paramVersionNo,
  onClose,
  onDone,
}: {
  s: Suggestion;
  paramVersionNo: number;
  onClose: () => void;
  onDone: (changed: boolean, updated: Suggestion | null, error?: ApiError) => void;
}) {
  const [value, setValue] = useState(String(currentQty(s)));
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function save() {
    setBusy(true);
    try {
      const r = await api<{ changed: boolean; suggestion: Suggestion }>(`/api/suggestions/${s.id}/adjustment`, {
        method: 'PUT',
        body: { quantity: toJsonNumber(value) },
      });
      onDone(r.changed, r.suggestion);
    } catch (e) {
      if (e instanceof ApiError && e.status === 400) {
        setError(`${e.fieldErrors?.[0]?.message ?? e.message}，未保存`);
      } else if (e instanceof ApiError && e.status === 409) {
        onDone(false, null, e);
      } else if (e instanceof ApiError && e.status !== 401) {
        setError(e.message);
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <Modal
      title="调整数量"
      onClose={onClose}
      footer={
        <>
          <button className="btn" type="button" onClick={onClose}>
            取消
          </button>
          <button className="btn primary" type="button" disabled={busy} onClick={() => void save()}>
            保存
          </button>
        </>
      }
    >
      <div className="kv">
        <div className="k">门店商品</div>
        <div>{spName(s)}</div>
        <div className="k">建议补货量</div>
        <div>{s.suggestedQty}</div>
        <div className="k">最小起订量</div>
        <div>
          {s.moq}（参数版本 v{paramVersionNo}）
        </div>
        {s.adjustedQty != null && (
          <>
            <div className="k">当前调整数量</div>
            <div>{s.adjustedQty}</div>
          </>
        )}
      </div>
      <form
        onSubmit={(e) => {
          e.preventDefault();
          void save();
        }}
      >
        <div className="field">
          <label htmlFor="adj-qty">
            调整后数量 <span aria-hidden="true">*</span>
          </label>
          <input
            id="adj-qty"
            type="text"
            inputMode="numeric"
            aria-invalid={error ? true : undefined}
            aria-describedby={error ? 'adj-err adj-hint' : 'adj-hint'}
            className={error ? 'err' : undefined}
            value={value}
            onChange={(e) => setValue(e.target.value)}
          />
          <div className="hint" id="adj-hint">
            整数；为 0（本次不补货）或不小于最小起订量 {s.moq}
          </div>
          {error && (
            <div className="error" id="adj-err" role="alert">
              {error}
            </div>
          )}
        </div>
      </form>
      <div className="small muted">调整后状态为“已调整”，确认前可以再次调整；每次调整都会留下记录。</div>
    </Modal>
  );
}

export function ConfirmDialog({
  items,
  onClose,
  onConfirm,
  busy,
}: {
  items: Suggestion[];
  onClose: () => void;
  onConfirm: () => void;
  busy: boolean;
}) {
  const one = items.length === 1 ? items[0] : null;
  return (
    <Modal
      title="确认补货建议"
      onClose={onClose}
      footer={
        <>
          <button className="btn" type="button" onClick={onClose}>
            取消
          </button>
          <button className="btn primary" type="button" disabled={busy} onClick={onConfirm}>
            确认
          </button>
        </>
      }
    >
      {one ? (
        <div className="kv">
          <div className="k">门店商品</div>
          <div>{spName(one)}</div>
          <div className="k">确认数量</div>
          <div>
            <b>{currentQty(one)}</b>
            {one.adjustedQty != null && `（调整后，原建议 ${one.suggestedQty}）`}
          </div>
        </div>
      ) : (
        <p>
          确认选中的 <b>{items.length}</b> 条补货建议？各条按其调整后数量（没有调整的按建议补货量）确认。
        </p>
      )}
      <div className="alert warn" style={{ margin: 0 }}>
        确认后不能再调整。确认只标记状态，不会下发采购单或调拨单。
      </div>
    </Modal>
  );
}

export function AdjustmentLogDrawer({ s, batchLabel, onClose }: { s: Suggestion; batchLabel: string; onClose: () => void }) {
  const [log, setLog] = useState<AdjustmentLog | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    api<AdjustmentLog>(`/api/suggestions/${s.id}/adjustments`)
      .then(setLog)
      .catch((e: unknown) => setError(e instanceof ApiError ? e.message : '加载失败'));
  }, [s.id]);
  const st = SUGGESTION_STATUS[s.status];
  return (
    <Modal title="调整记录" onClose={onClose} drawer ariaLabel="调整记录">
      <div className="kv">
        <div className="k">门店商品</div>
        <div>{spName(s)}</div>
        <div className="k">批次</div>
        <div>{batchLabel}</div>
        <div className="k">建议补货量</div>
        <div>{s.suggestedQty}</div>
        <div className="k">状态</div>
        <div>
          <span className={`tag ${st.tag}`}>{st.text}</span>
          {log?.confirmedByName && ` ${log.confirmedByName} 于 ${formatDateTime(log.confirmedAt)} 确认，确认数量 ${s.confirmedQty ?? ''}`}
        </div>
      </div>
      <h2>调整记录</h2>
      {error && (
        <div className="alert error" role="alert">
          {error}
        </div>
      )}
      {log && log.adjustments.length === 0 && <EmptyState icon="✎">没有调整过，按建议补货量确认</EmptyState>}
      {log && log.adjustments.length > 0 && (
        <table className="grid" aria-label="调整记录">
          <thead>
            <tr>
              <th>修改时间</th>
              <th>修改人</th>
              <th className="num">改前数量</th>
              <th className="num">改后数量</th>
            </tr>
          </thead>
          <tbody>
            {log.adjustments.map((a, i) => (
              <tr key={i}>
                <td>{formatDateTime(a.adjustedAt)}</td>
                <td>{a.adjustedByName}</td>
                <td className="num">{a.beforeQty}</td>
                <td className="num">
                  <b>{a.afterQty}</b>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Modal>
  );
}

export function ExportDialog({ request, onClose }: { request: Record<string, string | boolean | undefined>; onClose: () => void }) {
  const [result, setResult] = useState<ExportCreated | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    api<ExportCreated>('/api/exports', { method: 'POST', body: request })
      .then(setResult)
      .catch((e: unknown) => setError(e instanceof ApiError ? e.message : '导出失败，请稍后重试'));
  }, [request]);
  const link = result ? `${window.location.origin}${result.downloadPath}` : '';
  async function copy() {
    try {
      await navigator.clipboard.writeText(link);
      setCopied(true);
    } catch {
      window.prompt('复制下面的下载链接', link);
    }
  }
  return (
    <Modal
      title="导出补货建议"
      onClose={onClose}
      footer={
        <button className="btn" type="button" onClick={onClose}>
          关闭
        </button>
      }
    >
      {!result && !error && (
        <div style={{ padding: '18px 0', textAlign: 'center' }} role="status">
          <span className="spin" aria-hidden="true" />
          正在生成导出文件……
        </div>
      )}
      {error && (
        <div className="alert error" role="alert">
          {error}
        </div>
      )}
      {result && (
        <>
          <div className="alert success" role="status">
            导出文件已生成，共 <b>{result.rowCount}</b> 条，与当前页面的批次和筛选条件一致。
          </div>
          <div className="kv">
            <div className="k">批次</div>
            <div>
              {result.batchNo}（参数 v{result.paramVersionNo}）
            </div>
            <div className="k">筛选条件</div>
            <div>{result.filtersText}</div>
            <div className="k">文件</div>
            <div>{result.fileName}</div>
            <div className="k">链接有效期</div>
            <div>
              1 小时，至 <b>{formatMinute(result.expiresAt)}</b> 失效
            </div>
          </div>
          <div style={{ display: 'flex', gap: 8, marginBottom: 12, flexWrap: 'wrap' }}>
            <a className="btn primary" href={result.downloadPath}>
              下载文件
            </a>
            <button className="btn" type="button" onClick={() => void copy()}>
              复制链接
            </button>
            {copied && (
              <span className="small muted" role="status" style={{ alignSelf: 'center' }}>
                已复制下载链接
              </span>
            )}
          </div>
          <div className="small muted">
            打开链接需要先登录本系统。文件中的列：门店编码、门店名称、商品编码、商品名称、当前库存、建议库存、建议补货量、调整后数量、状态；另加计算依据：日均预测需求、安全库存天数、补货周期、最小起订量；表头上方注明批次号、参数版本、筛选条件、导出人与导出时间。
          </div>
        </>
      )}
    </Modal>
  );
}
