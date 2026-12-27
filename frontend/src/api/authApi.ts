import { axiosClient } from './axiosClient';
import type {
  AuthResponse,
  LoginRequest,
  RegisterRequest,
  RegisterResponse,
} from '../types/api';

export const authApi = {
  async login(payload: LoginRequest): Promise<AuthResponse> {
    const { data } = await axiosClient.post<AuthResponse>('/api/auth/login', payload);
    return data;
  },

  async register(payload: RegisterRequest): Promise<RegisterResponse> {
    const { data } = await axiosClient.post<RegisterResponse>(
      '/api/auth/register',
      payload
    );
    return data;
  },
};
