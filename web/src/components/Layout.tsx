import { Outlet } from 'react-router';
import { RequireAuth } from '../auth/AuthContext';
import { TopBar } from './TopBar';

export function Layout() {
  return (
    <RequireAuth>
      <TopBar />
      <main>
        <Outlet />
      </main>
    </RequireAuth>
  );
}
