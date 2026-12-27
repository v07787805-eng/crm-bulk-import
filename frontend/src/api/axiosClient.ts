import axios from 'axios';
import { isJwtExpired, useAuthStore } from '../stores/authStore';

const baseURL = import.meta.env.VITE_API_BASE_URL ?? '';

export const axiosClient = axios.create({
  baseURL,
  timeout: 30000,
});

axiosClient.interceptors.request.use((config) => {
  const token = useAuthStore.getState().accessToken;
  if (token) {
    if (isJwtExpired(token)) {
      useAuthStore.getState().clearAuth();
      return Promise.reject(new axios.AxiosError('Session expired', 'ERR_UNAUTHORIZED'));
    }
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

axiosClient.interceptors.response.use(
  (response) => response,
  (error) => {
    if (axios.isAxiosError(error)) {
      const status = error.response?.status;
      const url = error.config?.url ?? '';
      const isAuthEndpoint =
        url.includes('/api/auth/login') || url.includes('/api/auth/register');

      if (status === 401 && !isAuthEndpoint) {
        useAuthStore.getState().clearAuth();
        if (window.location.pathname !== '/login') {
          window.location.assign('/login?expired=1');
        }
      }
    }
    return Promise.reject(error);
  }
);
