import { expect, type Locator, type Page } from '@playwright/test';

export class DashboardPage {
  constructor(private readonly page: Page) {}

  async goto() {
    await this.page.goto('/');
    await expect(
      this.page.getByRole('heading', { name: 'Import Overview' })
    ).toBeVisible();
  }

  kpiCardValue(title: string): Locator {
    return this.page
      .locator('.mantine-Card-root')
      .filter({ hasText: title })
      .first();
  }

  async logout() {
    await this.page.getByRole('button', { name: 'User menu' }).click();
    await this.page.getByRole('menuitem', { name: 'Sign out' }).click();
    await expect(this.page).toHaveURL(/\/login/);
  }
}
