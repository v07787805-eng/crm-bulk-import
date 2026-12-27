import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { isJwtExpired, useAuthStore } from '../stores/authStore';

export function ProtectedRoute() {
  const accessToken = useAuthStore((s) => s.accessToken);
  const clearAuth = useAuthStore((s) => s.clearAuth);
  const location = useLocation();

  if (!accessToken || isJwtExpired(accessToken)) {
    if (accessToken) {
      clearAuth();
    }
    return <Navigate to="/login" state={{ from: location }} replace />;
  }

  return <Outlet />;
}
