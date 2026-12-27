import { expect, injectAuthSession, test } from '../fixtures/authFixture';
import { ImportJobsPage } from '../pages/ImportJobsPage';
import {
  createMappingViaApi,
  registerAndLoginTenant,
  submitImportViaApi,
  waitForJobTerminalViaApi,
} from '../utils/apiHelper';
import { buildValidCsv } from '../utils/csvGenerator';

test.describe('Import History Pagination & Filter Tests @regression', () => {
  test('G1-G10: pagination, status filters, date filters, combined filters, and empty results', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('hist');
    const mapping = await createMappingViaApi(session.accessToken, 'Hist Map');

    // Create 11 completed jobs + 1 failed job (so page size 10 has 2 pages)
    const jobs: number[] = [];
    for (let i = 1; i <= 11; i++) {
      const imp = await submitImportViaApi(
        session.accessToken,
        buildValidCsv(1, `H${i}_${Date.now()}`),
        `hist-ok-${i}.csv`,
        mapping.id,
        true
      );
      jobs.push(imp.jobId);
    }
    const failedImp = await submitImportViaApi(
      session.accessToken,
      'BadCol1,BadCol2\n1,2\n',
      'hist-failed.csv',
      mapping.id,
      true
    );
    jobs.push(failedImp.jobId);

    for (const id of jobs) {
      await waitForJobTerminalViaApi(session.accessToken, id);
    }

    await injectAuthSession(page, session);
    const historyPage = new ImportJobsPage(page);
    await historyPage.goto();

    await historyPage.setRowsPerPage('10');
    await expect(page.getByText('Showing 10 of 12 jobs')).toBeVisible();

    // Next page (page 2)
    await page.getByRole('button', { name: '2', exact: true }).click();
    await expect(page.getByText('Showing 2 of 12 jobs')).toBeVisible();

    // Back to page 1
    await page.getByRole('button', { name: '1', exact: true }).click();
    await expect(page.getByText('Showing 10 of 12 jobs')).toBeVisible();

    // Filter by FAILED
    await historyPage.filterByStatus('Failed');
    await expect(page.getByText('Showing 1 of 1 jobs')).toBeVisible();
    await expect(page.getByText('hist-failed.csv')).toBeVisible();

    // Filter by COMPLETED
    await historyPage.filterByStatus('Completed');
    await expect(page.getByText('Showing 10 of 11 jobs')).toBeVisible();

    // Filter by QUEUED -> empty results
    await historyPage.filterByStatus('Queued');
    await expect(page.getByText('No matching import jobs')).toBeVisible();

    // Clear filters
    await historyPage.clearFilters();
    await expect(page.getByText('Showing 10 of 12 jobs')).toBeVisible();

    // Date filter (today)
    const today = new Date().toISOString().slice(0, 10);
    await page.getByLabel('From Date').fill(today);
    await page.getByLabel('To Date').fill(today);
    await expect(page.getByText('Showing 10 of 12 jobs')).toBeVisible();

    // Future date -> empty results
    await page.getByLabel('From Date').fill('2099-01-01');
    await page.getByLabel('To Date').fill('2099-01-02');
    await expect(page.getByText('No matching import jobs')).toBeVisible();
  });
});
