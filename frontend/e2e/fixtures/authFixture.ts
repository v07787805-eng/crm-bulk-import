import { test as base, expect, type Page } from '@playwright/test';
import {
  registerAndLoginTenant,
  type TenantSession,
} from '../utils/apiHelper';

interface AuthFixtures {
  tenantSession: TenantSession;
  authenticatedPage: Page;
  consoleErrors: string[];
}

export async function injectAuthSession(
  page: Page,
  session: TenantSession
): Promise<void> {
  if (page.url() === 'about:blank') {
    await page.goto('/login');
  }
  await page.evaluate((auth) => {
    window.localStorage.setItem(
      'importflow_auth_session',
      JSON.stringify({
        accessToken: auth.accessToken,
        user: {
          userId: auth.userId,
          tenantId: auth.tenantId,
          name: auth.name,
          email: auth.email,
          role: auth.role,
        },
      })
    );
  }, session);
}

export const test = base.extend<AuthFixtures>({
  consoleErrors: async ({ page }, provide) => {
    const errors: string[] = [];
    page.on('pageerror', (err) => {
      errors.push(`pageerror: ${err.message}`);
    });
    page.on('console', (msg) => {
      if (msg.type() === 'error') {
        errors.push(`console.error: ${msg.text()}`);
      }
    });
    await provide(errors);
  },

  tenantSession: async (_fixtures, provide) => {
    const session = await registerAndLoginTenant('e2e');
    await provide(session);
  },

  authenticatedPage: async ({ page, tenantSession, consoleErrors }, provide) => {
    void consoleErrors;
    await injectAuthSession(page, tenantSession);
    await page.goto('/');
    await expect(page.getByRole('heading', { name: 'Import Overview' })).toBeVisible();
    await provide(page);
  },
});

export { expect };
