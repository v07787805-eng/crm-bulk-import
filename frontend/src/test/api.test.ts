import { beforeEach, describe, expect, it, vi } from 'vitest';
import { authApi } from '../api/authApi';
import { axiosClient } from '../api/axiosClient';
import { importApi } from '../api/importApi';
import { mappingApi } from '../api/mappingApi';

vi.mock('../api/axiosClient', () => ({
  axiosClient: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    delete: vi.fn(),
  },
}));

const mockedClient = vi.mocked(axiosClient);

describe('API modules (mocked axiosClient)', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('authApi sends login and register payloads', async () => {
    mockedClient.post.mockResolvedValueOnce({ data: { accessToken: 'tok' } });
    const loginRes = await authApi.login({
      tenantId: '1',
      email: 'a@b.com',
      password: 'secret',
    });
    expect(mockedClient.post).toHaveBeenCalledWith('/api/auth/login', {
      tenantId: '1',
      email: 'a@b.com',
      password: 'secret',
    });
    expect(loginRes).toEqual({ accessToken: 'tok' });

    mockedClient.post.mockResolvedValueOnce({ data: { tenantId: 5 } });
    const regRes = await authApi.register({
      name: 'Alice',
      email: 'a@b.com',
      password: 'Password123!',
      tenantName: 'Acme',
    });
    expect(mockedClient.post).toHaveBeenCalledWith('/api/auth/register', {
      name: 'Alice',
      email: 'a@b.com',
      password: 'Password123!',
      tenantName: 'Acme',
    });
    expect(regRes).toEqual({ tenantId: 5 });
  });

  it('mappingApi handles CRUD calls', async () => {
    mockedClient.get.mockResolvedValueOnce({ data: [{ id: 1 }] });
    expect(await mappingApi.getAllMappings()).toEqual([{ id: 1 }]);
    expect(mockedClient.get).toHaveBeenCalledWith('/api/mappings');

    mockedClient.get.mockResolvedValueOnce({ data: { id: 7 } });
    expect(await mappingApi.getMapping(7)).toEqual({ id: 7 });
    expect(mockedClient.get).toHaveBeenCalledWith('/api/mappings/7');

    mockedClient.post.mockResolvedValueOnce({ data: { id: 8 } });
    await mappingApi.createMapping({ name: 'M', mappingRules: '{}' });
    expect(mockedClient.post).toHaveBeenCalledWith('/api/mappings', {
      name: 'M',
      mappingRules: '{}',
    });

    mockedClient.put.mockResolvedValueOnce({ data: { id: 9, version: 2 } });
    await mappingApi.updateMapping(8, { name: 'M', mappingRules: '{}' });
    expect(mockedClient.put).toHaveBeenCalledWith('/api/mappings/8', {
      name: 'M',
      mappingRules: '{}',
    });

    mockedClient.delete.mockResolvedValueOnce({ data: undefined });
    await mappingApi.deleteMapping(8);
    expect(mockedClient.delete).toHaveBeenCalledWith('/api/mappings/8');
  });

  it('importApi builds multipart upload, filters, details, errors, and CSV blob download', async () => {
    const file = new File(['Customer ID,Name,Email\n1,A,a@b.com'], 'test.csv', {
      type: 'text/csv',
    });
    const onProgress = vi.fn();
    mockedClient.post.mockImplementationOnce(async (_url, _data, config) => {
      config?.onUploadProgress?.({ loaded: 50, total: 100 } as never);
      return { data: { jobId: 12, status: 'QUEUED', dryRun: true } };
    });

    const created = await importApi.createImport({
      file,
      request: { mappingId: 7, dryRun: true },
      idempotencyKey: 'idem-123',
      onUploadProgress: onProgress,
    });

    expect(created).toEqual({ jobId: 12, status: 'QUEUED', dryRun: true });
    expect(onProgress).toHaveBeenCalledWith(50);
    const [, sentFormData, sentConfig] = mockedClient.post.mock.calls[0];
    expect(sentFormData).toBeInstanceOf(FormData);
    expect(sentConfig?.headers).toEqual({ 'Idempotency-Key': 'idem-123' });

    mockedClient.get.mockResolvedValueOnce({ data: { content: [], totalElements: 0 } });
    await importApi.getImportHistory({ status: 'FAILED', page: 2, size: 50 });
    expect(mockedClient.get).toHaveBeenCalledWith('/api/imports', {
      params: { page: 2, size: 50, status: 'FAILED' },
    });

    mockedClient.get.mockResolvedValueOnce({ data: { jobId: 12 } });
    await importApi.getImportJobDetails(12);
    expect(mockedClient.get).toHaveBeenCalledWith('/api/imports/12');

    mockedClient.get.mockResolvedValueOnce({ data: { content: [] } });
    await importApi.getImportErrors(12, 1, 20);
    expect(mockedClient.get).toHaveBeenCalledWith('/api/imports/12/errors', {
      params: { page: 1, size: 20 },
    });

    // Blob download
    const createUrlSpy = vi
      .spyOn(window.URL, 'createObjectURL')
      .mockReturnValue('blob:mock-url');
    const revokeUrlSpy = vi
      .spyOn(window.URL, 'revokeObjectURL')
      .mockImplementation(() => {});
    const clickSpy = vi
      .spyOn(HTMLAnchorElement.prototype, 'click')
      .mockImplementation(() => {});

    mockedClient.get.mockResolvedValueOnce({
      data: new Blob(['record_number\n1'], { type: 'text/csv' }),
    });
    await importApi.downloadImportErrorsCsv(12);
    expect(mockedClient.get).toHaveBeenCalledWith('/api/imports/12/errors.csv', {
      responseType: 'blob',
    });
    expect(createUrlSpy).toHaveBeenCalled();
    expect(clickSpy).toHaveBeenCalled();
    expect(revokeUrlSpy).toHaveBeenCalledWith('blob:mock-url');
  });
});
