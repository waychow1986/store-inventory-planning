import { useEffect, useState } from 'react';
import { api, ApiError, qs } from '../api/client';
import type { ImpactItem, ImportPreview, Page } from '../api/types';
import { formatMinute } from '../lib/format';
import { EffectTiming } from './EffectTiming';
import { FileCard } from './FileCard';
import { Diff, Estimated, NotInBatch, paramStr, SuggestionStatusTag } from './ImpactTable';
import { Pager } from './Pager';

const PAGE_SIZE = 50;

interface Props {
  preview: ImportPreview;
  importedAt: string;
  importedByName: string;
  busy: boolean;
  error: string | null;
  onConfirm: () => void;
  onCancel: () => void;
}

/** 导入影响预览（FR-011、FR-012、LF-011）：统计、门店 / 商品标签、分页明细与筛选、与计算的先后、确认 / 取消。 */
export function ImportImpactPreview({ preview: p, importedAt, importedByName, busy, error, onConfirm, onCancel }: Props) {
  const [store, setStore] = useState('');
  const [changedOnly, setChangedOnly] = useState(false);
  const [page, setPage] = useState(1);
  const [items, setItems] = useState<Page<ImpactItem> | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const cb = p.compareBatch;
  const im = p.impact;

  useEffect(() => {
    let alive = true;
    api<Page<ImpactItem>>(
      `/api/param-previews/${encodeURIComponent(p.previewId)}/items${qs({
        storeCode: store,
        changedOnly: changedOnly ? 'true' : undefined,
        page,
        size: PAGE_SIZE,
      })}`,
    )
      .then((d) => {
        if (!alive) return;
        setItems(d);
        setLoadError(null);
      })
      .catch((e: unknown) => {
        if (alive && !(e instanceof ApiError && e.status === 401)) setLoadError(e instanceof ApiError ? e.message : '加载失败');
      });
    return () => {
      alive = false;
    };
  }, [p.previewId, store, changedOnly, page]);

  return (
    <section aria-label="导入影响预览">
      <div className="card">
        <div className="alert warn">
          <b>校验全部通过，参数还没有生效。</b>请查看这次导入的影响，确认后才一次生效；取消则什么都不改。离开本页视为取消。
        </div>
        <FileCard name={p.fileName} info={`${p.dataRowCount} 行数据 · ${formatMinute(importedAt)} 上传 · ${importedByName}`} />
        <div className="stats" style={{ margin: '16px 0 4px' }}>
          <div className="s">
            <div className="k">文件行数</div>
            <div className="v">{p.dataRowCount}</div>
          </div>
          <div className="s">
            <div className="k">修改参数</div>
            <div className="v">{p.updatedCount}</div>
          </div>
          <div className="s">
            <div className="k">新建参数</div>
            <div className="v">{p.createdCount}</div>
            <div className="small muted">原来缺少参数</div>
          </div>
          <div className="s">
            <div className="k">与现值相同</div>
            <div className="v">{p.unchangedCount}</div>
            <div className="small muted">不列出，不记历史</div>
          </div>
        </div>
      </div>

      <div className="card">
        <h2>对补货建议的影响</h2>
        {!cb || !im ? (
          <div className="alert info">还没有已完成的计算批次，无法估算建议变化。你仍可以确认导入。</div>
        ) : (
          <>
            <div className="kv" style={{ gridTemplateColumns: '150px 1fr' }}>
              <div className="k">对比批次</div>
              <div>
                <b>{cb.batchNo}</b>（最近一次成功的批次 · 参数版本 v{cb.paramVersionNo} · 计算日期 {cb.calcDate}）
              </div>
            </div>
            <div className="stats" style={{ marginBottom: 10 }}>
              <div className="s">
                <div className="k">该批中会变化的建议</div>
                <div className="v">{im.changedCount} 条</div>
                <div className="small muted">其中新增参与计算 {im.newlyIncludedCount} 条</div>
              </div>
              <div className="s">
                <div className="k">数量不变</div>
                <div className="v">{im.unchangedQtyCount} 条</div>
              </div>
              <div className="s">
                <div className="k">建议补货量合计</div>
                <div className="v">
                  {im.qtyBeforeTotal} → {im.qtyAfterTotal}
                </div>
                <div className="small">
                  <Diff value={im.qtyDiffTotal} /> <span className="muted">只含本次涉及的门店商品</span>
                </div>
              </div>
              <div className="s">
                <div className="k">其中已确认的建议</div>
                <div className="v">{im.confirmedCount} 条</div>
                <div className="small muted">导入后显示“参数已变，建议复核”</div>
              </div>
            </div>
            <div className="calc" style={{ marginBottom: 12 }}>
              “改后”是估算：沿用批次 {cb.batchNo} 的计算日期 {cb.calcDate}、该批记下的当前库存和对应日期的需求预测，只把参数换成新值，按现有公式计算（该批未参与计算的门店商品取现在的库存）。不写入任何批次。
            </div>
          </>
        )}
        <div className="sec">
          <h3>涉及的门店（{p.stores.length} 个）</h3>
          <ul className="chips" aria-label="涉及的门店">
            {p.stores.map((s) => (
              <li key={s.code} className="chip">
                {s.code} {s.name} · {s.count}
              </li>
            ))}
          </ul>
        </div>
        <div className="sec">
          <h3>涉及的商品（{p.products.length} 个）</h3>
          <ul className="chips" aria-label="涉及的商品">
            {p.products.map((s) => (
              <li key={s.code} className="chip">
                {s.code} {s.name} · {s.count}
              </li>
            ))}
          </ul>
        </div>

        <div className="filters" style={{ margin: '14px 0 8px' }}>
          <b style={{ marginRight: 8 }}>逐个门店商品（只含与现值不同的 {p.revisionCount} 个）</b>
          <span className="fgroup">
            <label htmlFor="pv-store">门店</label>
            <select
              id="pv-store"
              aria-label="按门店筛选"
              value={store}
              onChange={(e) => {
                setStore(e.target.value);
                setPage(1);
              }}
            >
              <option value="">全部门店</option>
              {p.stores.map((s) => (
                <option key={s.code} value={s.code}>
                  {s.code} {s.name}
                </option>
              ))}
            </select>
          </span>
          {cb && (
            <label>
              <input
                type="checkbox"
                checked={changedOnly}
                onChange={(e) => {
                  setChangedOnly(e.target.checked);
                  setPage(1);
                }}
              />{' '}
              只看建议数量会变化的
            </label>
          )}
        </div>
        {loadError && (
          <div className="alert error" role="alert">
            {loadError}
          </div>
        )}
        <div className="table-wrap">
          <table className="grid" aria-label="导入影响明细">
            <thead>
              <tr>
                <th className="num">行号</th>
                <th>门店</th>
                <th>商品</th>
                <th>
                  参数 现值 → 新值<div className="small muted">安全天数 / 补货周期 / 起订量</div>
                </th>
                {cb && (
                  <>
                    <th className="num">建议补货量 改前</th>
                    <th className="num">
                      改后
                      <Estimated />
                    </th>
                    <th className="num">差值</th>
                    <th>该批建议状态</th>
                  </>
                )}
              </tr>
            </thead>
            <tbody>
              {items?.items.map((r) => (
                <tr key={`${r.storeCode}-${r.productCode}`}>
                  <td className="num">{r.rowNo}</td>
                  <td>
                    {r.storeCode} {r.storeName}
                  </td>
                  <td>
                    {r.productCode} {r.productName}
                  </td>
                  <td>
                    {paramStr(r.before)} → <b>{paramStr(r.after)}</b>
                    {r.before == null && <span className="tag blue" style={{ marginLeft: 6 }}>新建</span>}
                  </td>
                  {cb && (
                    <>
                      <td className="num">{r.inBatch ? r.qtyBefore : <NotInBatch />}</td>
                      <td className="num">
                        <b>{r.qtyAfter}</b>
                      </td>
                      <td className="num">
                        <Diff value={r.qtyDiff} />
                      </td>
                      <td>
                        <SuggestionStatusTag status={r.suggestionStatus} />
                      </td>
                    </>
                  )}
                </tr>
              ))}
              {items && items.items.length === 0 && (
                <tr>
                  <td colSpan={8}>
                    <div className="empty">没有符合条件的门店商品</div>
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
        {items == null && !loadError && <div className="loading">正在加载……</div>}
        {items && items.items.length > 0 && <Pager total={items.total} page={items.page} size={items.size} onGo={setPage} />}
      </div>

      <EffectTiming timing={p.timing} mode="preview" />
      {error && (
        <div className="alert error" role="alert">
          {error}
        </div>
      )}
      <div className="card footer-bar">
        <span className="note small muted">
          确认后：生成一个新的参数版本（v{p.timing.nextVersion}），{p.revisionCount} 个门店商品的修改历史各新增一条（来源为本文件名与行号）。
        </span>
        <button className="btn" type="button" disabled={busy} onClick={onCancel}>
          取消导入
        </button>
        <button className="btn primary" type="button" disabled={busy} onClick={onConfirm}>
          确认导入
        </button>
      </div>
    </section>
  );
}
