import { useEffect, useId, useRef, type ReactNode } from 'react';

interface Props {
  title: ReactNode;
  onClose: () => void;
  children: ReactNode;
  footer?: ReactNode;
  wide?: boolean;
  /** 加宽弹框（影响预览）。 */
  xwide?: boolean;
  /** 抽屉样式（右侧滑出）。 */
  drawer?: boolean;
  ariaLabel?: string;
}

/** 弹框 / 抽屉：role=dialog，Esc 或点遮罩关闭，打开时聚焦第一个输入框。 */
export function Modal({ title, onClose, children, footer, wide, xwide, drawer, ariaLabel }: Props) {
  const id = useId();
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    document.addEventListener('keydown', onKey);
    const first = ref.current?.querySelector<HTMLElement>('input:not([type=hidden]):not([disabled]), button.primary');
    first?.focus();
    return () => document.removeEventListener('keydown', onKey);
  }, [onClose]);
  const cls = drawer ? 'drawer open' : `modal open${xwide ? ' xwide' : wide ? ' wide' : ''}`;
  return (
    <>
      <div className="mask open" onClick={onClose} />
      <div className={cls} role="dialog" aria-modal="true" aria-labelledby={ariaLabel ? undefined : id} aria-label={ariaLabel} ref={ref}>
        <div className="mh">
          <span id={id}>{title}</span>
          <button className="x" type="button" aria-label="关闭" onClick={onClose}>
            ×
          </button>
        </div>
        <div className={drawer ? 'db' : 'mb'}>{children}</div>
        {footer && <div className="mf">{footer}</div>}
      </div>
    </>
  );
}
