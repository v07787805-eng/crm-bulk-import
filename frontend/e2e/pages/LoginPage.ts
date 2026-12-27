import { expect, type Page } from '@playwright/test';

export class LoginPage {
  constructor(private readonly page: Page) {}

  async goto() {
    await this.page.goto('/login');
    await expect(
      this.page.getByRole('heading', { name: 'Sign in to your workspace' })
    ).toBeVisible();
  }

  async fillCredentials(tenantId: string, email: string, password: string) {
    await this.page.getByLabel('Tenant ID').fill(tenantId);
    await this.page.getByLabel('Work Email').fill(email);
    await this.page.getByRole('textbox', { name: 'Password' }).fill(password);
  }

  async submit() {
    await this.page.getByRole('button', { name: 'Sign in' }).click();
  }

  async login(tenantId: string, email: string, password: string) {
    await this.fillCredentials(tenantId, email, password);
    await this.submit();
  }
}
