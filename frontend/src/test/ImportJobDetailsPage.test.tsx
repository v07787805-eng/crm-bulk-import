import { MantineProvider } from '@mantine/core';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { importApi } from '../api/importApi';
import { ImportJobDetailsPage } from '../pages/ImportJobDetailsPage';
import { appTheme } from '../styles/theme';
import type { ImportJobDetailsResponse } from '../types/api';

vi.mock('../api/importApi', () => ({
  importApi: {
    getImportJobDetails: vi.fn(),
    getImportErrors: vi.fn(),
    cancelImport: vi.fn(),
    downloadImportErrorsCsv: vi.fn(),
  },
}));

function renderDetailsPage(jobId = 42) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MantineProvider theme={appTheme} forceColorScheme="light">
        <MemoryRouter initialEntries={[`/imports/${jobId}`]}>
          <Routes>
            <Route path="/imports/:id" element={<ImportJobDetailsPage />} />
          </Routes>
        </MemoryRouter>
      </MantineProvider>
    </QueryClientProvider>
  );
}

describe('ImportJobDetailsPage cancellation UI', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(importApi.getImportErrors).mockResolvedValue({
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
  });

  it('shows confirmation dialog for PROCESSING job and updates to CANCELLED with partial-commit stats', async () => {
    const processingJob: ImportJobDetailsResponse = {
      jobId: 42,
      originalFileName: 'bulk.csv',
      status: 'PROCESSING',
      dryRun: false,
      cancelRequested: false,
      totalRecords: 200000,
      processedRecords: 40000,
      createdRecords: 39500,
      failedRecords: 500,
      unprocessedRecords: 160000,
      failureReason: null,
      attemptCount: 1,
      createdAt: '2026-12-27T10:00:00',
      startedAt: '2026-12-27T10:00:05',
      completedAt: null,
      cancelledAt: null,
      cancelledBy: null,
      cancellationReason: null,
    };

    const cancelledJob: ImportJobDetailsResponse = {
      ...processingJob,
      status: 'CANCELLED',
      cancelRequested: true,
      completedAt: '2026-12-27T10:02:00',
      cancelledAt: '2026-12-27T10:02:00',
      cancelledBy: 1,
      cancellationReason: 'Stopped by QA',
    };

    vi.mocked(importApi.getImportJobDetails)
      .mockResolvedValueOnce(processingJob)
      .mockResolvedValue(cancelledJob);
    vi.mocked(importApi.cancelImport).mockResolvedValueOnce(cancelledJob);

    renderDetailsPage(42);

    const cancelBtn = await screen.findByRole('button', { name: 'Cancel Import' });
    fireEvent.click(cancelBtn);

    expect(
      await screen.findByText(
        'Are you sure you want to cancel this import? Records already committed to the database will be retained. Remaining records will not be processed.'
      )
    ).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Cancellation Reason (Optional)'), {
      target: { value: 'Stopped by QA' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Confirm Cancel' }));

    await waitFor(() =>
      expect(importApi.cancelImport).toHaveBeenCalledWith(42, {
        reason: 'Stopped by QA',
      })
    );

    expect(await screen.findByText('Cancelled')).toBeInTheDocument();
    expect(
      screen.getByText(/Previously committed records \(39,500 created\) were retained/)
    ).toBeInTheDocument();
    expect(screen.getByText('160,000')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cancel Import' })).not.toBeInTheDocument();
  });

  it('hides Cancel Import button for COMPLETED terminal jobs', async () => {
    vi.mocked(importApi.getImportJobDetails).mockResolvedValueOnce({
      jobId: 43,
      originalFileName: 'done.csv',
      status: 'COMPLETED',
      dryRun: false,
      cancelRequested: false,
      totalRecords: 100,
      processedRecords: 100,
      createdRecords: 100,
      failedRecords: 0,
      unprocessedRecords: 0,
      failureReason: null,
      attemptCount: 1,
      createdAt: '2026-12-27T10:00:00',
      startedAt: '2026-12-27T10:00:01',
      completedAt: '2026-12-27T10:00:02',
      cancelledAt: null,
      cancelledBy: null,
      cancellationReason: null,
    });

    renderDetailsPage(43);
    expect(await screen.findByText('Completed')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Cancel Import' })).not.toBeInTheDocument();
  });
});
