import { expect, type Page } from '@playwright/test';

export class ImportJobDetailsPage {
  constructor(private readonly page: Page) {}

  async goto(jobId: number) {
    await this.page.goto(`/imports/${jobId}`);
    await expect(
      this.page.getByRole('heading', { name: `Job #${jobId}` })
    ).toBeVisible();
  }

  async waitForTerminalStatus(timeoutMs = 45_000) {
    await expect(
      this.page.locator('.mantine-Badge-root', {
        hasText: /^(Completed|Failed)$/,
      }).first()
    ).toBeVisible({ timeout: timeoutMs });
  }

  async downloadErrorsCsv() {
    const downloadPromise = this.page.waitForEvent('download');
    await this.page.getByRole('button', { name: 'Download Error CSV' }).click();
    return downloadPromise;
  }
}
