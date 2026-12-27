import { expect, type Page } from '@playwright/test';

export class ImportJobsPage {
  constructor(private readonly page: Page) {}

  async goto() {
    await this.page.goto('/imports');
    await expect(
      this.page.getByRole('heading', { name: 'Import Jobs' })
    ).toBeVisible();
  }

  async filterByStatus(statusLabel: 'Queued' | 'Processing' | 'Completed' | 'Failed') {
    await this.page.getByRole('combobox', { name: 'Status' }).click();
    await this.page.getByRole('option', { name: statusLabel, exact: true }).click();
  }

  async clearFilters() {
    await this.page.getByRole('button', { name: 'Clear filters' }).first().click();
  }

  async setRowsPerPage(size: '10' | '20' | '50' | '100') {
    await this.page.getByRole('combobox', { name: 'Rows per page' }).click();
    await this.page.getByRole('option', { name: size, exact: true }).click();
  }
}
