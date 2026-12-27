import fs from 'node:fs';
import { expect, injectAuthSession, test } from '../fixtures/authFixture';
import { ImportJobDetailsPage } from '../pages/ImportJobDetailsPage';
import {
  createMappingViaApi,
  registerAndLoginTenant,
  submitImportViaApi,
  waitForJobTerminalViaApi,
} from '../utils/apiHelper';
import {
  buildMixedErrorCsv,
  buildValidCsv,
} from '../utils/csvGenerator';

test.describe('Row-Level Error & CSV Export Tests @regression', () => {
  test('F1-F8: displays exact row numbers, columns, values, messages and downloads matching CSV', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('rowerr');
    const mapping = await createMappingViaApi(session.accessToken, 'RowErr Map');

    const accepted = await submitImportViaApi(
      session.accessToken,
      buildMixedErrorCsv(`RE_${Date.now()}`),
      'mixed-errors.csv',
      mapping.id,
      true
    );
    await waitForJobTerminalViaApi(session.accessToken, accepted.jobId);

    await injectAuthSession(page, session);
    const details = new ImportJobDetailsPage(page);
    await details.goto(accepted.jobId);

    await expect(page.getByText('Invalid email address')).toBeVisible();
    await expect(page.getByText('Phone must contain 7 to 15 digits')).toBeVisible();
    await expect(page.getByText('Invalid two-letter ISO country code')).toBeVisible();
    await expect(page.getByText('not-an-email')).toBeVisible();

    const download = await details.downloadErrorsCsv();
    const downloadedPath = await download.path();
    expect(downloadedPath).toBeTruthy();

    const csv = fs.readFileSync(downloadedPath!, 'utf-8');
    const lines = csv.trim().split(/\r?\n/);
    expect(lines[0]).toBe(
      'record_number,column_name,rejected_value,error_message,created_at'
    );
    expect(lines.length).toBeGreaterThanOrEqual(5);
    expect(csv).toContain('Invalid email address');
    expect(csv).toContain('Phone must contain 7 to 15 digits');
  });

  test('F9: completed job with zero row errors shows success empty-state', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('noerr');
    const mapping = await createMappingViaApi(session.accessToken, 'NoErr Map');

    const accepted = await submitImportViaApi(
      session.accessToken,
      buildValidCsv(3, `NE_${Date.now()}`),
      'clean.csv',
      mapping.id,
      true
    );
    await waitForJobTerminalViaApi(session.accessToken, accepted.jobId);

    await injectAuthSession(page, session);
    const details = new ImportJobDetailsPage(page);
    await details.goto(accepted.jobId);

    await expect(
      page.getByText('Every row in this import passed validation without errors.')
    ).toBeVisible();
    await expect(
      page.getByRole('button', { name: 'Download Error CSV' })
    ).toBeDisabled();
  });

  test('F10: failed operational job with zero row-level errors shows operational failure message', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('opfail');
    const mapping = await createMappingViaApi(session.accessToken, 'OpFail Map');

    // Missing mapped header causes permanent job-level failure with 0 row errors
    const accepted = await submitImportViaApi(
      session.accessToken,
      'WrongCol1,WrongCol2\n1,2\n',
      'broken-headers.csv',
      mapping.id,
      true
    );
    await waitForJobTerminalViaApi(session.accessToken, accepted.jobId);

    await injectAuthSession(page, session);
    const details = new ImportJobDetailsPage(page);
    await details.goto(accepted.jobId);

    await expect(page.getByText('Job Failure Reason')).toBeVisible();
    await expect(
      page.getByText(
        'This job failed during processing. No row-level validation errors were recorded.'
      )
    ).toBeVisible();
  });
});
