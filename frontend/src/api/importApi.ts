import { axiosClient } from './axiosClient';
import type {
  CancelImportRequest,
  CreateImportRequest,
  CreateImportResponse,
  ImportErrorResponse,
  ImportHistoryFilters,
  ImportHistoryResponse,
  ImportJobDetailsResponse,
  SpringPage,
} from '../types/api';

export interface UploadImportParams {
  file: File;
  request: CreateImportRequest;
  idempotencyKey: string;
  onUploadProgress?: (percent: number) => void;
}

export const importApi = {
  async createImport({
    file,
    request,
    idempotencyKey,
    onUploadProgress,
  }: UploadImportParams): Promise<CreateImportResponse> {
    const formData = new FormData();
    formData.append('file', file);
    formData.append(
      'request',
      new Blob([JSON.stringify(request)], { type: 'application/json' })
    );

    const { data } = await axiosClient.post<CreateImportResponse>(
      '/api/imports',
      formData,
      {
        timeout: 120000,
        headers: {
          'Idempotency-Key': idempotencyKey,
        },
        onUploadProgress: (event) => {
          if (onUploadProgress && event.total) {
            const percent = Math.round((event.loaded * 100) / event.total);
            onUploadProgress(percent);
          }
        },
      }
    );
    return data;
  },

  async getImportHistory(
    filters: ImportHistoryFilters = {}
  ): Promise<SpringPage<ImportHistoryResponse>> {
    const params: Record<string, string | number> = {
      page: filters.page ?? 0,
      size: filters.size ?? 20,
    };
    if (filters.status) params.status = filters.status;
    if (filters.fromDate) params.fromDate = filters.fromDate;
    if (filters.toDate) params.toDate = filters.toDate;

    const { data } = await axiosClient.get<SpringPage<ImportHistoryResponse>>(
      '/api/imports',
      { params }
    );
    return data;
  },

  async getImportJobDetails(jobId: number): Promise<ImportJobDetailsResponse> {
    const { data } = await axiosClient.get<ImportJobDetailsResponse>(
      `/api/imports/${jobId}`
    );
    return data;
  },

  async cancelImport(
    jobId: number,
    payload?: CancelImportRequest
  ): Promise<ImportJobDetailsResponse> {
    const { data } = await axiosClient.post<ImportJobDetailsResponse>(
      `/api/imports/${jobId}/cancel`,
      payload ?? {}
    );
    return data;
  },

  async getImportErrors(
    jobId: number,
    page = 0,
    size = 20
  ): Promise<SpringPage<ImportErrorResponse>> {
    const { data } = await axiosClient.get<SpringPage<ImportErrorResponse>>(
      `/api/imports/${jobId}/errors`,
      { params: { page, size } }
    );
    return data;
  },

  async downloadImportErrorsCsv(jobId: number): Promise<void> {
    const response = await axiosClient.get<Blob>(
      `/api/imports/${jobId}/errors.csv`,
      { responseType: 'blob' }
    );

    const url = window.URL.createObjectURL(response.data);
    const link = document.createElement('a');
    link.href = url;
    link.setAttribute('download', `import-${jobId}-errors.csv`);
    document.body.appendChild(link);
    link.click();
    link.remove();
    window.URL.revokeObjectURL(url);
  },
};
