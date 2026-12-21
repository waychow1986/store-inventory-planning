export function FileCard({ name, info }: { name: string; info: string }) {
  const ext = (name.split('.').pop() ?? '').toUpperCase().slice(0, 4);
  const color = /\.csv$/i.test(name) ? '#2563eb' : /\.xlsx$/i.test(name) ? '#1e7b34' : '#9ca3af';
  return (
    <div className="filecard">
      <div className="ico" style={{ background: color }} aria-hidden="true">
        {ext}
      </div>
      <div>
        <div>{name}</div>
        <div className="small muted">{info}</div>
      </div>
    </div>
  );
}
