import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { api, ApiError, qs } from '../api/client';
import { SOURCE_LABEL, type ConfirmResult, type Page, type ParamItem, type ParamSummary, type Store } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { EmptyState } from '../components/EmptyState';
import { Pager } from '../components/Pager';
import { ParamEditDialog } from '../components/ParamEditDialog';
import { ParamHistoryDrawer } from '../components/ParamHistoryDrawer';
import { EffectTiming } from '../components/EffectTiming';
import { StickyNotice } from '../components/StickyNotice';
import { useToast } from '../components/Toast';
import { formatDateTime } from '../lib/format';

const PAGE_SIZE = 50;

interface Filters {
  storeCode: string;
  keyword: string;
  paramStatus: '' | 'CONFIGURED' | 'MISSING';
}

const EMPTY: Filters = { storeCode: '', keyword: '', paramStatus: '' };

function key(it: ParamItem) {
  return `${it.storeCode}-${it.productCode}`;
}

export function ParamsPage() {
  const toast = useToast();
  const { setVersion } = useAuth();
  const [stores, setStores] = useState<Store[]>([]);
  const [summary, setSummary] = useState<ParamSummary | null>(null);
  const [searchParams] = useSearchParams();
  const initial: Filters = searchParams.get('paramStatus') === 'MISSING' ? { ...EMPTY, paramStatus: 'MISSING' } : EMPTY;
  const [form, setForm] = useState<Filters>(initial);
  const [applied, setApplied] = useState<Filters>(initial);
  const [page, setPage] = useState(1);
  const [data, setData] = useState<Page<ParamItem> | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [editing, setEditing] = useState<ParamItem | null>(null);
  const [history, setHistory] = useState<ParamItem | null>(null);
  const [flash, setFlash] = useState<string | null>(null);
  const [saved, setSaved] = useState<ConfirmResult | null>(null);

  const loadSummary = useCallback(async () => {
    const s = await api<ParamSummary>('/api/params/summary');
    setSummary(s);
    setVersion(s.currentVersion.versionNo);
  }, [setVersion]);

  const loadList = useCallback(async (f: Filters, p: number) => {
    try {
      const d = await api<Page<ParamItem>>(
        `/api/params${qs({ storeCode: f.storeCode, keyword: f.keyword.trim(), paramStatus: f.paramStatus, page: p, size: PAGE_SIZE })}`,
      );
      setData(d);
      setError(null);
    } catch (e) {
      if (e instanceof ApiError && e.status !== 401) setError(e.message);
    }
  }, []);

  useEffect(() => {
    api<Store[]>('/api/stores').then(setStores).catch(() => {});
    void loadSummary().catch(() => {});
  }, [loadSummary]);

  useEffect(() => {
    void loadList(applied, page);
  }, [applied, page, loadList]);

  function query(f: Filters) {
    setForm(f);
    setApplied(f);
    setPage(1);
  }

  /** 确认保存成功：常驻提示（FR-019）、行高亮、刷新统计与顶栏版本。 */
  function onSaved(r: ConfirmResult) {
    setEditing(null);
    setSaved(r);
    if (r.item) setFlash(key(r.item));
    setVersion(r.versionAfter);
    window.scrollTo(0, 0);
    void loadSummary();
    void loadList(applied, page);
  }

  const onNoChange = useCallback(() => {
    setEditing(null);
    toast('没有改动，未保存。参数版本不变。', 'warn', 5000);
  }, [toast]);

  const onCancelled = useCallback(
    (v: number) => {
      setEditing(null);
      toast(v >= 0 ? `已取消。参数没有保存，参数版本仍为 v${v}。` : '已取消。参数没有保存。', 'info', 4000);
    },
    [toast],
  );

  const v = summary?.currentVersion;
  const versionNote = v
    ? [formatDateTime(v.createdAt), v.createdByName, v.sourceType === 'SEED' ? '预置参数' : SOURCE_LABEL[v.sourceType ?? ''] ?? '']
        .filter(Boolean)
        .join(' · ')
    : '';

  return (
    <>
      <div className="page-head">
        <div>
          <h1>计划参数</h1>
          <div className="muted">
            按门店、商品维护安全库存天数、补货周期和最小起订量。提交后先查看这次修改的影响，确认后才保存；每次保存成功，参数整体形成一个新版本，之后新建的计算批次使用新版本。
          </div>
        </div>
        <div className="actions">
          <Link className="btn" to="/imports">
            批量导入
          </Link>
        </div>
      </div>

      {saved && saved.item && (
        <StickyNotice onClose={() => setSaved(null)}>
          <b>
            已保存：{saved.item.storeCode} {saved.item.storeName} / {saved.item.productCode} {saved.item.productName}。
          </b>
          参数版本 v{saved.versionBefore} → <b>v{saved.versionAfter}</b>，修改历史新增 {saved.revisionCount} 条。
          <EffectTiming timing={saved.timing} mode="saved" />
        </StickyNotice>
      )}

      <div className="card">
        <div className="stats">
          <div className="s">
            <div className="k">当前参数版本</div>
            <div className="v">{v ? `v${v.versionNo}` : '—'}</div>
            <div className="small muted">{versionNote}</div>
          </div>
          <div className="s">
            <div className="k">门店商品</div>
            <div className="v">{summary?.totalCount ?? '—'}</div>
            <div className="small muted">{stores.length ? `${stores.length} 个门店的预置数据` : ''}</div>
          </div>
          <div className="s">
            <div className="k">已设参数</div>
            <div className="v">{summary?.configuredCount ?? '—'}</div>
          </div>
          <div className="s">
            <div className="k">缺少参数</div>
            <div className="v stat-orange">{summary?.missingCount ?? '—'}</div>
            <div className="small">
              <button
                type="button"
                className="link-btn"
                aria-label="查看缺少参数"
                onClick={() => query({ ...EMPTY, paramStatus: 'MISSING' })}
              >
                查看
              </button>{' '}
              <span className="muted">不参与计算</span>
            </div>
          </div>
        </div>
      </div>

      <div className="card">
        <form
          className="filters"
          style={{ marginBottom: 12 }}
          onSubmit={(e) => {
            e.preventDefault();
            query(form);
          }}
        >
          <span className="fgroup">
          <label htmlFor="f-store">门店</label>
          <select id="f-store" value={form.storeCode} onChange={(e) => setForm({ ...form, storeCode: e.target.value })}>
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
            style={{ width: 200 }}
            maxLength={64}
            value={form.keyword}
            onChange={(e) => setForm({ ...form, keyword: e.target.value })}
          />
          </span>
          <span className="fgroup">
          <label htmlFor="f-state">参数状态</label>
          <select
            id="f-state"
            value={form.paramStatus}
            onChange={(e) => setForm({ ...form, paramStatus: e.target.value as Filters['paramStatus'] })}
          >
            <option value="">全部</option>
            <option value="CONFIGURED">已设参数</option>
            <option value="MISSING">缺少参数</option>
          </select>
          </span>
          <button className="btn primary" type="submit">
            查询
          </button>
          <button className="btn" type="button" onClick={() => query(EMPTY)}>
            重置
          </button>
        </form>
        {error && (
          <div className="alert error" role="alert">
            {error}
          </div>
        )}
        <div className="table-wrap">
          <table className="grid" aria-label="计划参数">
            <thead>
              <tr>
                <th>门店</th>
                <th>商品</th>
                <th className="num">安全库存天数</th>
                <th className="num">补货周期（天）</th>
                <th className="num">最小起订量</th>
                <th>最后修改人</th>
                <th>最后修改时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              {data?.items.map((it) => {
                const k = key(it);
                const cls = k === flash ? 'hl' : it.missing ? 'missing' : undefined;
                return (
                  <tr key={k} className={cls}>
                    <td>
                      {it.storeCode} {it.storeName}
                    </td>
                    <td>
                      {it.productCode} {it.productName}
                    </td>
                    {it.missing ? (
                      <>
                        <td colSpan={3} className="center">
                          <span className="tag orange">缺少参数，不参与计算</span>
                        </td>
                        <td>—</td>
                        <td>—</td>
                        <td>
                          <button className="btn link" type="button" aria-label={`设置参数 ${k}`} onClick={() => setEditing(it)}>
                            设置参数
                          </button>
                        </td>
                      </>
                    ) : (
                      <>
                        <td className="num">{it.safetyDays}</td>
                        <td className="num">{it.cycleDays}</td>
                        <td className="num">{it.moq}</td>
                        <td>{it.updatedByName ?? '—'}</td>
                        <td>{it.updatedAt ? formatDateTime(it.updatedAt) : '—'}</td>
                        <td>
                          <div className="ops">
                            <button className="btn link" type="button" aria-label={`编辑 ${k}`} onClick={() => setEditing(it)}>
                              编辑
                            </button>
                            <button className="btn link" type="button" aria-label={`历史 ${k}`} onClick={() => setHistory(it)}>
                              历史
                            </button>
                          </div>
                        </td>
                      </>
                    )}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        {data == null && !error && <div className="loading">正在加载……</div>}
        {data && data.items.length === 0 && (
          <EmptyState>
            没有符合条件的门店商品。
            <br />
            <span className="small">
              请检查门店、商品条件，或{' '}
              <button type="button" className="link-btn" onClick={() => query(EMPTY)}>
                清除条件
              </button>
              。参数只能维护系统中已有的门店商品。
            </span>
          </EmptyState>
        )}
        {data && data.items.length > 0 && <Pager total={data.total} page={data.page} size={data.size} onGo={setPage} />}
      </div>

      {editing && (
        <ParamEditDialog
          item={editing}
          onClose={() => setEditing(null)}
          onSaved={onSaved}
          onNoChange={onNoChange}
          onCancelled={onCancelled}
        />
      )}
      {history && <ParamHistoryDrawer item={history} onClose={() => setHistory(null)} />}
    </>
  );
}
