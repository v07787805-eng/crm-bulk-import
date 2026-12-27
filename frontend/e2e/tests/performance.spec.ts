import path from 'node:path';
import { expect, injectAuthSession, test } from '../fixtures/authFixture';
import { ImportJobDetailsPage } from '../pages/ImportJobDetailsPage';
import { ImportJobsPage } from '../pages/ImportJobsPage';
import { ImportWizardPage } from '../pages/ImportWizardPage';
import {
  API_BASE_URL,
  createMappingViaApi,
  registerAndLoginTenant,
} from '../utils/apiHelper';
import { writeLargeCsvFile } from '../utils/csvGenerator';

const SEED_TENANT_ID = process.env.E2E_SEED_TENANT_ID;
const SEED_EMAIL = process.env.E2E_SEED_EMAIL;
const SEED_PASSWORD = process.env.E2E_SEED_PASSWORD;

test.describe('Large Dataset & Performance Tests @performance', () => {
  test('P1: measures UI & API timings on 100k+ seeded dataset when E2E_SEED_* credentials are provided', async ({
    page,
  }) => {
    test.skip(
      !SEED_TENANT_ID || !SEED_EMAIL || !SEED_PASSWORD,
      'Set E2E_SEED_TENANT_ID, E2E_SEED_EMAIL, and E2E_SEED_PASSWORD to run 100k+ seeded dataset timings.'
    );

    const loginRes = await fetch(`${API_BASE_URL}/api/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        tenantId: SEED_TENANT_ID,
        email: SEED_EMAIL,
        password: SEED_PASSWORD,
      }),
    });
    expect(loginRes.ok).toBe(true);
    const auth = await loginRes.json();

    await injectAuthSession(page, auth);

    // 1. Dashboard load timing
    const tDashStart = performance.now();
    await page.goto('/');
    await expect(
      page.getByRole('heading', { name: 'Import Overview' })
    ).toBeVisible();
    await expect(page.getByText(/100,00\d/)).toBeVisible({ timeout: 20_000 });
    const dashMs = Math.round(performance.now() - tDashStart);

    // 2. Import History load + pagination + status filter timing
    const history = new ImportJobsPage(page);
    const tHistStart = performance.now();
    await history.goto();
    await expect(page.getByText(/Showing \d+ of 100,00\d jobs/)).toBeVisible();
    const histMs = Math.round(performance.now() - tHistStart);

    const tPageStart = performance.now();
    await page.getByRole('button', { name: '2', exact: true }).click();
    await expect(page.locator('tbody tr').first()).toBeVisible();
    const pageMs = Math.round(performance.now() - tPageStart);

    const tFilterStart = performance.now();
    await history.filterByStatus('Failed');
    await expect(page.locator('tbody tr').first()).toBeVisible();
    const filterMs = Math.round(performance.now() - tFilterStart);

    // 3. Open a failed job with seeded errors
    const tDetailStart = performance.now();
    await page.locator('tbody tr').first().click();
    await expect(page.getByText('Row-Level Validation Errors')).toBeVisible();
    const detailMs = Math.round(performance.now() - tDetailStart);

    console.log(
      `[PERF 100k+ Seeded] Dashboard=${dashMs}ms | History=${histMs}ms | Page2=${pageMs}ms | Filter=${filterMs}ms | Details=${detailMs}ms`
    );

    expect(dashMs).toBeLessThan(10_000);
    expect(histMs).toBeLessThan(10_000);
    expect(pageMs).toBeLessThan(5_000);
    expect(filterMs).toBeLessThan(5_000);
  });

  test('P2: dry-run CSV import wizard handles 1k, 50k, 100k, and 200k-row files smoothly', async ({
    page,
  }) => {
    test.setTimeout(240_000);

    const session = await registerAndLoginTenant('perf_csv');
    const mapping = await createMappingViaApi(session.accessToken, 'Perf CSV Map');
    await injectAuthSession(page, session);

    const tmpDir = path.resolve('e2e/.tmp');
    const sizes = [1000, 50000, 100000, 200000];

    for (const size of sizes) {
      const filePath = path.join(tmpDir, `perf_${size}.csv`);
      writeLargeCsvFile(filePath, size, `P${size}`, 50);

      const wizard = new ImportWizardPage(page);
      await wizard.goto();

      const tPreviewStart = performance.now();
      await wizard.uploadCsvFromPath(filePath);
      await expect(page.getByText(`perf_${size}.csv`)).toBeVisible();
      await expect(page.getByText('5 columns detected')).toBeVisible();
      const previewMs = Math.round(performance.now() - tPreviewStart);

      await wizard.continueStep();
      await expect(page.getByText('CSV Data Preview')).toBeVisible();
      await wizard.continueStep();
      await wizard.selectMappingById(mapping.id);
      await wizard.continueStep();
      await wizard.selectExecutionMode(true);
      await wizard.continueStep();

      const tSubmitStart = performance.now();
      await wizard.confirmAndSubmit(true);
      await expect(page).toHaveURL(/\/imports\/\d+/, { timeout: 60_000 });
      const submitMs = Math.round(performance.now() - tSubmitStart);

      const details = new ImportJobDetailsPage(page);
      await details.waitForTerminalStatus(120_000);
      await expect(page.getByText('Completed', { exact: true })).toBeVisible();

      console.log(
        `[PERF CSV ${size} rows] Preview=${previewMs}ms | Upload+Accept=${submitMs}ms`
      );
    }
  });
});
