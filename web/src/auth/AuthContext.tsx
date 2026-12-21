import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router';
import { api, ApiError, setUnauthorizedHandler } from '../api/client';

export interface Me {
  loginName: string;
  displayName: string;
  role: string;
  currentParamVersion: number;
}

interface AuthState {
  me: Me | null;
  setVersion: (v: number) => void;
  refreshMe: () => Promise<void>;
  logout: () => Promise<void>;
  signedIn: (me: Me) => void;
}

const AuthContext = createContext<AuthState>({
  me: null,
  setVersion: () => {},
  refreshMe: async () => {},
  logout: async () => {},
  signedIn: () => {},
});

export function loginPath(code: string, returnTo: string): string {
  const reason = code === 'SESSION_EXPIRED' ? 'reason=expired&' : '';
  return `/login?${reason}returnTo=${encodeURIComponent(returnTo)}`;
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [me, setMe] = useState<Me | null>(null);
  const navigate = useNavigate();
  const location = useLocation();

  useEffect(() => {
    setUnauthorizedHandler((code) => {
      setMe(null);
      if (window.location.pathname !== '/login') {
        navigate(loginPath(code, window.location.pathname + window.location.search), { replace: true });
      }
    });
    return () => setUnauthorizedHandler(null);
  }, [navigate, location.key]);

  const refreshMe = useCallback(async () => {
    const m = await api<Me>('/api/auth/me');
    setMe(m);
  }, []);

  const setVersion = useCallback((v: number) => {
    setMe((m) => (m ? { ...m, currentParamVersion: v } : m));
  }, []);

  const logout = useCallback(async () => {
    try {
      await api('/api/auth/logout', { method: 'POST', skipAuthRedirect: true });
    } catch {
      // 会话已失效时同样回到登录页
    }
    setMe(null);
    navigate('/login', { replace: true });
  }, [navigate]);

  const signedIn = useCallback((m: Me) => setMe(m), []);

  return <AuthContext.Provider value={{ me, setVersion, refreshMe, logout, signedIn }}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  return useContext(AuthContext);
}

/** 需要登录的页面：先取当前用户，未登录或已过期转登录页并带回跳地址。 */
export function RequireAuth({ children }: { children: ReactNode }) {
  const { me, signedIn } = useAuth();
  const location = useLocation();
  const [redirect, setRedirect] = useState<string | null>(null);

  useEffect(() => {
    if (me) return;
    let cancelled = false;
    api<Me>('/api/auth/me', { skipAuthRedirect: true })
      .then((m) => {
        if (!cancelled) signedIn(m);
      })
      .catch((e: unknown) => {
        if (cancelled) return;
        const code = e instanceof ApiError && e.status === 401 ? e.code : 'UNAUTHENTICATED';
        setRedirect(loginPath(code, location.pathname + location.search));
      });
    return () => {
      cancelled = true;
    };
  }, [me, signedIn, location.pathname, location.search]);

  if (redirect) return <Navigate to={redirect} replace />;
  if (!me) return <div className="boot">正在加载……</div>;
  return <>{children}</>;
}
