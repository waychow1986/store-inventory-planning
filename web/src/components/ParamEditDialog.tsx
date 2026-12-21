import { useCallback, useState } from 'react';
import { api, ApiError, type FieldErrorItem } from '../api/client';
import type { ConfirmResult, ParamItem, ParamValues, SinglePreview, SinglePreviewResult } from '../api/types';
import { toJsonNumber } from '../lib/format';
import { Modal } from './Modal';
import { ChangesBlock, SingleImpactPreview } from './SingleImpactPreview';

interface Props {
  item: ParamItem;
  onClose: () => void;
  /** 确认保存成功。 */
  onSaved: (r: ConfirmResult) => void;
  /** 三项都与现值相同（不出预览，FR-002）。 */
  onNoChange: () => void;
  /** 在预览中取消（参数没有保存）。 */
  onCancelled: (version: number) => void;
}

const FIELDS = [
  { key: 'safetyDays', label: '安全库存天数', display: '安全库存天数', hint: '0～60 的整数' },
  { key: 'cycleDays', label: '补货周期', display: '补货周期（天）', hint: '1～30 的整数' },
  { key: 'moq', label: '最小起订量', display: '最小起订量', hint: '不小于 0 的整数' },
] as const;

type Key = (typeof FIELDS)[number]['key'];

/** 编辑 → 估算中 → 预览 / 估算失败；确认冲突时回到编辑（计划 5.8）。 */
type Phase = 'edit' | 'estimating' | 'preview' | 'failed';

interface Conflict {
  previewVersion: number;
  currentVersion: number;
}

function pathOf(item: ParamItem) {
  return `/api/params/${encodeURIComponent(item.storeCode)}/${encodeURIComponent(item.productCode)}`;
}

function cancelQuietly(previewId: string) {
  void api(`/api/param-previews/${encodeURIComponent(previewId)}/cancellation`, { method: 'POST' }).catch(() => {});
}

