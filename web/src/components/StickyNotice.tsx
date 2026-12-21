import type { ReactNode } from 'react';

/** 常驻提示（FR-019、R8）：不自动消失，直到计划员点“关闭提示”或离开页面。 */
export function StickyNotice({ children, onClose, tone = 'success' }: { children: ReactNode; onClose: () => void; tone?: 'success' | 'info' }) {
  return (
    <div className={`alert ${tone} pinned`} role="status">
      <button className="x" type="button" aria-label="关闭提示" onClick={onClose}>
        ×
      </button>
      {children}
    </div>
  );
}
