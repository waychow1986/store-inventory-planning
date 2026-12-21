import { useState, type FormEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { api, ApiError } from '../api/client';
import { useAuth, type Me } from '../auth/AuthContext';

/**
 * 登录后的回跳地址：只接受站内路径。浏览器会把反斜杠当作斜杠、忽略制表符与换行，
 * 因此含反斜杠或控制字符的值一律不用，并按当前源解析一次，要求解析后仍是同源。
 */
export function safeReturnTo(raw: string | null): string {
  const fallback = '/params';
  if (!raw || !raw.startsWith('/') || raw.startsWith('//') || raw.startsWith('/login')) return fallback;
  // eslint-disable-next-line no-control-regex
  if (/[\\\u0000-\u001f\u007f]/.test(raw)) return fallback;
  try {
    const origin = window.location.origin;
    const url = new URL(raw, origin);
    if (url.origin !== origin) return fallback;
    const path = url.pathname + url.search + url.hash;
    if (path.startsWith('//') || path.startsWith('/login')) return fallback;
    return path;
  } catch {
    return fallback;
  }
}

export function LoginPage() {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const { signedIn } = useAuth();
  const [loginName, setLoginName] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const expired = params.get('reason') === 'expired';

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!loginName.trim() || !password) {
      setError('请输入账号和密码');
      return;
    }
    setBusy(true);
    setError(null);
    try {
      await api('/api/auth/login', { method: 'POST', body: { loginName: loginName.trim(), password }, skipAuthRedirect: true });
      const me = await api<Me>('/api/auth/me', { skipAuthRedirect: true });
      signedIn(me);
      navigate(safeReturnTo(params.get('returnTo')), { replace: true });
    } catch (err) {
      setPassword('');
      setError(err instanceof ApiError ? err.message : '系统暂时无法完成操作，请稍后重试');
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="login-wrap">
      <form className="login-card" onSubmit={submit} noValidate>
        <h1>库存计划系统</h1>
        <div className="sub">计划员登录（账号由管理员预置）</div>
        {error ? (
          <div className="alert error" role="alert">
            {error}
          </div>
        ) : expired ? (
          <div className="alert warn" role="alert">
            登录已过期，请重新登录。登录后回到你刚才打开的页面。
          </div>
        ) : null}
        <div className="field">
          <label htmlFor="login-name">账号</label>
          <input id="login-name" type="text" autoComplete="username" value={loginName} onChange={(e) => setLoginName(e.target.value)} />
        </div>
        <div className="field">
          <label htmlFor="login-password">密码</label>
          <input
            id="login-password"
            type="password"
            autoComplete="current-password"
            className={error && error !== '请输入账号和密码' ? 'err' : undefined}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
        </div>
        <button className="btn primary" type="submit" disabled={busy}>
          {busy ? '正在登录……' : '登录'}
        </button>
        <div className="small muted" style={{ marginTop: 14, textAlign: 'center' }}>
          忘记密码或没有账号，请联系系统管理员
        </div>
      </form>
    </div>
  );
}
