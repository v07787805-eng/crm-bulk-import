import { AxiosError, AxiosHeaders, type AxiosAdapter } from 'axios';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { axiosClient } from '../api/axiosClient';
import { useAuthStore } from '../stores/authStore';

function makeJwt(expOffsetSeconds: number): string {
  const header = btoa(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
  const payload = btoa(
    JSON.stringify({ exp: Math.floor(Date.now() / 1000) + expOffsetSeconds })
  );
  return `${header}.${payload}.sig`;
}

describe('axiosClient interceptors', () => {
  const originalAdapter = axiosClient.defaults.adapter;

  beforeEach(() => {
    localStorage.clear();
    useAuthStore.getState().clearAuth();
  });

  afterEach(() => {
    axiosClient.defaults.adapter = originalAdapter;
    vi.restoreAllMocks();
  });

  it('sends request without Authorization header when unauthenticated', async () => {
    const adapter = vi.fn<AxiosAdapter>(async (config) => ({
      data: { ok: true },
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    }));
    axiosClient.defaults.adapter = adapter;

    await axiosClient.get('/api/mappings');
    const sentConfig = adapter.mock.calls[0][0];
    expect(sentConfig.headers.Authorization).toBeUndefined();
  });

  it('attaches Bearer JWT when valid token exists', async () => {
    const token = makeJwt(3600);
    useAuthStore.getState().setAuth({
      accessToken: token,
      tokenType: 'Bearer',
      userId: 1,
      tenantId: 2,
      name: 'Test',
      email: 't@example.com',
      role: 'USER',
    });

    const adapter = vi.fn<AxiosAdapter>(async (config) => ({
      data: { ok: true },
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    }));
    axiosClient.defaults.adapter = adapter;

    await axiosClient.get('/api/imports');
    const sentConfig = adapter.mock.calls[0][0];
    expect(sentConfig.headers.Authorization).toBe(`Bearer ${token}`);
  });

  it('clears auth and rejects request when stored JWT is expired', async () => {
    const expired = makeJwt(-60);
    useAuthStore.getState().setAuth({
      accessToken: expired,
      tokenType: 'Bearer',
      userId: 1,
      tenantId: 2,
      name: 'Exp',
      email: 'e@example.com',
      role: 'USER',
    });

    const adapter = vi.fn<AxiosAdapter>();
    axiosClient.defaults.adapter = adapter;

    await expect(axiosClient.get('/api/imports')).rejects.toThrow('Session expired');
    expect(adapter).not.toHaveBeenCalled();
    expect(useAuthStore.getState().isAuthenticated).toBe(false);
  });

  it('clears auth and redirects to /login?expired=1 on 401 from protected endpoints', async () => {
    const token = makeJwt(3600);
    useAuthStore.getState().setAuth({
      accessToken: token,
      tokenType: 'Bearer',
      userId: 1,
      tenantId: 2,
      name: 'Test',
      email: 't@example.com',
      role: 'USER',
    });

    const assignSpy = vi.fn();
    Object.defineProperty(window, 'location', {
      configurable: true,
      value: { pathname: '/imports', assign: assignSpy },
    });

    axiosClient.defaults.adapter = async (config) => {
      throw new AxiosError(
        'Unauthorized',
        'ERR_BAD_REQUEST',
        config,
        null,
        {
          status: 401,
          statusText: 'Unauthorized',
          headers: new AxiosHeaders(),
          config,
          data: {},
        }
      );
    };

    await expect(axiosClient.get('/api/imports')).rejects.toThrow('Unauthorized');
    expect(useAuthStore.getState().isAuthenticated).toBe(false);
    expect(assignSpy).toHaveBeenCalledWith('/login?expired=1');
  });

  it('does not redirect on 401 from /api/auth/login', async () => {
    const assignSpy = vi.fn();
    Object.defineProperty(window, 'location', {
      configurable: true,
      value: { pathname: '/login', assign: assignSpy },
    });

    axiosClient.defaults.adapter = async (config) => {
      throw new AxiosError(
        'Bad credentials',
        'ERR_BAD_REQUEST',
        config,
        null,
        {
          status: 401,
          statusText: 'Unauthorized',
          headers: new AxiosHeaders(),
          config,
          data: {},
        }
      );
    };

    await expect(
      axiosClient.post('/api/auth/login', { email: 'a@b.com', password: 'x', tenantId: '1' })
    ).rejects.toThrow('Bad credentials');
    expect(assignSpy).not.toHaveBeenCalled();
  });
});
