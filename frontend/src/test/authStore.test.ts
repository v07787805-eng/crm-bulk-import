import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { isJwtExpired, useAuthStore } from '../stores/authStore';

function makeJwt(payload: Record<string, unknown>): string {
  const header = btoa(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
  const body = btoa(JSON.stringify(payload));
  return `${header}.${body}.signature`;
}

describe('authStore & JWT utilities', () => {
  beforeEach(() => {
    localStorage.clear();
    useAuthStore.getState().clearAuth();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('detects expired vs valid vs malformed JWTs', () => {
    const futureExp = Math.floor(Date.now() / 1000) + 3600;
    const pastExp = Math.floor(Date.now() / 1000) - 60;

    expect(isJwtExpired(makeJwt({ exp: futureExp }))).toBe(false);
    expect(isJwtExpired(makeJwt({ exp: pastExp }))).toBe(true);
    expect(isJwtExpired(makeJwt({ sub: '1' }))).toBe(false);
    expect(isJwtExpired('not.a.valid-base64-payload')).toBe(false);
    expect(isJwtExpired('invalid-token')).toBe(false);
  });

  it('sets and clears auth state and persists to localStorage', () => {
    const token = makeJwt({ exp: Math.floor(Date.now() / 1000) + 3600 });
    useAuthStore.getState().setAuth({
      accessToken: token,
      tokenType: 'Bearer',
      userId: 10,
      tenantId: 42,
      name: 'Alice',
      email: 'alice@example.com',
      role: 'USER',
    });

    const state = useAuthStore.getState();
    expect(state.isAuthenticated).toBe(true);
    expect(state.accessToken).toBe(token);
    expect(state.user).toEqual({
      userId: 10,
      tenantId: 42,
      name: 'Alice',
      email: 'alice@example.com',
      role: 'USER',
    });
    expect(localStorage.getItem('importflow_auth_session')).toContain('alice@example.com');

    useAuthStore.getState().clearAuth();
    expect(useAuthStore.getState().isAuthenticated).toBe(false);
    expect(useAuthStore.getState().accessToken).toBeNull();
    expect(useAuthStore.getState().user).toBeNull();
    expect(localStorage.getItem('importflow_auth_session')).toBeNull();
  });

  it('hydrates valid stored session and discards expired or corrupt sessions on module load', async () => {
    const validToken = makeJwt({ exp: Math.floor(Date.now() / 1000) + 3600 });
    localStorage.setItem(
      'importflow_auth_session',
      JSON.stringify({
        accessToken: validToken,
        user: {
          userId: 1,
          tenantId: 2,
          name: 'Hydrated',
          email: 'h@example.com',
          role: 'USER',
        },
      })
    );

    vi.resetModules();
    const freshModValid = await import('../stores/authStore');
    expect(freshModValid.useAuthStore.getState().isAuthenticated).toBe(true);
    expect(freshModValid.useAuthStore.getState().user?.tenantId).toBe(2);

    // Expired session should be cleared during hydration
    const expiredToken = makeJwt({ exp: Math.floor(Date.now() / 1000) - 10 });
    localStorage.setItem(
      'importflow_auth_session',
      JSON.stringify({
        accessToken: expiredToken,
        user: { userId: 1, tenantId: 2, name: 'Exp', email: 'e@x.com', role: 'USER' },
      })
    );
    vi.resetModules();
    const freshModExpired = await import('../stores/authStore');
    expect(freshModExpired.useAuthStore.getState().isAuthenticated).toBe(false);
    expect(localStorage.getItem('importflow_auth_session')).toBeNull();

    // Corrupt JSON should be cleared safely
    localStorage.setItem('importflow_auth_session', '{corrupt-json');
    vi.resetModules();
    const freshModCorrupt = await import('../stores/authStore');
    expect(freshModCorrupt.useAuthStore.getState().isAuthenticated).toBe(false);
    expect(localStorage.getItem('importflow_auth_session')).toBeNull();
  });
});
