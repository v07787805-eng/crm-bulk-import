import { AxiosError, AxiosHeaders } from 'axios';
import { describe, expect, it } from 'vitest';
import { parseApiError } from '../utils/error';

function makeAxiosError(
  status?: number,
  data?: unknown,
  code?: string,
  message = 'Request failed'
): AxiosError {
  const headers = new AxiosHeaders();
  return new AxiosError(
    message,
    code,
    { headers },
    undefined,
    status !== undefined
      ? {
          status,
          statusText: String(status),
          headers,
          config: { headers },
          data,
        }
      : undefined
  );
}

describe('parseApiError', () => {
  it('parses HTTP 400 validation errors with fieldErrors', () => {
    const err = makeAxiosError(400, {
      status: 400,
      message: 'Validation failed',
      fieldErrors: { email: 'Invalid email address', name: 'Name is required' },
    });

    expect(parseApiError(err)).toEqual({
      status: 400,
      message: 'Validation failed',
      fieldErrors: { email: 'Invalid email address', name: 'Name is required' },
      isNetworkError: false,
    });
  });

  it('parses HTTP 401 and 403 errors with fallback messages', () => {
    const err401 = makeAxiosError(401, {});
    expect(parseApiError(err401)).toEqual({
      status: 401,
      message: 'Authentication failed or session expired.',
      fieldErrors: {},
      isNetworkError: false,
    });

    const err403 = makeAxiosError(403, { message: 'Tenant access denied' });
    expect(parseApiError(err403)).toEqual({
      status: 403,
      message: 'Tenant access denied',
      fieldErrors: {},
      isNetworkError: false,
    });
  });

  it('parses network and timeout errors when no response is received', () => {
    const offlineErr = makeAxiosError(undefined, undefined, 'ERR_NETWORK');
    expect(parseApiError(offlineErr)).toEqual({
      status: 0,
      message: 'Unable to reach the server. Verify the backend is running.',
      fieldErrors: {},
      isNetworkError: true,
    });

    const timeoutErr = makeAxiosError(undefined, undefined, 'ECONNABORTED');
    expect(parseApiError(timeoutErr)).toEqual({
      status: 0,
      message: 'Request timed out. Please try again.',
      fieldErrors: {},
      isNetworkError: true,
    });
  });

  it('handles unexpected API payloads, standard Errors, and unknown values', () => {
    const unexpected500 = makeAxiosError(500, 'raw string body', undefined, 'Server error');
    expect(parseApiError(unexpected500)).toEqual({
      status: 500,
      message: 'Server error',
      fieldErrors: {},
      isNetworkError: false,
    });

    expect(parseApiError(new Error('Boom'))).toEqual({
      status: 0,
      message: 'Boom',
      fieldErrors: {},
      isNetworkError: false,
    });

    expect(parseApiError({ weird: true })).toEqual({
      status: 0,
      message: 'An unexpected error occurred.',
      fieldErrors: {},
      isNetworkError: false,
    });
  });
});
