import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { api, ApiError, qs } from '../api/client';
import type { Page, Store, SuccessfulBatch, Suggestion, SuggestionOverview } from '../api/types';
import { EmptyState } from '../components/EmptyState';
import { ParamHistoryDrawer, type StoreProductRef } from '../components/ParamHistoryDrawer';
import { ReviewMark } from '../components/ReviewMark';
import { Pager } from '../components/Pager';
import { AdjustDialog, AdjustmentLogDrawer, ConfirmDialog, ExportDialog } from '../components/SuggestionDialogs';
import { useToast } from '../components/Toast';
import { formatDateTime, formatMinute } from '../lib/format';
import { useAuth } from '../auth/AuthContext';
import { REVIEW_TEXT, SUGGESTION_STATUS, triggerText } from '../lib/labels';

const PAGE_SIZE = 50;

interface Filters {
  store: string;
  keyword: string;
  status: string;
  /** 只看参数已变、建议复核的（FR-026）。 */
  review: boolean;
}

const NO_FILTERS: Filters = { store: '', keyword: '', status: '', review: false };

function errorText(e: unknown) {
  if (!(e instanceof ApiError)) return '系统暂时无法完成操作，请稍后重试';
  if (e.code === 'INVALID_QUERY_PARAM') {
    const idx = e.message.indexOf('：');
    return idx >= 0 ? e.message.slice(idx + 1) : e.message;
  }
  return e.message;
}

