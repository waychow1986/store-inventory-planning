import { NavLink } from 'react-router';
import { useAuth } from '../auth/AuthContext';

const NAV: [string, string][] = [
  ['/params', '计划参数'],
  ['/imports', '参数导入'],
  ['/batches', '计算批次'],
  ['/suggestions', '补货建议'],
];

export function TopBar() {
  const { me, logout } = useAuth();
  return (
    <header className="topbar">
      <div className="brand">库存计划系统</div>
      <nav aria-label="主导航">
        {NAV.map(([to, text]) => (
          <NavLink key={to} to={to} className={({ isActive }) => (isActive ? 'active' : undefined)}>
            {text}
          </NavLink>
        ))}
      </nav>
      <div className="user">
        <span role="status" aria-label="当前参数版本">
          当前参数版本 <span className="ver-chip">v{me?.currentParamVersion ?? '—'}</span>
        </span>
        <span>
          <span className="who">{me?.displayName}</span>（计划员）
        </span>
        <button type="button" className="linkish" onClick={() => void logout()}>
          退出
        </button>
      </div>
    </header>
  );
}
