import { saveSweepSession } from '@airness/node/a11y'
import { expect, test } from '@playwright/test'
import { CREDENTIAL, MEMBER, signIn } from './helpers/sign-in'

// The browser sweep asks every page the administrator opened again as the account that may do least, and expects it
// refused unless package.json names it among the pages every signed-in person opens. Every account of the starter
// holds one of its two roles, since the identity provider must grant one, so that account holds the user role and
// keeps no task of its own: what it may open is what every signed-in person may.
test('signs in as the account the sweep expects every guarded page to refuse', async ({ page }) => {
  await signIn(page, MEMBER, CREDENTIAL)
  await expect(page.locator('form[action="/logout"]')).toBeVisible()
  await saveSweepSession(page)
})
