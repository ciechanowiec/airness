import { type BrowserContext, expect, type Locator, type Page, test } from '@playwright/test'
import { demoUser } from '../helpers/realm-users'
import { signIn } from '../helpers/sign-in'

const contextOf = async (
  browser: { newContext: (options: object) => Promise<BrowserContext> },
  baseURL?: string,
): Promise<BrowserContext> => {
  // A context opened by hand does not inherit the config's `baseURL`, so it is threaded through explicitly: every
  // navigation below is relative to the origin the harness declares.
  if (baseURL === undefined) {
    throw new Error('the harness Playwright config must declare a server URL')
  }
  return await browser.newContext({ baseURL })
}

test.describe('Admin Panel', () => {
  // Playwright creates the signed-in page in beforeAll and every test in the block shares it. There is no per-test
  // fixture that can carry a session established once for the whole block.
  // eslint-disable-next-line functional/no-let -- one session shared by the block, set in beforeAll
  let page: Page

  test.beforeAll(async ({ browser }, testInfo) => {
    const context: BrowserContext = await contextOf(browser, testInfo.project.use.baseURL)
    page = await context.newPage()
    await signIn(page, demoUser('admin'))
  })

  test('can navigate to dashboard', async () => {
    await page.goto('/admin')
    await expect(page).toHaveURL(/\/admin$/)
    const dashboardArtifact: Locator = page.locator('span[title="Dashboard"]').first()
    await expect(dashboardArtifact).toBeVisible({ timeout: 30_000 })
  })

  test('can navigate to list view', async () => {
    await page.goto('/admin/collections/users')
    // Payload appends list preferences (?depth=1&limit=10); match the path, not the query string.
    await expect(page).toHaveURL(/\/admin\/collections\/users(\?.*)?$/)
    const listViewArtifact: Locator = page.locator('h1', { hasText: 'Users' }).first()
    await expect(listViewArtifact).toBeVisible({ timeout: 30_000 })
    await expect(page.getByText('admin@example.test').first()).toBeVisible()
  })

  // The run's Mailpit takes the email, so the dashboard says it is on its way.
  test('sends the admin a test email from the dashboard', async () => {
    await page.goto('/admin')
    await page.getByRole('button', { name: 'Send me a test email' }).click()
    await expect(page).toHaveURL(/\/admin\?test-email=sent$/)
    await expect(page.getByText('A test email is on its way to your address.')).toBeVisible({ timeout: 30_000 })
  })

  // The identity provider keeps the account, so its edit view shows it without a field to change.
  test('shows an account read-only', async () => {
    await page.goto('/admin/collections/users')
    // The list links each account by its title column, the name.
    await page.getByRole('link', { name: 'Demo Administrator' }).click()
    await expect(page).toHaveURL(/\/admin\/collections\/users\/\d+/)
    const email: Locator = page.locator('input[name="email"]')
    await expect(email).toBeVisible({ timeout: 30_000 })
    await expect(email).toBeDisabled()
  })
})

test.describe('Signing in and out', () => {
  test('offers no password form, only the way to the identity provider', async ({ page }) => {
    await page.goto('/admin/login')
    await expect(page.getByRole('link', { name: 'Sign in' })).toBeVisible()
    await expect(page.locator('input[type="password"]')).toHaveCount(0)
  })

  test('logs out here and at the provider, so the next visit asks to sign in again', async ({ browser }, testInfo) => {
    const context: BrowserContext = await contextOf(browser, testInfo.project.use.baseURL)
    const page: Page = await context.newPage()
    await signIn(page, demoUser('editor'))

    // The navigation, which holds the log-out control, is collapsed at this width until its toggle opens it.
    await page.getByRole('button', { name: 'Open Menu' }).first().click()
    await page.getByRole('button', { name: 'Log out' }).click()
    await page.waitForURL((url: URL): boolean => url.pathname === '/admin/login')

    await page.goto('/admin')
    await expect(page).toHaveURL(/\/admin\/login/)
    await page.getByRole('link', { name: 'Sign in' }).click()
    await expect(page.locator('#username')).toBeVisible()
  })
})
