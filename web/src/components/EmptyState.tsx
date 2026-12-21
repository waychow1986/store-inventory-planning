import type { ReactNode } from 'react';

export function EmptyState({ icon = '⌕', children }: { icon?: string; children: ReactNode }) {
  return (
    <div className="empty">
      <div className="icon" aria-hidden="true">
        {icon}
      </div>
      {children}
    </div>
  );
}
