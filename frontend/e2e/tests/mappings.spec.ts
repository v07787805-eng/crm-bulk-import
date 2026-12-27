import { expect, injectAuthSession, test } from '../fixtures/authFixture';
import { MappingsPage } from '../pages/MappingsPage';
import {
  API_BASE_URL,
  createMappingViaApi,
  registerAndLoginTenant,
} from '../utils/apiHelper';
import { createPlaywrightFilePayload } from '../utils/csvGenerator';

test.describe('Field Mapping CRUD & Versioning Tests @regression', () => {
  test('D1-D4, D9: create via sample CSV, edit (version increments), and delete mapping', async ({
    authenticatedPage,
  }) => {
    const mappingsPage = new MappingsPage(authenticatedPage);
    await mappingsPage.goto();

    // Create using sample CSV header reader
    await mappingsPage.openCreateModal();
    await mappingsPage.uploadSampleCsvInModal(
      createPlaywrightFilePayload(
        'sample-headers.csv',
        'Customer ID,Name,Email,Phone,Country\n1,A,a@b.com,919876543210,US\n'
      )
    );
    await expect(
      authenticatedPage.getByText('Loaded headers from sample-headers.csv (5 columns)')
    ).toBeVisible();

    await authenticatedPage.getByRole('dialog').getByLabel('Mapping Name').fill('E2E Versioned Map');
    await mappingsPage.saveCreate();

    await expect(
      authenticatedPage.getByText('E2E Versioned Map', { exact: true })
    ).toBeVisible();
    await expect(authenticatedPage.getByText('v1', { exact: true })).toBeVisible();

    // Edit mapping -> creates v2
    const row = authenticatedPage.locator('tr', { hasText: 'E2E Versioned Map' }).first();
    await row.getByRole('button', { name: 'Edit' }).click();
    await expect(authenticatedPage.getByRole('dialog')).toBeVisible();
    await mappingsPage.saveNewVersion();

    await expect(authenticatedPage.getByText('v2', { exact: true })).toBeVisible();

    // Delete v2
    const v2Row = authenticatedPage
      .locator('tr', { hasText: 'E2E Versioned Map' })
      .filter({ hasText: 'v2' });
    await v2Row.getByRole('button', { name: 'Delete' }).click();
    await authenticatedPage
      .getByRole('dialog')
      .getByRole('button', { name: 'Delete' })
      .click();

    await expect(v2Row).toHaveCount(0);
  });

  test('D7: prevents incomplete or duplicate column mappings', async ({
    authenticatedPage,
  }) => {
    const mappingsPage = new MappingsPage(authenticatedPage);
    await mappingsPage.goto();
    await mappingsPage.openCreateModal();

    // Empty name
    await mappingsPage.saveCreate();
    await expect(
      authenticatedPage.getByText('Mapping name is required.')
    ).toBeVisible();

    // Duplicate CSV header mapped to multiple fields
    await mappingsPage.fillMappingForm('Duplicate Header Map', {
      external_ref: 'SameCol',
      full_name: 'SameCol',
      email: 'Email',
      phone: 'Phone',
      country_code: 'Country',
    });
    await mappingsPage.saveCreate();
    await expect(
      authenticatedPage.getByText(
        'Each CSV column can only be mapped to one CRM destination field.'
      )
    ).toBeVisible();
  });

  test('D8: mappings are strictly tenant-specific @security', async ({
    page,
  }) => {
    const tenant1 = await registerAndLoginTenant('map_t1');
    const tenant2 = await registerAndLoginTenant('map_t2');
    const m1 = await createMappingViaApi(tenant1.accessToken, 'Tenant1 Only Map');

    const res = await fetch(`${API_BASE_URL}/api/mappings/${m1.id}`, {
      headers: { Authorization: `Bearer ${tenant2.accessToken}` },
    });
    expect(res.status).toBe(404);

    await injectAuthSession(page, tenant2);
    const mappingsPage = new MappingsPage(page);
    await mappingsPage.goto();
    await expect(page.getByText('Tenant1 Only Map')).toHaveCount(0);
  });
});
