import { createContext, useCallback, useContext, useState, type ReactNode } from 'react';

type ToastType = 'success' | 'warn' | 'error' | 'info';
interface ToastItem {
  id: number;
  type: ToastType;
  content: ReactNode;
}

const ToastContext = createContext<(content: ReactNode, type?: ToastType, ms?: number) => void>(() => {});

let seq = 0;

export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([]);
  const show = useCallback((content: ReactNode, type: ToastType = 'info', ms = 4000) => {
    const id = ++seq;
    setItems((xs) => [...xs, { id, type, content }]);
    window.setTimeout(() => setItems((xs) => xs.filter((x) => x.id !== id)), ms);
  }, []);
  return (
    <ToastContext.Provider value={show}>
      {children}
      <div id="toast" role="status" aria-live="polite" aria-label="操作提示">
        {items.map((t) => (
          <div key={t.id} className={`toast ${t.type}`}>
            {t.content}
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

export function useToast() {
  return useContext(ToastContext);
}
