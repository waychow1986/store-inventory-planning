import { Link } from 'react-router';
import type { ParamItem, ParamValues, SinglePreview } from '../api/types';
import { EffectTiming } from './EffectTiming';
import { ImpactTable, paramStr } from './ImpactTable';

const PARAM_ROWS: { key: keyof ParamValues; label: string }[] = [
  { key: 'safetyDays', label: '安全库存天数' },
  { key: 'cycleDays', label: '补货周期（天）' },
  { key: 'moq', label: '最小起订量' },
];

/** 要保存的修改：门店、商品，三项参数的现值、新值与是否修改（FR-003 第 1 项）。 */
export function ChangesBlock({ item, before, after }: { item: ParamItem; before: ParamValues | null; after: ParamValues }) {
  return (
    <div className="sec">
      <h3>要保存的修改</h3>
      <div className="kv" style={{ marginBottom: 8 }}>
        <div className="k">门店</div>
        <div>
          {item.storeCode} {item.storeName}
        </div>
        <div className="k">商品</div>
        <div>
          {item.productCode} {item.productName}
        </div>
      </div>
      <table className="grid" aria-label="要保存的修改">
        <thead>
          <tr>
            <th>参数</th>
            <th className="num">现值</th>
            <th className="num">新值</th>
            <th>是否修改</th>
          </tr>
        </thead>
        <tbody>
          {PARAM_ROWS.map((r) => {
            const b = before ? before[r.key] : null;
            const a = after[r.key];
            return (
              <tr key={r.key}>
                <td>{r.label}</td>
                <td className="num">{b == null ? <span className="muted">（空）</span> : b}</td>
                <td className="num">
                  <b>{a}</b>
                </td>
                <td>{b === a ? <span className="muted">不变</span> : <span className="tag blue">修改</span>}</td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

/** 单条影响预览的内容（LF-002）：提示、要保存的修改、对补货建议的影响、与计算的先后。 */
export function SingleImpactPreview({ preview, item }: { preview: SinglePreview; item: ParamItem }) {
  const it = preview.item;
  const cb = preview.compareBatch;
  const bp = it.batchParams;
  const batchDiffers = bp && it.before && (bp.safetyDays !== it.before.safetyDays || bp.cycleDays !== it.before.cycleDays || bp.moq !== it.before.moq);
  return (
    <>
      <div className="alert warn">
        这是预览，<b>参数还没有保存</b>：参数值、参数版本、修改历史和补货建议都没有变化。确认保存后才生效。
      </div>
      <ChangesBlock item={item} before={it.before} after={it.after} />
      <div className="sec">
        <h3>对补货建议的影响</h3>
        {!cb || !preview.impact ? (
          <div className="alert info" style={{ margin: 0 }}>
            还没有已完成的计算批次，无法估算建议变化。你仍可以确认保存。
          </div>
        ) : (
          <>
            <div className="kv" style={{ gridTemplateColumns: '150px 1fr' }}>
              <div className="k">对比批次</div>
              <div>
                <b>{cb.batchNo}</b>（最近一次成功的批次 · 参数版本 v{cb.paramVersionNo} · 计算日期 {cb.calcDate}）{' '}
                <Link to={`/suggestions?batch=${encodeURIComponent(cb.batchNo)}&store=${encodeURIComponent(it.storeCode)}&keyword=${encodeURIComponent(it.productCode)}`}>
                  在补货建议中查看
                </Link>
              </div>
              <div className="k">该批中会变化的建议</div>
              <div>
                <b style={{ fontSize: 16 }}>{preview.impact.changedCount}</b> 条
                {preview.impact.newlyIncludedCount > 0 && `（新增参与计算 ${preview.impact.newlyIncludedCount} 条）`}
              </div>
            </div>
            <ImpactTable item={it} />
            {batchDiffers && (
              <div className="small muted" style={{ marginTop: 6 }}>
                该批计算时用的参数是 {paramStr(bp)}（v{cb.paramVersionNo}），此后已改为现值，所以“改前”与按现值算出的数量可能不同。
              </div>
            )}
            {it.suggestionStatus === 'CONFIRMED' && (
              <div className="alert info" style={{ margin: '8px 0 0' }}>
                这条建议在批次 {cb.batchNo} 中已确认。保存后，它的确认数量和“已确认”状态都不变，补货建议页上会显示“参数已变，建议复核”。
              </div>
            )}
            <div className="calc" style={{ marginTop: 8 }}>
              “改后”是估算：沿用批次 {cb.batchNo} 的计算日期 {cb.calcDate}、该批记下的当前库存和对应日期的需求预测，只把参数换成新值，按现有公式计算。
              {!it.inBatch && '该门店商品在该批中未参与计算，当前库存取现在的库存。'}
              不写入任何批次；已有批次的建议数量不会改变。
            </div>
          </>
        )}
      </div>
      <EffectTiming timing={preview.timing} mode="preview" />
    </>
  );
}