export function SuggestionsPage() {
  const toast = useToast();
  const { me } = useAuth();
  const [params, setParams] = useSearchParams();
  const batchParam = params.get('batch') ?? '';
  const applied: Filters = useMemo(
    () => ({
      store: params.get('store') ?? '',
      keyword: params.get('keyword') ?? '',
      status: params.get('status') ?? '',
      review: params.get('review') === '1',
    }),
    [params],
  );
  const page = Number(params.get('page') ?? '1') || 1;

  const [stores, setStores] = useState<Store[]>([]);
  const [batches, setBatches] = useState<SuccessfulBatch[] | null>(null);
  const [overview, setOverview] = useState<SuggestionOverview | null>(null);
  const [data, setData] = useState<Page<Suggestion> | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [form, setForm] = useState<Filters>(applied);
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const [adjusting, setAdjusting] = useState<Suggestion | null>(null);
  const [confirming, setConfirming] = useState<Suggestion[] | null>(null);
  const [logOf, setLogOf] = useState<Suggestion | null>(null);
  const [exportReq, setExportReq] = useState<Record<string, string | boolean | undefined> | null>(null);
  const [busy, setBusy] = useState(false);
  const [flash, setFlash] = useState<Set<number>>(new Set());
  const [historyOf, setHistoryOf] = useState<StoreProductRef | null>(null);

  useEffect(() => setForm(applied), [applied]);

  useEffect(() => {
    api<Store[]>('/api/stores').then(setStores).catch(() => {});
    api<SuccessfulBatch[]>('/api/batches/successful')
      .then(setBatches)
      .catch(() => setBatches([]));
  }, []);

  const load = useCallback(async () => {
    setError(null);
    try {
      const ov = await api<SuggestionOverview>(`/api/suggestions/overview${qs({ batchNo: batchParam })}`);
      setOverview(ov);
      if (!ov.batch) {
        setData(null);
        return;
      }
      const d = await api<Page<Suggestion>>(
        `/api/suggestions${qs({
          batchNo: ov.batch.batchNo,
          storeCode: applied.store,
          keyword: applied.keyword.trim(),
          status: applied.status,
          reviewNeeded: applied.review && ov.editable ? 'true' : undefined,
          page,
          size: PAGE_SIZE,
        })}`,
      );
      setData(d);
      setSelected(new Set());
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) return;
      setError(errorText(e));
      setData(null);
    }
  }, [batchParam, applied, page]);

  useEffect(() => {
    void load();
  }, [load]);

  function navigate(next: { batch?: string; filters?: Filters; page?: number }) {
    const sp = new URLSearchParams();
    const b = next.batch ?? batchParam;
    const f = next.filters ?? applied;
    if (b) sp.set('batch', b);
    if (f.store) sp.set('store', f.store);
    if (f.keyword.trim()) sp.set('keyword', f.keyword.trim());
    if (f.status) sp.set('status', f.status);
    if (f.review) sp.set('review', '1');
    if (next.page && next.page > 1) sp.set('page', String(next.page));
    setParams(sp);
  }

  const ob = overview?.batch ?? null;
  const editable = !!overview?.editable;
  const batchLabel = ob ? `${ob.batchNo}（参数 v${ob.paramVersionNo}）` : '';

  function afterConflict(e: ApiError) {
    toast(e.message, 'error', 5000);
    void load();
  }

  async function doConfirm() {
    if (!confirming) return;
    setBusy(true);
    try {
      if (confirming.length === 1) {
        await api(`/api/suggestions/${confirming[0].id}/confirmation`, { method: 'POST', body: {} });
        toast('已确认 1 条补货建议', 'success');
      } else {
        const r = await api<{ confirmedCount: number; alreadyConfirmedCount: number }>('/api/suggestions/confirmations', {
          method: 'POST',
          body: { ids: confirming.map((s) => s.id) },
        });
        toast(
          `已确认 ${r.confirmedCount} 条补货建议${r.alreadyConfirmedCount ? `；另有 ${r.alreadyConfirmedCount} 条已是“已确认”，保持原样` : ''}`,
          r.alreadyConfirmedCount ? 'warn' : 'success',
          6000,
        );
      }
      setFlash(new Set(confirming.map((s) => s.id)));
      setConfirming(null);
      void load();
    } catch (e) {
      setConfirming(null);
      if (e instanceof ApiError && e.status === 409) afterConflict(e);
      else if (e instanceof ApiError && e.status !== 401) toast(e.message, 'error', 5000);
    } finally {
      setBusy(false);
    }
  }

  const rows = data?.items ?? [];
  const selectable = rows.filter((r) => r.status !== 'CONFIRMED');
  const allChecked = selectable.length > 0 && selectable.every((r) => selected.has(r.id));

  function toggle(id: number, on: boolean) {
    setSelected((s) => {
      const n = new Set(s);
      if (on) n.add(id);
      else n.delete(id);
      return n;
    });
  }

  return (
    <>
      <div className="page-head">
        <div>
          <h1>补货建议</h1>
          <div className="muted">按批次查看每个门店商品的建议库存和补货量。确认只把建议标为已确认，不会下发采购单或调拨单。</div>
        </div>
        <div className="filters">
          <span className="fgroup">
          <label htmlFor="f-batch">批次</label>
          <select
            id="f-batch"
            style={{ minWidth: 320, maxWidth: '100%' }}
            disabled={!batches || batches.length === 0}
            value={ob?.batchNo ?? batchParam}
            onChange={(e) => navigate({ batch: e.target.value, filters: NO_FILTERS })}
          >
            {(!batches || batches.length === 0) && <option value="">暂无成功批次</option>}
            {batchParam && batches && !batches.some((b) => b.batchNo === batchParam) && <option value={batchParam}>{batchParam}</option>}
            {batches?.map((b) => (
              <option key={b.batchNo} value={b.batchNo}>
                {b.batchNo} · {triggerText(b.triggerType)} · {formatMinute(b.completedAt)} 完成 · 参数 v{b.paramVersionNo}
                {b.latest ? '（最近）' : ''}
              </option>
            ))}
          </select>
          </span>
        </div>
      </div>

      {error && (
        <div className="alert error" role="alert">
          {error}
          {batchParam && (
            <>
              {' '}
              <Link to="/suggestions">查看最近的成功批次</Link>
            </>
          )}
        </div>
      )}

      {!error && overview && !ob && (
        <div className="card">
          <EmptyState icon="▤">
            还没有成功的计算批次，暂无补货建议。
            <br />
            <span className="small">
              系统会在每天 02:00 自动计算，也可以到 <Link to="/batches">计算批次</Link> 手动触发。计算失败的批次不产生补货建议。
            </span>
          </EmptyState>
        </div>
      )}

      {!error && ob && (
        <>
          {!editable && (
            <div className="alert warn" role="alert">
              这是较早的批次（最近的成功批次是{' '}
              <Link to={`/suggestions?batch=${encodeURIComponent(overview?.latestBatchNo ?? '')}`}>{overview?.latestBatchNo}</Link>
              ），只能查看和导出，不能确认或调整。较早批次不显示“参数已变，建议复核”。
            </div>
          )}
          <div className="card">
            <div className="stats">
              <div className="s">
                <div className="k">批次</div>
                <div className="v">{ob.batchNo}</div>
                <div className="small muted">
                  {triggerText(ob.triggerType, ob.triggeredByName)} · {formatDateTime(ob.startedAt)} 开始
                </div>
              </div>
              <div className="s">
                <div className="k">参数版本</div>
                <div className="v">v{ob.paramVersionNo}</div>
                <div className="small muted">
                  {editable && me ? `整批按此版本计算 · 当前参数版本 v${me.currentParamVersion}` : '整批按此版本计算'}
                </div>
              </div>
              <div className="s">
                <div className="k">建议条数</div>
                <div className="v">{ob.suggestionCount}</div>
                <div className="small muted">需补货 {ob.needReplenishCount} 条</div>
              </div>
              <div className="s">
                <div className="k">缺少参数</div>
                <div className="v stat-orange">{ob.missingParamCount}</div>
                <div className="small">
                  <Link to="/params?paramStatus=MISSING">去设置</Link> <span className="muted">未参与计算</span>
                </div>
              </div>
              <div className="s">
                <div className="k">待确认 / 已调整 / 已确认</div>
                <div className="v">
                  <span className="stat-orange">{ob.pendingCount}</span> / <span className="stat-blue">{ob.adjustedCount}</span> /{' '}
                  <span className="stat-green">{ob.confirmedCount}</span>
                </div>
              </div>
              {editable && ob.reviewCount != null && (
                <div className="s">
                  <div className="k">{REVIEW_TEXT}</div>
                  <div className="v stat-orange">{ob.reviewCount}</div>
                  <div className="small">
                    <button type="button" className="link-btn" onClick={() => navigate({ filters: { ...NO_FILTERS, review: true } })}>
                      只看这些
                    </button>{' '}
                    <span className="muted">已确认，确认数量与状态不变</span>
                  </div>
                </div>
              )}
            </div>
          </div>

          <div className="card">
            <form
              className="filters"
              style={{ marginBottom: 12 }}
              onSubmit={(e) => {
                e.preventDefault();
                navigate({ filters: form });
              }}
            >
              <span className="fgroup">
              <label htmlFor="f-store">门店</label>
              <select id="f-store" value={form.store} onChange={(e) => setForm({ ...form, store: e.target.value })}>
                <option value="">全部门店</option>
                {stores.map((s) => (
                  <option key={s.code} value={s.code}>
                    {s.code} {s.name}
                  </option>
                ))}
              </select>
              </span>
              <span className="fgroup">
              <label htmlFor="f-product">商品</label>
              <input
                id="f-product"
                type="text"
                placeholder="商品编码或名称"
                style={{ width: 180 }}
                maxLength={64}
                value={form.keyword}
                onChange={(e) => setForm({ ...form, keyword: e.target.value })}
              />
              </span>
              <span className="fgroup">
              <label htmlFor="f-status">状态</label>
              <select id="f-status" value={form.status} onChange={(e) => setForm({ ...form, status: e.target.value })}>
                <option value="">全部</option>
                <option value="PENDING">待确认</option>
                <option value="ADJUSTED">已调整</option>
                <option value="CONFIRMED">已确认</option>
              </select>
              </span>
              {editable && (
                <label>
                  <input type="checkbox" checked={form.review} onChange={(e) => setForm({ ...form, review: e.target.checked })} />{' '}
                  只看参数已变、建议复核的
                </label>
              )}
              <button className="btn primary" type="submit">
                查询
              </button>
              <button className="btn" type="button" onClick={() => navigate({ filters: NO_FILTERS })}>
                重置
              </button>
              <span style={{ flex: 1 }} />
              {editable && (
                <button
                  className="btn"
                  type="button"
                  disabled={selected.size === 0}
                  aria-label={`批量确认（${selected.size}）`}
                  onClick={() => setConfirming(rows.filter((r) => selected.has(r.id)))}
                >
                  {selected.size ? `批量确认（${selected.size}）` : '批量确认'}
                </button>
              )}
              <button
                className="btn"
                type="button"
                disabled={!data || data.total === 0}
                onClick={() =>
                  setExportReq({
                    batchNo: ob.batchNo,
                    storeCode: applied.store || undefined,
                    keyword: applied.keyword.trim() || undefined,
                    status: applied.status || undefined,
                    reviewNeeded: applied.review && editable ? true : undefined,
                  })
                }
              >
                导出 Excel
              </button>
            </form>
            <div className="small muted" style={{ marginBottom: 8 }}>
              按门店编码、商品编码排序 · 表中同时列出计算依据（日均预测需求保留 2 位小数；三项参数为本批参数版本中的值）
            </div>
            <div className="table-wrap">
              <table className="grid compact sug-grid" aria-label="补货建议">
                <thead>
                  <tr>
                    {editable && (
                      <th className="check-cell">
                        <input
                          type="checkbox"
                          aria-label="全选本页"
                          checked={allChecked}
                          disabled={selectable.length === 0}
                          onChange={(e) => setSelected(e.target.checked ? new Set(selectable.map((r) => r.id)) : new Set())}
                        />
                      </th>
                    )}
                    <th>门店</th>
                    <th>商品</th>
                    <th className="num">当前<br />库存</th>
                    <th className="num">日均<br />预测需求</th>
                    <th className="num">安全库存<br />天数</th>
                    <th className="num">补货<br />周期</th>
                    <th className="num">最小<br />起订量</th>
                    <th className="num">建议<br />库存</th>
                    <th className="num">建议补货量</th>
                    <th className="num">调整后<br />数量</th>
                    <th>状态</th>
                    <th>操作</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((r) => {
                    const key = `${r.storeCode}-${r.productCode}`;
                    const st = SUGGESTION_STATUS[r.status];
                    const done = r.status === 'CONFIRMED';
                    return (
                      <tr key={r.id} className={flash.has(r.id) ? 'hl' : undefined}>
                        {editable && (
                          <td className="check-cell">
                            <input
                              type="checkbox"
                              aria-label={`选择 ${key}`}
                              disabled={done}
                              checked={selected.has(r.id)}
                              onChange={(e) => toggle(r.id, e.target.checked)}
                            />
                          </td>
                        )}
                        <td>
                          {r.storeCode} {r.storeName}
                        </td>
                        <td>
                          {r.productCode} {r.productName}
                        </td>
                        <td className="num">{r.currentStock}</td>
                        <td className="num">{r.avgDailyDemand}</td>
                        <td className="num">{r.safetyDays}</td>
                        <td className="num">{r.cycleDays}</td>
                        <td className="num">{r.moq}</td>
                        <td className="num">{r.suggestedStock}</td>
                        <td className="num">
                          {r.adjustedQty != null ? <span className="strike">{r.suggestedQty}</span> : <b>{r.suggestedQty}</b>}
                          {r.moqApplied && <div className="small muted">按起订量补足</div>}
                        </td>
                        <td className="num">{r.adjustedQty != null ? <b>{r.adjustedQty}</b> : <span className="muted">—</span>}</td>
                        <td className="status-cell">
                          <span className={`tag ${st.tag}`}>{st.text}</span>
                          {editable && r.review && <ReviewMark review={r.review} />}
                        </td>
                        <td>
                          <div className="ops">
                            {editable && !done && (
                              <>
                                <button className="btn link" type="button" aria-label={`确认 ${key}`} onClick={() => setConfirming([r])}>
                                  确认
                                </button>
                                <button className="btn link" type="button" aria-label={`调整 ${key}`} onClick={() => setAdjusting(r)}>
                                  调整
                                </button>
                              </>
                            )}
                            {editable && r.review && (
                              <button
                                className="btn link"
                                type="button"
                                aria-label={`参数历史 ${key}`}
                                onClick={() =>
                                  setHistoryOf({ storeCode: r.storeCode, storeName: r.storeName, productCode: r.productCode, productName: r.productName })
                                }
                              >
                                参数历史
                              </button>
                            )}
                            <button className="btn link" type="button" aria-label={`记录 ${key}`} onClick={() => setLogOf(r)}>
                              记录
                            </button>
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            {data && data.items.length === 0 && (
              <EmptyState>
                当前批次中没有符合条件的补货建议。
                <br />
                <span className="small">
                  缺少参数的门店商品不参与计算，不会出现在这里。{' '}
                  <button type="button" className="link-btn" onClick={() => navigate({ filters: NO_FILTERS })}>
                    清除条件
                  </button>
                </span>
              </EmptyState>
            )}
            {data && data.items.length > 0 && (
              <Pager total={data.total} page={data.page} size={data.size} onGo={(p) => navigate({ page: p })} />
            )}
          </div>
        </>
      )}

      {adjusting && ob && (
        <AdjustDialog
          s={adjusting}
          paramVersionNo={ob.paramVersionNo}
          onClose={() => setAdjusting(null)}
          onDone={(changed, updated, err) => {
            const before = adjusting;
            setAdjusting(null);
            if (err) {
              afterConflict(err);
              return;
            }
            if (!changed) {
              toast('数量没有变化，未保存', 'warn');
              return;
            }
            if (updated) {
              setFlash(new Set([updated.id]));
              toast(
                <>
                  已保存调整：{before.adjustedQty ?? before.suggestedQty} → <b>{updated.adjustedQty}</b>（状态为“已调整”，仍可再次调整）
                </>,
                'success',
                5000,
              );
            }
            void load();
          }}
        />
      )}
      {confirming && <ConfirmDialog items={confirming} busy={busy} onClose={() => setConfirming(null)} onConfirm={() => void doConfirm()} />}
      {logOf && <AdjustmentLogDrawer s={logOf} batchLabel={batchLabel} onClose={() => setLogOf(null)} />}
      {exportReq && <ExportDialog request={exportReq} onClose={() => setExportReq(null)} />}
      {historyOf && <ParamHistoryDrawer item={historyOf} onClose={() => setHistoryOf(null)} />}
    </>
  );
}
