import { expect, type Page } from '@playwright/test';

export class ImportWizardPage {
  constructor(private readonly page: Page) {}

  async goto() {
    await this.page.goto('/imports/new');
    await expect(
      this.page.getByRole('heading', { name: 'Import Customers from CSV' })
    ).toBeVisible();
  }

  async uploadCsv(file: {
    name: string;
    mimeType: string;
    buffer: Buffer;
  }) {
    const input = this.page.locator('input[type="file"]');
    await input.setInputFiles(file);
  }

  async uploadCsvFromPath(filePath: string) {
    const input = this.page.locator('input[type="file"]');
    await input.setInputFiles(filePath);
  }

  async continueStep() {
    await this.page.getByRole('button', { name: 'Continue' }).click();
  }

  async selectMappingById(mappingId: number) {
    const selectInput = this.page.getByRole('combobox', { name: 'Column Mapping' });
    await selectInput.click();
    await this.page
      .getByRole('option', { name: new RegExp(`ID #${mappingId}`) })
      .click();
  }

  async selectExecutionMode(dryRun: boolean) {
    if (dryRun) {
      await this.page.getByText('Dry Run (Validate Only)').click();
    } else {
      await this.page.getByText('Live Import (Create Customers)').click();
    }
  }

  async confirmAndSubmit(dryRun: boolean) {
    const label = dryRun
      ? 'I confirm I want to run a dry-run validation job on this CSV.'
      : 'I confirm I want to import valid customer records from this CSV into the CRM database.';
    await this.page.getByLabel(label).check();
    await this.page.getByRole('button', { name: 'Submit Import Job' }).click();
  }
}
