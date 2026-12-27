import axios from 'axios';
import type { ApiErrorResponse } from '../types/api';

export interface ParsedApiError {
  status: number;
  message: string;
  fieldErrors: Record<string, string>;
  isNetworkError: boolean;
}

export function parseApiError(error: unknown): ParsedApiError {
  if (axios.isAxiosError(error)) {
    if (!error.response) {
      return {
        status: 0,
        message:
          error.code === 'ECONNABORTED'
            ? 'Request timed out. Please try again.'
            : 'Unable to reach the server. Verify the backend is running.',
        fieldErrors: {},
        isNetworkError: true,
      };
    }

    const status = error.response.status;
    const data = error.response.data as Partial<ApiErrorResponse> | undefined;

    if (status === 401) {
      return {
        status,
        message: data?.message || 'Authentication failed or session expired.',
        fieldErrors: data?.fieldErrors ?? {},
        isNetworkError: false,
      };
    }

    if (status === 403) {
      return {
        status,
        message: data?.message || 'You do not have permission to perform this action.',
        fieldErrors: data?.fieldErrors ?? {},
        isNetworkError: false,
      };
    }

    return {
      status,
      message: data?.message || error.message || `Request failed with status ${status}`,
      fieldErrors: data?.fieldErrors ?? {},
      isNetworkError: false,
    };
  }

  if (error instanceof Error) {
    return {
      status: 0,
      message: error.message,
      fieldErrors: {},
      isNetworkError: false,
    };
  }

  return {
    status: 0,
    message: 'An unexpected error occurred.',
    fieldErrors: {},
    isNetworkError: false,
  };
}
