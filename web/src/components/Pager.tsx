interface Props {
  total: number;
  page: number;
  size: number;
  onGo: (page: number) => void;
}

export function Pager({ total, page, size, onGo }: Props) {
  const pages = Math.max(1, Math.ceil(total / size));
  const items: (number | '…')[] = [];
  for (let i = 1; i <= pages; i++) {
    if (pages > 8 && i > 3 && i < pages - 1 && Math.abs(i - page) > 1) {
      if (i === 4 || i === pages - 2) items.push('…');
      continue;
    }
    items.push(i);
  }
  return (
    <nav className="pager" aria-label="分页">
      <div>
        共 {total} 条，每页 {size} 条
      </div>
      <div className="pages">
        {items.map((it, idx) =>
          it === '…' ? (
            <span key={`e${idx}`}>…</span>
          ) : it === page ? (
            <span key={it} className="cur" aria-current="page">
              {it}
            </span>
          ) : (
            <a
              key={it}
              href="#"
              aria-label={`第 ${it} 页`}
              onClick={(e) => {
                e.preventDefault();
                onGo(it);
              }}
            >
              {it}
            </a>
          ),
        )}
      </div>
    </nav>
  );
}
