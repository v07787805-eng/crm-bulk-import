import { expect, injectAuthSession, test } from '../fixtures/authFixture';
import { DashboardPage } from '../pages/DashboardPage';
import {
  createMappingViaApi,
  registerAndLoginTenant,
  submitImportViaApi,
  waitForJobTerminalViaApi,
} from '../utils/apiHelper';
import { buildValidCsv } from '../utils/csvGenerator';

test.describe('Dashboard Tests @regression', () => {
  test('B1-B4: loads dashboard with accurate counts and recent jobs', async ({
    page,
    consoleErrors,
  }) => {
    const session = await registerAndLoginTenant('dash');
    const mapping = await createMappingViaApi(session.accessToken, 'Dash Map');

    const imp1 = await submitImportViaApi(
      session.accessToken,
      buildValidCsv(2, `D1_${Date.now()}`),
      'dash-job-1.csv',
      mapping.id,
      true
    );
    await waitForJobTerminalViaApi(session.accessToken, imp1.jobId);

    const imp2 = await submitImportViaApi(
      session.accessToken,
      'WrongHeader1,WrongHeader2\n1,2\n',
      'dash-job-failed.csv',
      mapping.id,
      true
    );
    await waitForJobTerminalViaApi(session.accessToken, imp2.jobId);

    await injectAuthSession(page, session);
    const dashboard = new DashboardPage(page);
    await dashboard.goto();

    await expect(dashboard.kpiCardValue('Total Import Jobs')).toContainText('2');
    await expect(dashboard.kpiCardValue('Completed')).toContainText('1');
    await expect(dashboard.kpiCardValue('Failed Jobs')).toContainText('1');
    await expect(page.getByText('dash-job-1.csv')).toBeVisible();
    await expect(page.getByText('dash-job-failed.csv')).toBeVisible();
    expect(consoleErrors).toEqual([]);
  });

  test('B5: active jobs on dashboard update via polling', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('dash_poll');
    const mapping = await createMappingViaApi(session.accessToken, 'Poll Map');

    await submitImportViaApi(
      session.accessToken,
      buildValidCsv(20, `DP_${Date.now()}`),
      'dash-polling.csv',
      mapping.id,
      true
    );

    await injectAuthSession(page, session);
    const dashboard = new DashboardPage(page);
    await dashboard.goto();

    await expect(page.getByText('dash-polling.csv')).toBeVisible();
    await expect(
      page.locator('tr', { hasText: 'dash-polling.csv' }).getByText('Completed')
    ).toBeVisible({ timeout: 30_000 });
  });

  test('B6: empty-state renders cleanly for fresh tenant', async ({
    authenticatedPage,
    consoleErrors,
  }) => {
    await expect(authenticatedPage.getByText('No import jobs yet')).toBeVisible();
    await expect(
      authenticatedPage.getByRole('button', { name: 'Start First Import' })
    ).toBeVisible();
    expect(consoleErrors).toEqual([]);
  });

  test('B7: API failure on dashboard displays error state with retry', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('dash_err');
    await injectAuthSession(page, session);

    await page.route('**/api/imports**', (route) =>
      route.fulfill({
        status: 500,
        contentType: 'application/json',
        body: JSON.stringify({
          status: 500,
          error: 'Internal Server Error',
          message: 'Simulated database outage',
        }),
      })
    );

    await page.goto('/');
    await expect(page.getByText('Unable to load data').first()).toBeVisible();
    await expect(page.getByText('Simulated database outage').first()).toBeVisible();
    await expect(page.getByRole('button', { name: 'Try again' }).first()).toBeVisible();
  });
});
