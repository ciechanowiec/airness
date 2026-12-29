import { saveSweepSession } from '@airness/node/a11y'
import { test } from '@playwright/test'

test('signs in by the cookie the fixture session reads', async ({ page, baseURL }) => {
  await page.context().addCookies([{ name: 'fixture-api-key', value: 'fixture-reader-api-key', url: baseURL ?? '' }])
  await saveSweepSession(page)
})
