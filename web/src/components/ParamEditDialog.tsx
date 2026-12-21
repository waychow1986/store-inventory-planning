import { useState } from 'react';
import { api, ApiError, type FieldErrorItem } from '../api/client';
import type { ParamItem, SaveResult } from '../api/types';
import { toJsonNumber } from '../lib/format';
import { Modal } from './Modal';

interface Props {
  item: ParamItem;
  onClose: () => void;
  onSaved: (r: SaveResult) => void;
}

const FIELDS = [
  { key: 'safetyDays', label: '安全库存天数', display: '安全库存天数', hint: '0～60 的整数' },
  { key: 'cycleDays', label: '补货周期', display: '补货周期（天）', hint: '1～30 的整数' },
  { key: 'moq', label: '最小起订量', display: '最小起订量', hint: '不小于 0 的整数' },
] as const;

type Key = (typeof FIELDS)[number]['key'];

export function ParamEditDialog({ item, onClose, onSaved }: Props) {
  const isNew = item.missing;
  const [values, setValues] = useState<Record<Key, string>>({
    safetyDays: item.safetyDays == null ? '' : String(item.safetyDays),
    cycleDays: item.cycleDays == null ? '' : String(item.cycleDays),
    moq: item.moq == null ? '' : String(item.moq),
  });
  const [errors, setErrors] = useState<Partial<Record<Key, string>>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function save() {
    setBusy(true);
    setFormError(null);
    try {
      const body = {
        safetyDays: toJsonNumber(values.safetyDays),
        cycleDays: toJsonNumber(values.cycleDays),
        moq: toJsonNumber(values.moq),
      };
      const r = await api<SaveResult>(
        `/api/params/${encodeURIComponent(item.storeCode)}/${encodeURIComponent(item.productCode)}`,
        { method: 'PUT', body },
      );
      setErrors({});
      onSaved(r);
    } catch (e) {
      if (e instanceof ApiError && e.fieldErrors) {
        const next: Partial<Record<Key, string>> = {};
        e.fieldErrors.forEach((fe: FieldErrorItem) => {
          next[fe.field as Key] = fe.message;
        });
        setErrors(next);
        setFormError(e.message);
      } else if (e instanceof ApiError && e.status === 401) {
        // 已转到登录页
      } else {
        setFormError(e instanceof ApiError ? e.message : '系统暂时无法完成操作，请稍后重试');
      }
    } finally {
      setBusy(false);
    }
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
          <button className="btn primary" type="button" onClick={() => void save()} disabled={busy}>
            保存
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
      {formError && (
        <div className="alert error" role="alert">
          {formError}
        </div>
      )}
      {isNew && !formError && (
        <div className="alert info">这个门店商品还没有参数，目前不参与计算。保存后，之后开始的批次会为它算出补货建议。</div>
      )}
      <form
        onSubmit={(e) => {
          e.preventDefault();
          void save();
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
    </Modal>
  );
}
