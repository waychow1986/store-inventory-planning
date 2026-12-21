import { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { api, ApiError, qs } from '../api/client';
import type { Batch, BatchPage, ScheduleInfo, TriggerPreview } from '../api/types';
import { BatchStatusTag } from '../components/BatchStatusTag';
import { EmptyState } from '../components/EmptyState';
import { Modal } from '../components/Modal';
import { Pager } from '../components/Pager';
import { useToast } from '../components/Toast';
import { formatDateTime } from '../lib/format';
import { BATCH_STATUS, triggerText } from '../lib/labels';

const PAGE_SIZE = 20;
const REFRESH_MS = 10_000;

export function BatchesPage() {
  const toast = useToast();
  const [page, setPage] = useState(1);
  const [data, setData] = useState<BatchPage | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [schedule, setSchedule] = useState<ScheduleInfo | null>(null);
  const [preview, setPreview] = useState<TriggerPreview | null>(null);
  const [conflict, setConflict] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [fresh, setFresh] = useState<string | null>(null);
  const [missingNow, setMissingNow] = useState<number | null>(null);
  const statuses = useRef<Map<string, string>>(new Map());

  const load = useCallback(
    async (background: boolean) => {
      try {
        const d = await api<BatchPage>(`/api/batches${qs({ page, size: PAGE_SIZE })}`, { background });
        const prev = statuses.current;
        d.items.forEach((b) => {
          const before = prev.get(b.batchNo);
          if (before && before !== b.status && (before === 'QUEUED' || before === 'RUNNING')) {
            if (b.status === 'SUCCEEDED') {
              toast(
                <>
                  批次 {b.batchNo} 计算成功，<Link to={`/suggestions?batch=${encodeURIComponent(b.batchNo)}`}>查看补货建议</Link>
                </>,
                'success',
                6000,
              );
            } else if (b.status === 'FAILED') {
              toast(`批次 ${b.batchNo} 计算失败：${b.failureReason ?? ''}`, 'error', 6000);
            }
          }
        });
        statuses.current = new Map(d.items.map((b) => [b.batchNo, b.status]));
        setData(d);
        setError(null);
        if (!d.active) setConflict(null);
      } catch (e) {
        if (e instanceof ApiError && e.status !== 401 && !background) setError(e.message);
      }
    },
    [page, toast],
  );

  useEffect(() => {
    void load(false);
    const t = window.setInterval(() => void load(true), REFRESH_MS);
    return () => window.clearInterval(t);
  }, [load]);

  useEffect(() => {
    api<ScheduleInfo>('/api/schedule')
      .then(setSchedule)
      .catch(() => setSchedule({ registered: false, enabled: false, cron: null, nextTriggerAt: null, description: '' }));
    api<TriggerPreview>('/api/batches/trigger-preview')
      .then((p) => setMissingNow(p.missingParamCount))
      .catch(() => {});
  }, []);

  async function openTrigger() {
    setConflict(null);
    try {
      const p = await api<TriggerPreview>('/api/batches/trigger-preview');
      if (p.active) {
        setConflict(p.active.batchNo);
        void load(false);
        return;
      }
      setPreview(p);
    } catch (e) {
      if (e instanceof ApiError && e.status !== 401) toast(e.message, 'error');
    }
  }

  async function start() {
    setBusy(true);
    try {
      const b = await api<Batch>('/api/batches', { method: 'POST', body: {} });
      setPreview(null);
      setFresh(b.batchNo);
      setPage(1);
      statuses.current.set(b.batchNo, b.status);
      toast(`已创建批次 ${b.batchNo}，正在后台计算。你可以继续其他操作。`, 'success', 5000);
      void load(false);
    } catch (e) {
      setPreview(null);
      if (e instanceof ApiError && e.code === 'BATCH_IN_PROGRESS') {
        setConflict(typeof e.body.activeBatchNo === 'string' ? e.body.activeBatchNo : '');
        void load(false);
      } else if (e instanceof ApiError && e.status !== 401) {
        toast(e.message, 'error', 5000);
      }
    } finally {
      setBusy(false);
    }
  }

  const active = data?.active ?? null;
  const scheduleText = schedule
    ? schedule.registered && schedule.description
      ? `定时计算：${schedule.description}${schedule.enabled ? '' : '（已停用）'}。`
      : '定时规则暂时无法读取。'
    : '正在读取定时规则……';

  return (
    <>
      <div className="page-head">
        <div>
          <h1>计算批次</h1>
          <div className="muted">
            每天 02:00 自动计算一批，也可以手动触发。每批在开始时锁定当时最新的参数版本，整批按这一版计算；计算过程中修改或导入的参数只影响之后的批次。
          </div>
        </div>
        <div className="actions">
          <button className="btn" type="button" onClick={() => void load(false)}>
            刷新
          </button>
          <button className="btn primary" type="button" onClick={() => void openTrigger()}>
            手动触发计算
          </button>
        </div>
      </div>

      {conflict !== null && (
        <div className="alert error" role="alert">
          <b>已有批次在计算</b>
          {conflict ? `（批次 ${conflict}）` : ''}，请等它完成后再触发。没有新建批次。
        </div>
      )}
      {active && (
        <div className="alert info banner" role="status" aria-label="活动批次">
          <span className="spin" aria-hidden="true" />
          <span>
            批次 <b>{active.batchNo}</b> 正在{active.status === 'QUEUED' ? '排队' : '计算'}（参数版本 v{active.paramVersionNo}）。完成前不能再触发新的计算。
          </span>
        </div>
      )}

      <div className="card">
        <div className="filters" style={{ justifyContent: 'space-between', marginBottom: 10 }}>
          <div className="small muted">
            {scheduleText}同一时间只允许一批在排队或计算中；定时时间到时已有批次在计算，本次定时记为“已跳过”。
          </div>
          <div className="small muted">本页每 10 秒自动刷新状态</div>
        </div>
        {error && (
          <div className="alert error" role="alert">
            {error}
          </div>
        )}
        <div className="table-wrap">
          <table className="grid" aria-label="计算批次">
            <thead>
              <tr>
                <th>批次号</th>
                <th>触发方式</th>
                <th>状态</th>
                <th>开始计算时间</th>
                <th>完成时间</th>
                <th>参数版本</th>
                <th className="num">缺少参数</th>
                <th className="num">建议条数</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {data?.items.map((b) => (
                <tr key={b.batchNo} className={b.batchNo === fresh ? 'hl' : undefined}>
                  <td>{b.batchNo}</td>
                  <td>{triggerText(b.triggerType, b.triggeredByName)}</td>
                  <td aria-label={`状态 ${BATCH_STATUS[b.status].text}`}>
                    <BatchStatusTag b={b} />
                  </td>
                  <td>{formatDateTime(b.startedAt)}</td>
                  <td>{b.completedAt ? formatDateTime(b.completedAt) : '—'}</td>
                  <td>{b.paramVersionNo != null ? `v${b.paramVersionNo}` : '—'}</td>
                  <td className="num">
                    {b.missingParamCount == null ? '—' : b.missingParamCount > 0 ? <span className="stat-orange">{b.missingParamCount}</span> : 0}
                  </td>
                  <td className="num">{b.suggestionCount ?? '—'}</td>
                  <td>
                    {b.status === 'SUCCEEDED' ? (
                      <Link to={`/suggestions?batch=${encodeURIComponent(b.batchNo)}`} aria-label={`查看建议 ${b.batchNo}`}>
                        查看建议
                      </Link>
                    ) : (
                      <span className="muted">—</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {data == null && !error && <div className="loading">正在加载……</div>}
        {data && data.items.length === 0 && (
          <EmptyState icon="◷">
            还没有计算批次。
            <br />
            <span className="small">
              系统会在每天 02:00 自动计算；也可以点右上角“手动触发计算”立即计算一批。
              {missingNow != null && (
                <>
                  <br />
                  当前有 {missingNow} 个门店商品缺少参数，它们不参与计算。
                </>
              )}
            </span>
          </EmptyState>
        )}
        {data && data.items.length > 0 && <Pager total={data.total} page={data.page} size={data.size} onGo={setPage} />}
      </div>

      {preview && (
        <Modal
          title="手动触发计算"
          onClose={() => setPreview(null)}
          footer={
            <>
              <button className="btn" type="button" onClick={() => setPreview(null)}>
                取消
              </button>
              <button className="btn primary" type="button" disabled={busy} onClick={() => void start()}>
                开始计算
              </button>
            </>
          }
        >
          <div className="kv">
            <div className="k">参数版本</div>
            <div>
              <b>v{preview.currentParamVersion}</b>（开始计算时锁定；如果确认前有人保存了新参数，以开始时的最新版本为准）
            </div>
            <div className="k">参与计算</div>
            <div>{preview.participatingCount} 个门店商品</div>
            <div className="k">缺少参数</div>
            <div>
              {preview.missingParamCount} 个门店商品，不参与计算
              {preview.missingParamCount > 0 && (
                <>
                  {' · '}
                  <Link to="/params?paramStatus=MISSING" onClick={() => setPreview(null)}>
                    去设置
                  </Link>
                </>
              )}
            </div>
          </div>
          <div className="small muted">计算在后台进行，不需要停留在本页面等待。</div>
        </Modal>
      )}
    </>
  );
}
