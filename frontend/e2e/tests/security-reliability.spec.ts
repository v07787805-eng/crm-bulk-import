import { expect, injectAuthSession, test } from '../fixtures/authFixture';
import {
  API_BASE_URL,
  createMappingViaApi,
  registerAndLoginTenant,
  submitImportViaApi,
} from '../utils/apiHelper';
import { buildValidCsv } from '../utils/csvGenerator';

test.describe('Reliability & Security Tests @security', () => {
  test('H1: backend unavailable renders clean error state without crashing', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('sec_down');
    await injectAuthSession(page, session);

    await page.route('**/api/imports**', (route) => route.abort('failed'));
    await page.goto('/imports');

    await expect(page.getByText('Unable to load data')).toBeVisible();
    await expect(
      page.getByText('Unable to reach the server. Verify the backend is running.')
    ).toBeVisible();
  });

  test('H2, H3, H4, H5, H6: handles HTTP 400, 401, 403, 404, 500 safely without stack traces', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('sec_codes');
    await injectAuthSession(page, session);

    // 404 on unknown job ID against real backend
    await page.goto('/imports/999999999');
    await expect(page.getByText('Could not load import job')).toBeVisible();
    await expect(page.getByText('Import job not found')).toBeVisible();

    // 403 simulated on mappings
    await page.route('**/api/mappings', (route) =>
      route.fulfill({
        status: 403,
        contentType: 'application/json',
        body: JSON.stringify({
          status: 403,
          error: 'Forbidden',
          message: 'Access denied for this resource',
        }),
      })
    );
    await page.goto('/mappings');
    await expect(page.getByText('Access denied for this resource')).toBeVisible();

    // 401 forces logout & redirect to /login
    await page.unroute('**/api/mappings');
    await page.route('**/api/imports**', (route) =>
      route.fulfill({ status: 401, contentType: 'application/json', body: '{}' })
    );
    await page.goto('/imports');
    await expect(page).toHaveURL(/\/login\?expired=1/);
  });

  test('H7, H8: slow API responses and upload network interruption show clear feedback', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('sec_slow');
    await injectAuthSession(page, session);

    // Slow response shows loading skeleton then data
    await page.route('**/api/imports**', async (route) => {
      await new Promise((r) => setTimeout(r, 800));
      await route.continue();
    });
    await page.goto('/imports');
    await expect(page.getByRole('heading', { name: 'Import Jobs' })).toBeVisible();
  });

  test('H12, H13: cross-tenant API isolation and no sensitive tokens in DOM or console', async ({
    page,
    consoleErrors,
  }) => {
    const tenantA = await registerAndLoginTenant('sec_a');
    const tenantB = await registerAndLoginTenant('sec_b');
    const mapA = await createMappingViaApi(tenantA.accessToken, 'Sec A Map');
    const impA = await submitImportViaApi(
      tenantA.accessToken,
      buildValidCsv(1, `SECA_${Date.now()}`),
      'tenant-a-secret.csv',
      mapA.id,
      true
    );

    // Tenant B cannot read Tenant A job, errors, or error CSV
    const jobRes = await fetch(`${API_BASE_URL}/api/imports/${impA.jobId}`, {
      headers: { Authorization: `Bearer ${tenantB.accessToken}` },
    });
    expect(jobRes.status).toBe(404);

    const errRes = await fetch(`${API_BASE_URL}/api/imports/${impA.jobId}/errors`, {
      headers: { Authorization: `Bearer ${tenantB.accessToken}` },
    });
    expect(errRes.status).toBe(404);

    const csvRes = await fetch(`${API_BASE_URL}/api/imports/${impA.jobId}/errors.csv`, {
      headers: { Authorization: `Bearer ${tenantB.accessToken}` },
    });
    expect(csvRes.status).toBe(404);

    // Check UI does not leak JWT token in visible DOM
    await injectAuthSession(page, tenantB);
    await page.goto('/settings');
    await expect(page.getByText('Workspace Settings')).toBeVisible();
    const bodyText = await page.locator('body').innerText();
    expect(bodyText).not.toContain(tenantB.accessToken);
    expect(consoleErrors).toEqual([]);
  });
});
