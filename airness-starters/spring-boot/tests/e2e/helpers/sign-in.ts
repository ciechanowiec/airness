import { expect, type Page } from '@playwright/test'

/** The password of every user of the realm, which the test wrapper chooses for the run. */
export const CREDENTIAL: string = process.env['DEMO_USER_PASSWORD'] ?? ''

/** The administrator of the realm, who reaches every page an account can reach. */
export const ADMINISTRATOR: string = 'administrator@example.test'

/** A user of the realm without the administrator's role, who keeps tasks of their own. */
export const READER: string = 'tomasz.nowak@example.test'

/**
 * A user of the realm who holds the role that may do least and keeps no task, so every page beyond the ones each
 * signed-in person opens refuses them.
 */
export const MEMBER: string = 'member@example.test'

/**
 * Sign in the way a person does: the sign-in page's link leads to the identity provider, its form takes the
 * credentials, and the provider sends the browser back signed in. Wait until the page offers to sign out.
 * @param page the page to sign in on.
 * @param email the address of the realm user.
 * @param secret the realm user's password.
 */
export const signIn = async (page: Page, email: string, secret: string): Promise<void> => {
  await page.goto('/login')
  await page.locator('#sign-in').click()
  await page.locator('#username').fill(email)
  await page.locator('#password').fill(secret)
  await page.locator('#kc-login').click()
  await expect(page.locator('form[action="/logout"]')).toBeVisible()
}
