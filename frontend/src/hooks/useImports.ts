import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { importApi, type UploadImportParams } from '../api/importApi';
import type { ImportHistoryFilters, ImportStatus } from '../types/api';

export const importKeys = {
  all: ['imports'] as const,
  history: (filters: ImportHistoryFilters) =>
    [...importKeys.all, 'history', filters] as const,
  detail: (jobId: number) => [...importKeys.all, 'detail', jobId] as const,
  errors: (jobId: number, page: number, size: number) =>
    [...importKeys.all, 'errors', jobId, page, size] as const,
};

export function isNonTerminalStatus(status?: ImportStatus): boolean {
  return status === 'QUEUED' || status === 'PROCESSING';
}

export function useImportHistoryQuery(filters: ImportHistoryFilters) {
  return useQuery({
    queryKey: importKeys.history(filters),
    queryFn: () => importApi.getImportHistory(filters),
    refetchInterval: (query) => {
      const jobs = query.state.data?.content ?? [];
      const hasActiveJob = jobs.some((job) => isNonTerminalStatus(job.status));
      return hasActiveJob ? 3000 : false;
    },
    refetchIntervalInBackground: false,
  });
}

export function useImportJobDetailsQuery(jobId: number) {
  return useQuery({
    queryKey: importKeys.detail(jobId),
    queryFn: () => importApi.getImportJobDetails(jobId),
    enabled: Number.isFinite(jobId) && jobId > 0,
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return isNonTerminalStatus(status) ? 2500 : false;
    },
    refetchIntervalInBackground: false,
  });
}

export function useImportErrorsQuery(
  jobId: number,
  page: number,
  size = 20,
  isJobActive = false
) {
  return useQuery({
    queryKey: importKeys.errors(jobId, page, size),
    queryFn: () => importApi.getImportErrors(jobId, page, size),
    enabled: Number.isFinite(jobId) && jobId > 0,
    refetchInterval: isJobActive ? 3000 : false,
    refetchIntervalInBackground: false,
  });
}

export function useCreateImportMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (params: UploadImportParams) => importApi.createImport(params),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: importKeys.all });
    },
  });
}

export function useCancelImportMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ jobId, reason }: { jobId: number; reason?: string }) =>
      importApi.cancelImport(jobId, reason ? { reason } : undefined),
    onSuccess: (updatedJob) => {
      queryClient.setQueryData(importKeys.detail(updatedJob.jobId), updatedJob);
      void queryClient.invalidateQueries({ queryKey: importKeys.all });
    },
  });
}
