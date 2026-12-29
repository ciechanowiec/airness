import { saveSweepSession } from '@airness/node/a11y'
import { expect, test } from '@playwright/test'

test('signs in by the cookie the fixture session reads', async ({ page, baseURL }) => {
  await page.context().addCookies([{ name: 'fixture-api-key', value: 'fixture-browser-api-key', url: baseURL ?? '' }])
  await page.goto('/account')
  await expect(page.getByRole('heading', { name: 'Your account' })).toBeVisible()
  await saveSweepSession(page)
})
