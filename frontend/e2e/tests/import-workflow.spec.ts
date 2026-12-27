import crypto from 'node:crypto';
import { expect, injectAuthSession, test } from '../fixtures/authFixture';
import { ImportJobDetailsPage } from '../pages/ImportJobDetailsPage';
import { ImportWizardPage } from '../pages/ImportWizardPage';
import {
  API_BASE_URL,
  createMappingViaApi,
  registerAndLoginTenant,
  submitImportViaApi,
  waitForJobTerminalViaApi,
} from '../utils/apiHelper';
import {
  buildValidCsv,
  createPlaywrightFilePayload,
} from '../utils/csvGenerator';

test.describe('Import Workflow Tests @regression', () => {
  test('E1-E7, E11: dry-run does not create customers, live import creates customers, 100% progress & refresh persistence', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('wf');
    const mapping = await createMappingViaApi(session.accessToken, 'WF Map');
    const prefix = `WF_${Date.now()}`;
    const csv = buildValidCsv(4, prefix);

    await injectAuthSession(page, session);
    const wizard = new ImportWizardPage(page);

    // Dry Run
    await wizard.goto();
    await wizard.uploadCsv(createPlaywrightFilePayload('wf-dry.csv', csv));
    await wizard.continueStep();
    await wizard.continueStep();
    await wizard.selectMappingById(mapping.id);
    await wizard.continueStep();
    await wizard.selectExecutionMode(true);
    await wizard.continueStep();
    await wizard.confirmAndSubmit(true);

    const details = new ImportJobDetailsPage(page);
    await details.waitForTerminalStatus();
    await expect(page.getByText('Valid (Simulated)')).toBeVisible();
    await expect(page.getByText('100%')).toBeVisible();

    // Live Import using the exact same CSV proves dry-run did NOT insert customer external_refs
    await wizard.goto();
    await wizard.uploadCsv(createPlaywrightFilePayload('wf-live.csv', csv));
    await wizard.continueStep();
    await wizard.continueStep();
    await wizard.selectMappingById(mapping.id);
    await wizard.continueStep();
    await wizard.selectExecutionMode(false);
    await wizard.continueStep();
    await wizard.confirmAndSubmit(false);

    await details.waitForTerminalStatus();
    await expect(page.getByText('100%')).toBeVisible();
    await expect(
      page.getByText('Every row in this import passed validation without errors.')
    ).toBeVisible();

    // Refresh job details page and verify persistence
    await page.reload();
    await expect(page.getByText('wf-live.csv')).toBeVisible();
    await expect(page.getByText('Completed', { exact: true })).toBeVisible();
  });

  test('E8: idempotency key prevents duplicate import job creation', async () => {
    const session = await registerAndLoginTenant('idem');
    const mapping = await createMappingViaApi(session.accessToken, 'Idem Map');
    const csv = buildValidCsv(2, `IDEM_${Date.now()}`);
    const key = `idem-${crypto.randomUUID()}`;

    const first = await submitImportViaApi(
      session.accessToken,
      csv,
      'idem.csv',
      mapping.id,
      true,
      key
    );
    const second = await submitImportViaApi(
      session.accessToken,
      csv,
      'idem.csv',
      mapping.id,
      true,
      key
    );

    expect(second.jobId).toBe(first.jobId);

    // Reusing key with different dryRun returns 409 Conflict
    const formData = new FormData();
    formData.append('file', new Blob([csv], { type: 'text/csv' }), 'idem.csv');
    formData.append(
      'request',
      new Blob([JSON.stringify({ mappingId: mapping.id, dryRun: false })], {
        type: 'application/json',
      })
    );
    const conflictRes = await fetch(`${API_BASE_URL}/api/imports`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${session.accessToken}`,
        'Idempotency-Key': key,
      },
      body: formData,
    });
    expect(conflictRes.status).toBe(409);
  });

  test('E9, E12: duplicate external_ref across imports is reported as row error & multiple imports stay isolated', async ({
    page,
  }) => {
    const session = await registerAndLoginTenant('dup_ext');
    const mapping = await createMappingViaApi(session.accessToken, 'Dup Map');
    const prefix = `DUP_${Date.now()}`;
    const csv = buildValidCsv(2, prefix);

    const job1 = await submitImportViaApi(
      session.accessToken,
      csv,
      'first-live.csv',
      mapping.id,
      false
    );
    await waitForJobTerminalViaApi(session.accessToken, job1.jobId);

    const job2 = await submitImportViaApi(
      session.accessToken,
      csv,
      'second-dup-live.csv',
      mapping.id,
      false
    );
    const job2Done = await waitForJobTerminalViaApi(session.accessToken, job2.jobId);
    expect(job2Done.failedRecords).toBe(2);

    await injectAuthSession(page, session);
    const details = new ImportJobDetailsPage(page);
    await details.goto(job2.jobId);
    await expect(page.getByText('second-dup-live.csv')).toBeVisible();
    await expect(page.getByText(/Duplicate|already exists/i).first()).toBeVisible();
  });
});
