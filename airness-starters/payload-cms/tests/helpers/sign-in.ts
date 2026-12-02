import { expect, type Locator, type Page } from '@playwright/test'

import type { ProviderUser } from './realm-users'

/**
 * Signs a realm user into the admin panel the way a person does: the login page's link leads to the identity
 * provider, its form takes the credentials, and the provider sends the browser back signed in.
 *
 * Navigation is relative, so the page's browser context must carry the `baseURL` the Playwright config declares: the
 * origin is the harness's to decide (`airness.serverUrl`), not this helper's.
 * @param page - the page to sign in on.
 * @param user - the realm user.
 */
export async function signIn(page: Page, user: ProviderUser): Promise<void> {
  await page.goto('/admin/login')
  await page.getByRole('link', { name: 'Sign in' }).click()

  await page.locator('#username').fill(user.username)
  await page.locator('#password').fill(user.credential)
  await page.locator('#kc-login').click()

  await page.waitForURL((url: URL): boolean => url.pathname === '/admin')
  const dashboardArtifact: Locator = page.locator('span[title="Dashboard"]')
  await expect(dashboardArtifact).toBeVisible()
}
