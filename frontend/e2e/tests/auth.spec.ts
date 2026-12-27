
import { expect, injectAuthSession, test } from '../fixtures/authFixture';
import { DashboardPage } from '../pages/DashboardPage';
import { LoginPage } from '../pages/LoginPage';
import {
  API_BASE_URL,
  createMappingViaApi,
  registerAndLoginTenant,
} from '../utils/apiHelper';

test.describe('Authentication & Tenant Isolation @regression', () => {
  test('A1: successful login redirects to dashboard', async ({ page }) => {
    const session = await registerAndLoginTenant('auth_ok');
    const loginPage = new LoginPage(page);
    await loginPage.goto();
    await loginPage.login(String(session.tenantId), session.email, session.password);

    await expect(page).toHaveURL('/');
    await expect(
      page.getByRole('heading', { name: 'Import Overview' })
    ).toBeVisible();
  });

  test('A2: invalid password shows error message', async ({ page }) => {
    const session = await registerAndLoginTenant('auth_badpw');
    const loginPage = new LoginPage(page);
    await loginPage.goto();
    await loginPage.login(String(session.tenantId), session.email, 'WrongPassword123!');

    await expect(page.getByText('Invalid email or password')).toBeVisible();
    await expect(page).toHaveURL(/\/login/);
  });

  test('A3: invalid email shows validation or auth error', async ({ page }) => {
    const loginPage = new LoginPage(page);
    await loginPage.goto();
    await loginPage.login('1', 'nonexistent_user_999@example.com', 'SomePassword123!');

    await expect(page.getByText('Invalid email or password')).toBeVisible();
  });

  test('A4: missing credentials prevents login', async ({ page }) => {
    const loginPage = new LoginPage(page);
    await loginPage.goto();
    await loginPage.submit();

    await expect(page).toHaveURL(/\/login/);
  });

  test('A5: accessing protected pages without auth redirects to /login @security', async ({
    page,
  }) => {
    for (const route of ['/', '/imports', '/imports/new', '/mappings', '/settings']) {
      await page.goto(route);
      await expect(page).toHaveURL(/\/login/);
    }
  });

  test('A6: logout clears session and blocks protected routes', async ({
    authenticatedPage,
  }) => {
    const dashboard = new DashboardPage(authenticatedPage);
    await dashboard.logout();

    const stored = await authenticatedPage.evaluate(() =>
      window.localStorage.getItem('importflow_auth_session')
    );
    expect(stored).toBeNull();

    await authenticatedPage.goto('/imports');
    await expect(authenticatedPage).toHaveURL(/\/login/);
  });

  test('A7: page refresh while authenticated preserves session', async ({
    authenticatedPage,
  }) => {
    await authenticatedPage.goto('/mappings');
    await expect(
      authenticatedPage.getByRole('heading', {
        name: 'Field Mappings',
        exact: true,
      })
    ).toBeVisible();

    await authenticatedPage.reload();
    await expect(
      authenticatedPage.getByRole('heading', {
        name: 'Field Mappings',
        exact: true,
      })
    ).toBeVisible();
  });

  test('A8: expired or invalid JWT redirects to login @security', async ({
    page,
  }) => {
    // Expired JWT (exp = 1000)
    const header = Buffer.from(JSON.stringify({ alg: 'HS256', typ: 'JWT' })).toString('base64url');
    const payload = Buffer.from(
      JSON.stringify({ userId: 1, tenantId: 1, exp: 1000 })
    ).toString('base64url');
    const expiredJwt = `${header}.${payload}.invalidsig`;

    await page.addInitScript((token) => {
      window.localStorage.setItem(
        'importflow_auth_session',
        JSON.stringify({
          accessToken: token,
          user: { userId: 1, tenantId: 1, name: 'Expired', email: 'e@x.com', role: 'USER' },
        })
      );
    }, expiredJwt);

    await page.goto('/imports');
    await expect(page).toHaveURL(/\/login/);
  });

  test('A9: tenant isolation prevents reading another tenant mappings or jobs @security', async ({
    page,
  }) => {
    const tenantA = await registerAndLoginTenant('iso_a');
    const tenantB = await registerAndLoginTenant('iso_b');

    const mapA = await createMappingViaApi(tenantA.accessToken, 'Tenant A Secret Mapping');

    // Direct API check: Tenant B cannot read Tenant A mapping
    const res = await fetch(`${API_BASE_URL}/api/mappings/${mapA.id}`, {
      headers: { Authorization: `Bearer ${tenantB.accessToken}` },
    });
    expect(res.status).toBe(404);

    // UI check: Tenant B does not see Tenant A mapping
    await injectAuthSession(page, tenantB);
    await page.goto('/mappings');
    await expect(
      page.getByRole('heading', {
        name: 'Field Mappings',
        exact: true,
      })
    ).toBeVisible();
    await expect(page.getByText('Tenant A Secret Mapping')).toHaveCount(0);
  });
});
