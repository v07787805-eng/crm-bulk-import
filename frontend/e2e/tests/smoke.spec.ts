import fs from 'node:fs';
import { expect, test } from '../fixtures/authFixture';
import { DashboardPage } from '../pages/DashboardPage';
import { ImportJobDetailsPage } from '../pages/ImportJobDetailsPage';
import { ImportWizardPage } from '../pages/ImportWizardPage';
import { LoginPage } from '../pages/LoginPage';
import { MappingsPage } from '../pages/MappingsPage';
import { registerAndLoginTenant } from '../utils/apiHelper';
import {
  buildMixedErrorCsv,
  buildValidCsv,
  createPlaywrightFilePayload,
} from '../utils/csvGenerator';

test.describe('Core Smoke Suite @smoke', () => {
  test('user can log in, create a mapping, run dry-run and live imports, and download error CSV', async ({
    page,
    consoleErrors,
  }) => {
    const session = await registerAndLoginTenant('smoke');
    const loginPage = new LoginPage(page);
    await loginPage.goto();
    await loginPage.login(String(session.tenantId), session.email, session.password);

    const dashboard = new DashboardPage(page);
    await expect(
      page.getByRole('heading', { name: 'Import Overview' })
    ).toBeVisible();

    // 1. Create a mapping via UI
    const mappingsPage = new MappingsPage(page);
    await mappingsPage.goto();
    await mappingsPage.openCreateModal();
    await mappingsPage.fillMappingForm('Smoke CRM Mapping', {
      external_ref: 'Customer ID',
      full_name: 'Name',
      email: 'Email',
      phone: 'Phone',
      country_code: 'Country',
    });
    await mappingsPage.saveCreate();
    await expect(page.getByText('Smoke CRM Mapping', { exact: true })).toBeVisible();

    // 2. Run a dry-run import with mixed valid + invalid rows
    const wizard = new ImportWizardPage(page);
    await wizard.goto();
    await wizard.uploadCsv(
      createPlaywrightFilePayload(
        'smoke-dryrun.csv',
        buildMixedErrorCsv(`SMK_${Date.now()}`)
      )
    );
    await expect(page.getByText('smoke-dryrun.csv')).toBeVisible();
    await wizard.continueStep();
    await expect(page.getByText('CSV Data Preview')).toBeVisible();
    await wizard.continueStep();
    await page.getByRole('combobox', { name: 'Column Mapping' }).click();
    await page.getByRole('option', { name: /Smoke CRM Mapping/ }).click();
    await expect(page.getByText('All 5 CRM fields match headers')).toBeVisible();
    await wizard.continueStep();
    await wizard.selectExecutionMode(true);
    await wizard.continueStep();
    await wizard.confirmAndSubmit(true);

    await expect(page).toHaveURL(/\/imports\/\d+/);
    const detailsPage = new ImportJobDetailsPage(page);
    await detailsPage.waitForTerminalStatus();
    await expect(page.getByText('Completed', { exact: true })).toBeVisible();

    // Verify error table & CSV download
    await expect(page.getByText('Invalid email address')).toBeVisible();
    const download = await detailsPage.downloadErrorsCsv();
    const filePath = await download.path();
    expect(filePath).toBeTruthy();
    const csvText = fs.readFileSync(filePath!, 'utf-8');
    expect(csvText).toContain('record_number,column_name,rejected_value,error_message,created_at');
    expect(csvText).toContain('Invalid email address');

    // 3. Run a clean live import
    await wizard.goto();
    await wizard.uploadCsv(
      createPlaywrightFilePayload(
        'smoke-live.csv',
        buildValidCsv(3, `SMKLIVE_${Date.now()}`)
      )
    );
    await wizard.continueStep();
    await wizard.continueStep();
    await page.getByRole('combobox', { name: 'Column Mapping' }).click();
    await page.getByRole('option', { name: /Smoke CRM Mapping/ }).click();
    await wizard.continueStep();
    await wizard.selectExecutionMode(false);
    await wizard.continueStep();
    await wizard.confirmAndSubmit(false);

    await expect(page).toHaveURL(/\/imports\/\d+/);
    await detailsPage.waitForTerminalStatus();
    await expect(page.getByText('Completed', { exact: true })).toBeVisible();
    await expect(
      page.getByText('Every row in this import passed validation without errors.')
    ).toBeVisible();

    // 4. Dashboard reflects jobs
    await dashboard.goto();
    await expect(page.getByText('smoke-live.csv')).toBeVisible();

    expect(consoleErrors).toEqual([]);
  });
});
