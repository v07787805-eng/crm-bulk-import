import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it } from 'vitest';
import { ProtectedRoute } from '../routes/ProtectedRoute';
import { useAuthStore } from '../stores/authStore';

function makeJwt(expOffsetSeconds: number): string {
  const header = btoa(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
  const payload = btoa(
    JSON.stringify({ exp: Math.floor(Date.now() / 1000) + expOffsetSeconds })
  );
  return `${header}.${payload}.sig`;
}

function renderProtectedApp(initialPath = '/imports') {
  return render(
    <MemoryRouter initialEntries={[initialPath]}>
      <Routes>
        <Route path="/login" element={<div>Login Screen</div>} />
        <Route element={<ProtectedRoute />}>
          <Route path="/imports" element={<div>Protected Imports</div>} />
        </Route>
      </Routes>
    </MemoryRouter>
  );
}

describe('ProtectedRoute', () => {
  beforeEach(() => {
    localStorage.clear();
    useAuthStore.getState().clearAuth();
  });

  it('redirects unauthenticated users to /login', () => {
    renderProtectedApp('/imports');
    expect(screen.getByText('Login Screen')).toBeInTheDocument();
    expect(screen.queryByText('Protected Imports')).not.toBeInTheDocument();
  });

  it('clears auth and redirects expired tokens to /login', () => {
    useAuthStore.getState().setAuth({
      accessToken: makeJwt(-120),
      tokenType: 'Bearer',
      userId: 1,
      tenantId: 1,
      name: 'Expired',
      email: 'e@x.com',
      role: 'USER',
    });

    renderProtectedApp('/imports');
    expect(screen.getByText('Login Screen')).toBeInTheDocument();
    expect(useAuthStore.getState().isAuthenticated).toBe(false);
  });

  it('renders protected route when authenticated with valid token', () => {
    useAuthStore.getState().setAuth({
      accessToken: makeJwt(3600),
      tokenType: 'Bearer',
      userId: 1,
      tenantId: 1,
      name: 'Valid',
      email: 'v@x.com',
      role: 'USER',
    });

    renderProtectedApp('/imports');
    expect(screen.getByText('Protected Imports')).toBeInTheDocument();
  });
});