export function ParamEditDialog({ item, onClose, onSaved, onNoChange, onCancelled }: Props) {
  const isNew = item.missing;
  const [phase, setPhase] = useState<Phase>('edit');
  const [values, setValues] = useState<Record<Key, string>>({
    safetyDays: item.safetyDays == null ? '' : String(item.safetyDays),
    cycleDays: item.cycleDays == null ? '' : String(item.cycleDays),
    moq: item.moq == null ? '' : String(item.moq),
  });
  const [errors, setErrors] = useState<Partial<Record<Key, string>>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [conflict, setConflict] = useState<Conflict | null>(null);
  const [preview, setPreview] = useState<SinglePreview | null>(null);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const current: ParamValues | null = isNew ? null : { safetyDays: item.safetyDays!, cycleDays: item.cycleDays!, moq: item.moq! };

  async function requestPreview() {
    setBusy(true);
    setFormError(null);
    setPreviewError(null);
    const body = {
      safetyDays: toJsonNumber(values.safetyDays),
      cycleDays: toJsonNumber(values.cycleDays),
      moq: toJsonNumber(values.moq),
    };
    try {
      // 校验在服务端进行；不合规时仍停留在编辑框（ERR-1）
      const timer = window.setTimeout(() => setPhase('estimating'), 150);
      let r: SinglePreviewResult;
      try {
        r = await api<SinglePreviewResult>(`${pathOf(item)}/impact-preview`, { method: 'POST', body });
      } finally {
        window.clearTimeout(timer);
      }
      setErrors({});
      if (!r.changed || !r.preview) {
        onNoChange();
        return;
      }
      setConflict(null);
      setPreview(r.preview);
      setPhase('preview');
    } catch (e) {
      if (e instanceof ApiError && e.fieldErrors) {
        const next: Partial<Record<Key, string>> = {};
        e.fieldErrors.forEach((fe: FieldErrorItem) => {
          next[fe.field as Key] = fe.message;
        });
        setErrors(next);
        setFormError(e.message);
        setPhase('edit');
      } else if (e instanceof ApiError && e.status === 401) {
        // 已转到登录页
      } else if (e instanceof ApiError && e.code === 'IMPACT_ESTIMATE_FAILED') {
        setPreview(null);
        setPhase('failed');
      } else {
        setFormError(e instanceof ApiError ? e.message : '系统暂时无法完成操作，请稍后重试');
        setPhase('edit');
      }
    } finally {
      setBusy(false);
    }
  }

  async function confirm() {
    if (!preview) return;
    setBusy(true);
    setPreviewError(null);
    try {
      const r = await api<ConfirmResult>(`/api/param-previews/${encodeURIComponent(preview.previewId)}/confirmation`, { method: 'POST' });
      onSaved(r);
    } catch (e) {
      if (e instanceof ApiError && e.code === 'PARAM_VERSION_CHANGED') {
        const b = e.body as { previewVersion?: number; currentVersion?: number };
        setConflict({ previewVersion: b.previewVersion ?? preview.baseVersion, currentVersion: b.currentVersion ?? preview.baseVersion });
        setPreview(null);
        setPhase('edit');
      } else if (e instanceof ApiError && e.status === 401) {
        // 已转到登录页（预览作废，参数没有保存）
      } else {
        setPreviewError(e instanceof ApiError ? e.message : '系统暂时无法完成操作，请稍后重试');
      }
    } finally {
      setBusy(false);
    }
  }

  const cancelPreview = useCallback(() => {
    const base = preview?.baseVersion;
    if (preview) cancelQuietly(preview.previewId);
    onCancelled(base ?? -1);
  }, [preview, onCancelled]);

  function backToEdit() {
    if (preview) cancelQuietly(preview.previewId);
    setPreview(null);
    setPhase('edit');
  }

  if (phase !== 'edit') {
    const parsedAfter: ParamValues = {
      safetyDays: Number(values.safetyDays),
      cycleDays: Number(values.cycleDays),
      moq: Number(values.moq),
    };
    let footer;
    if (phase === 'failed') {
      footer = (
        <>
          <button className="btn" type="button" onClick={cancelPreview}>
            取消
          </button>
          <button className="btn primary" type="button" disabled={busy} onClick={() => void requestPreview()}>
            重试
          </button>
        </>
      );
    } else {
      footer = (
        <>
          <button className="btn" type="button" disabled={phase !== 'preview' || busy} onClick={backToEdit}>
            返回修改
          </button>
          <button className="btn" type="button" onClick={cancelPreview}>
            取消
          </button>
          <button className="btn primary" type="button" disabled={phase !== 'preview' || busy} onClick={() => void confirm()}>
            确认保存
          </button>
        </>
      );
    }
    return (
      <Modal title="保存前确认：这次修改的影响" onClose={cancelPreview} xwide footer={footer}>
        {phase === 'estimating' && (
          <div className="loading" role="status">
            <span className="spin" />
            正在按最近一次已完成批次估算影响……参数还没有保存。
          </div>
        )}
        {phase === 'failed' && (
          <>
            <div className="alert error" role="alert">
              <b>暂时无法估算这次修改的影响，参数没有保存。</b>请稍后重试；如果一直失败，请联系系统管理员。
            </div>
            <ChangesBlock item={item} before={current} after={parsedAfter} />
          </>
        )}
        {phase === 'preview' && preview && (
          <>
            {previewError && (
              <div className="alert error" role="alert">
                {previewError}
              </div>
            )}
            <SingleImpactPreview preview={preview} item={item} />
          </>
        )}
      </Modal>
    );
  }

  return (
    <Modal
      title={isNew ? '设置参数（新建）' : '编辑参数'}
      onClose={onClose}
      footer={
        <>
          <button className="btn" type="button" onClick={onClose}>
            取消
          </button>
          <button className="btn primary" type="button" onClick={() => void requestPreview()} disabled={busy}>
            {conflict ? '重新查看影响' : '下一步：查看影响'}
          </button>
        </>
      }
    >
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
      {conflict && (
        <div className="alert error" role="alert">
          <b>参数已被他人修改，请重新查看影响后再保存。</b>
          <br />
          打开预览时参数版本为 v{conflict.previewVersion}，现在为 v{conflict.currentVersion}。你的修改没有保存，下面保留了你填的值。
        </div>
      )}
      {formError && (
        <div className="alert error" role="alert">
          {formError}
        </div>
      )}
      {isNew && !formError && !conflict && (
        <div className="alert info">这个门店商品还没有参数，目前不参与计算。保存后，之后新建的批次会为它算出补货建议。</div>
      )}
      <form
        onSubmit={(e) => {
          e.preventDefault();
          void requestPreview();
        }}
      >
        {FIELDS.map((f) => {
          const err = errors[f.key];
          const errId = `err-${f.key}`;
          const hintId = `hint-${f.key}`;
          return (
            <div className="field" key={f.key}>
              <label htmlFor={`in-${f.key}`}>
                {f.display} <span aria-hidden="true">*</span>
              </label>
              <input
                id={`in-${f.key}`}
                type="text"
                inputMode="numeric"
                aria-label={f.label}
                aria-invalid={err ? true : undefined}
                aria-describedby={err ? `${errId} ${hintId}` : hintId}
                className={err ? 'err' : undefined}
                value={values[f.key]}
                onChange={(e) => setValues((v) => ({ ...v, [f.key]: e.target.value }))}
              />
              <div className="hint" id={hintId}>
                {f.hint}
              </div>
              {err && (
                <div className="error" id={errId}>
                  {err}
                </div>
              )}
            </div>
          );
        })}
        <button type="submit" hidden aria-hidden="true" tabIndex={-1} />
      </form>
      <div className="small muted">提交后先显示这次修改的影响，此时还没有保存。</div>
    </Modal>
  );
}
