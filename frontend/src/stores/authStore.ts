import { create } from 'zustand';
import type { AuthResponse } from '../types/api';

export interface AuthUser {
  userId: number;
  tenantId: number;
  name: string;
  email: string;
  role: string;
}

interface StoredAuth {
  accessToken: string;
  user: AuthUser;
}

const STORAGE_KEY = 'importflow_auth_session';

function decodeJwtExp(token: string): number | null {
  try {
    const parts = token.split('.');
    if (parts.length !== 3) return null;
    const payload = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const decoded = JSON.parse(atob(payload)) as { exp?: unknown };
    return typeof decoded.exp === 'number' ? decoded.exp : null;
  } catch {
    return null;
  }
}

export function isJwtExpired(token: string): boolean {
  const exp = decodeJwtExp(token);
  if (!exp) return false;
  return Date.now() >= exp * 1000;
}

function loadInitialAuth(): StoredAuth | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as StoredAuth;
    if (!parsed.accessToken || !parsed.user || isJwtExpired(parsed.accessToken)) {
      localStorage.removeItem(STORAGE_KEY);
      return null;
    }
    return parsed;
  } catch {
    localStorage.removeItem(STORAGE_KEY);
    return null;
  }
}

interface AuthState {
  accessToken: string | null;
  user: AuthUser | null;
  isAuthenticated: boolean;
  setAuth: (auth: AuthResponse) => void;
  clearAuth: () => void;
}

const initial = loadInitialAuth();

export const useAuthStore = create<AuthState>((set) => ({
  accessToken: initial?.accessToken ?? null,
  user: initial?.user ?? null,
  isAuthenticated: Boolean(initial?.accessToken),
  setAuth: (auth: AuthResponse) => {
    const user: AuthUser = {
      userId: auth.userId,
      tenantId: auth.tenantId,
      name: auth.name,
      email: auth.email,
      role: auth.role,
    };
    const stored: StoredAuth = {
      accessToken: auth.accessToken,
      user,
    };
    localStorage.setItem(STORAGE_KEY, JSON.stringify(stored));
    set({
      accessToken: auth.accessToken,
      user,
      isAuthenticated: true,
    });
  },
  clearAuth: () => {
    localStorage.removeItem(STORAGE_KEY);
    set({
      accessToken: null,
      user: null,
      isAuthenticated: false,
    });
  },
}));
