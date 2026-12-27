import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { renderHook, waitFor } from '@testing-library/react';
import type { ReactNode } from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { importApi } from '../api/importApi';
import { mappingApi } from '../api/mappingApi';
import {
  importKeys,
  isNonTerminalStatus,
  useCreateImportMutation,
  useImportErrorsQuery,
  useImportHistoryQuery,
  useImportJobDetailsQuery,
} from '../hooks/useImports';
import {
  mappingKeys,
  useCreateMappingMutation,
  useDeleteMappingMutation,
  useMappingsQuery,
  useUpdateMappingMutation,
} from '../hooks/useMappings';

vi.mock('../api/importApi', () => ({
  importApi: {
    getImportHistory: vi.fn(),
    getImportJobDetails: vi.fn(),
    getImportErrors: vi.fn(),
    createImport: vi.fn(),
  },
}));

vi.mock('../api/mappingApi', () => ({
  mappingApi: {
    getAllMappings: vi.fn(),
    createMapping: vi.fn(),
    updateMapping: vi.fn(),
    deleteMapping: vi.fn(),
  },
}));

function createWrapper(client: QueryClient) {
  return function Wrapper({ children }: { children: ReactNode }) {
    return (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );
  };
}

describe('useImports & useMappings hooks', () => {
  let queryClient: QueryClient;

  beforeEach(() => {
    vi.clearAllMocks();
    queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });
  });

  it('detects terminal vs non-terminal import statuses', () => {
    expect(isNonTerminalStatus('QUEUED')).toBe(true);
    expect(isNonTerminalStatus('PROCESSING')).toBe(true);
    expect(isNonTerminalStatus('COMPLETED')).toBe(false);
    expect(isNonTerminalStatus('FAILED')).toBe(false);
    expect(isNonTerminalStatus(undefined)).toBe(false);
  });

  it('fetches import history, job details, and errors, and invalidates on createImport', async () => {
    vi.mocked(importApi.getImportHistory).mockResolvedValueOnce({
      content: [
        {
          jobId: 1,
          originalFileName: 'a.csv',
          status: 'PROCESSING',
          dryRun: true,
          totalRecords: 10,
          processedRecords: 5,
          createdRecords: 0,
          failedRecords: 0,
          createdAt: '2026-12-27T10:00:00',
          completedAt: null,
        },
      ],
      totalElements: 1,
      totalPages: 1,
      size: 10,
      number: 0,
      first: true,
      last: true,
      empty: false,
      numberOfElements: 1,
    });

    const { result: histResult } = renderHook(
      () => useImportHistoryQuery({ page: 0, size: 10 }),
      { wrapper: createWrapper(queryClient) }
    );
    await waitFor(() => expect(histResult.current.isSuccess).toBe(true));
    expect(histResult.current.data?.totalElements).toBe(1);

    vi.mocked(importApi.getImportJobDetails).mockResolvedValueOnce({
      jobId: 7,
      originalFileName: 'b.csv',
      status: 'COMPLETED',
      dryRun: false,
      totalRecords: 2,
      processedRecords: 2,
      createdRecords: 2,
      failedRecords: 0,
      failureReason: null,
      attemptCount: 1,
      createdAt: '2026-12-27T10:00:00',
      startedAt: '2026-12-27T10:00:01',
      completedAt: '2026-12-27T10:00:02',
    });

    const { result: detailResult } = renderHook(
      () => useImportJobDetailsQuery(7),
      { wrapper: createWrapper(queryClient) }
    );
    await waitFor(() => expect(detailResult.current.isSuccess).toBe(true));
    expect(detailResult.current.data?.jobId).toBe(7);

    // Disabled when jobId <= 0
    const { result: disabledResult } = renderHook(
      () => useImportJobDetailsQuery(0),
      { wrapper: createWrapper(queryClient) }
    );
    expect(disabledResult.current.fetchStatus).toBe('idle');

    vi.mocked(importApi.getImportErrors).mockResolvedValueOnce({
      content: [],
      totalElements: 0,
      totalPages: 0,
      size: 20,
      number: 0,
      first: true,
      last: true,
      empty: true,
      numberOfElements: 0,
    });
    const { result: errResult } = renderHook(
      () => useImportErrorsQuery(7, 0, 20, false),
      { wrapper: createWrapper(queryClient) }
    );
    await waitFor(() => expect(errResult.current.isSuccess).toBe(true));

    const invalidateSpy = vi.spyOn(queryClient, 'invalidateQueries');
    vi.mocked(importApi.createImport).mockResolvedValueOnce({
      jobId: 99,
      status: 'QUEUED',
      dryRun: true,
    });
    const { result: mutResult } = renderHook(() => useCreateImportMutation(), {
      wrapper: createWrapper(queryClient),
    });
    await mutResult.current.mutateAsync({
      file: new File(['a,b\n1,2'], 'x.csv', { type: 'text/csv' }),
      request: { mappingId: 1, dryRun: true },
      idempotencyKey: 'k1',
    });
    expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: importKeys.all });
  });

  it('fetches mappings and invalidates cache after create, update, and delete', async () => {
    vi.mocked(mappingApi.getAllMappings).mockResolvedValueOnce([
      {
        id: 1,
        name: 'Default',
        version: 1,
        mappingRules: '{}',
        createdAt: '2026-12-27T10:00:00',
        updatedAt: '2026-12-27T10:00:00',
      },
    ]);

    const { result: listResult } = renderHook(() => useMappingsQuery(), {
      wrapper: createWrapper(queryClient),
    });
    await waitFor(() => expect(listResult.current.isSuccess).toBe(true));
    expect(listResult.current.data).toHaveLength(1);

    const invalidateSpy = vi.spyOn(queryClient, 'invalidateQueries');
    vi.mocked(mappingApi.createMapping).mockResolvedValueOnce({
      id: 2,
      name: 'New',
      version: 1,
      mappingRules: '{}',
      createdAt: '2026-12-27T10:00:00',
      updatedAt: '2026-12-27T10:00:00',
    });
    vi.mocked(mappingApi.updateMapping).mockResolvedValueOnce({
      id: 3,
      name: 'New',
      version: 2,
      mappingRules: '{}',
      createdAt: '2026-12-27T10:00:00',
      updatedAt: '2026-12-27T10:00:00',
    });
    vi.mocked(mappingApi.deleteMapping).mockResolvedValueOnce(undefined);

    const { result: createMut } = renderHook(() => useCreateMappingMutation(), {
      wrapper: createWrapper(queryClient),
    });
    await createMut.current.mutateAsync({ name: 'New', mappingRules: '{}' });

    const { result: updateMut } = renderHook(() => useUpdateMappingMutation(), {
      wrapper: createWrapper(queryClient),
    });
    await updateMut.current.mutateAsync({
      id: 2,
      payload: { name: 'New', mappingRules: '{}' },
    });

    const { result: deleteMut } = renderHook(() => useDeleteMappingMutation(), {
      wrapper: createWrapper(queryClient),
    });
    await deleteMut.current.mutateAsync(3);

    expect(invalidateSpy).toHaveBeenCalledTimes(3);
    expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: mappingKeys.all });
  });
});
