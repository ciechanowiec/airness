import { saveSweepSession } from '@airness/node/a11y'
import { expect, test } from '@playwright/test'

test('signs in as the visitor the sweep visits the application as', async ({ page }) => {
  await page.goto('/login')
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByRole('heading', { name: 'Home' })).toBeVisible()
  await saveSweepSession(page)
})
