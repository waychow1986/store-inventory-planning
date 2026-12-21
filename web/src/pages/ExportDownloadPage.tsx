import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router';
import { api, ApiError } from '../api/client';
import type { ExportInfo } from '../api/types';
import { formatDateTime } from '../lib/format';

/** 下载链接：已登录才能打开（未登录先到登录页，登录后回到这里继续下载）；超过 1 小时显示“下载链接已失效”。 */
export function ExportDownloadPage() {
  const { exportId = '' } = useParams();
  const [info, setInfo] = useState<ExportInfo | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api<ExportInfo>(`/api/exports/${encodeURIComponent(exportId)}`)
      .then((i) => {
        setInfo(i);
        if (!i.expired) window.location.assign(`/api/exports/${encodeURIComponent(exportId)}/file`);
      })
      .catch((e: unknown) => {
        if (e instanceof ApiError && e.status === 401) return;
        setError(e instanceof ApiError && e.status === 404 ? '下载链接不存在，请回到补货建议页重新导出。' : '系统暂时无法完成操作，请稍后重试');
      });
  }, [exportId]);

  if (error) {
    return (
      <div className="card expired-card">
        <div className="icon" aria-hidden="true">
          !
        </div>
        <h1>无法下载</h1>
        <p className="muted">{error}</p>
        <Link className="btn primary" to="/suggestions">
          去补货建议页
        </Link>
      </div>
    );
  }
  if (!info) return <div className="loading">正在打开下载链接……</div>;
  if (info.expired) {
    return (
      <div className="card expired-card">
        <div className="icon" aria-hidden="true">
          ⌛
        </div>
        <h1>下载链接已失效</h1>
        <p className="muted">
          下载链接在生成后 1 小时内有效，这个链接已于 {formatDateTime(info.expiresAt)} 失效。
          <br />
          请回到补货建议页重新导出。
        </p>
        <Link className="btn primary" to="/suggestions">
          去补货建议页
        </Link>
      </div>
    );
  }
  return (
    <div className="card expired-card">
      <div className="icon" aria-hidden="true" style={{ background: '#e6f4ea', color: '#1e7b34' }}>
        ↓
      </div>
      <h1>正在下载 {info.fileName}</h1>
      <p className="muted">
        共 {info.rowCount} 条建议，链接至 {formatDateTime(info.expiresAt)} 失效。如果下载没有开始，请
        <a href={`/api/exports/${encodeURIComponent(exportId)}/file`}>点这里下载</a>。
      </p>
      <Link className="btn" to="/suggestions">
        返回补货建议
      </Link>
    </div>
  );
}
