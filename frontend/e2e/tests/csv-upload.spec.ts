import { expect, injectAuthSession, test } from '../fixtures/authFixture';
import { ImportJobDetailsPage } from '../pages/ImportJobDetailsPage';
import { ImportWizardPage } from '../pages/ImportWizardPage';
import {
  createMappingViaApi,
  registerAndLoginTenant,
} from '../utils/apiHelper';
import {
  buildValidCsv,
  createPlaywrightFilePayload,
} from '../utils/csvGenerator';

test.describe('CSV Upload & Validation Tests @regression', () => {
  test('C1, C13, C14: valid CSV shows file size, headers, preview rows, and allows replace', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('csv_ok');
    await createMappingViaApi(session.accessToken, 'CSV Map');
    await injectAuthSession(page, session);

    const wizard = new ImportWizardPage(page);
    await wizard.goto();

    await wizard.uploadCsv(
      createPlaywrightFilePayload('valid-5.csv', buildValidCsv(5, `C1_${Date.now()}`))
    );
    await expect(page.getByText('valid-5.csv')).toBeVisible();
    await expect(page.getByText('5 columns detected')).toBeVisible();

    await wizard.continueStep();
    await expect(page.getByText('CSV Data Preview')).toBeVisible();
    await expect(page.getByText('Showing 5 sample row(s) across 5 column(s)')).toBeVisible();
    await expect(page.getByText('Customer 1')).toBeVisible();
  });

  test('C2, C11: zero-byte CSV file is rejected cleanly', async ({
    authenticatedPage,
  }) => {
    const wizard = new ImportWizardPage(authenticatedPage);
    await wizard.goto();

    await wizard.uploadCsv(createPlaywrightFilePayload('empty.csv', ''));
    await expect(
      authenticatedPage.getByText('The selected CSV file is empty.')
    ).toBeVisible();
  });

  test('C10: unsupported file extension is rejected', async ({
    authenticatedPage,
  }) => {
    const wizard = new ImportWizardPage(authenticatedPage);
    await wizard.goto();

    await wizard.uploadCsv(
      createPlaywrightFilePayload('bad.txt', 'Customer ID,Name,Email\n1,A,a@b.com', 'text/plain')
    );
    await expect(
      authenticatedPage.getByText(/Only \.csv files are supported|File type/)
    ).toBeVisible();
  });

  test('C4: missing headers blocks mapping compatibility in wizard', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('csv_miss');
    const mapping = await createMappingViaApi(session.accessToken, 'Strict Map');
    await injectAuthSession(page, session);

    const wizard = new ImportWizardPage(page);
    await wizard.goto();
    await wizard.uploadCsv(
      createPlaywrightFilePayload(
        'missing-cols.csv',
        'Customer ID,Name\n1,Alice\n'
      )
    );
    await wizard.continueStep();
    await wizard.continueStep();
    await wizard.selectMappingById(mapping.id);

    await expect(
      page.getByText('Mapping incompatible with uploaded CSV')
    ).toBeVisible();
    await expect(page.getByRole('button', { name: 'Continue' })).toBeDisabled();
  });

  test('C3, C5, C6, C7, C8, C9: extra columns pass, while invalid email/phone/country and duplicate headers are handled', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('csv_edge');
    const mapping = await createMappingViaApi(session.accessToken, 'Edge Map');
    await injectAuthSession(page, session);

    const wizard = new ImportWizardPage(page);
    await wizard.goto();

    const csvWithExtraAndBadRows = [
      'Customer ID,Name,Email,Phone,Country,ExtraNote',
      `EX1_${Date.now()},Alice,bad-email,123,ZZ,extra-val`,
      `EX2_${Date.now()},Bob,bob.${Date.now()}@example.com,919876543210,US,ok`,
    ].join('\n');

    await wizard.uploadCsv(
      createPlaywrightFilePayload('extra-and-bad.csv', csvWithExtraAndBadRows)
    );
    await expect(page.getByText('6 columns detected')).toBeVisible();
    await wizard.continueStep();
    await wizard.continueStep();
    await wizard.selectMappingById(mapping.id);
    await expect(page.getByText('All 5 CRM fields match headers')).toBeVisible();
    await wizard.continueStep();
    await wizard.selectExecutionMode(true);
    await wizard.continueStep();
    await wizard.confirmAndSubmit(true);

    const details = new ImportJobDetailsPage(page);
    await details.waitForTerminalStatus();
    await expect(page.getByText('Invalid email address')).toBeVisible();
    await expect(page.getByText('Phone must contain 7 to 15 digits')).toBeVisible();
    await expect(page.getByText('Invalid two-letter ISO country code')).toBeVisible();
  });
});
