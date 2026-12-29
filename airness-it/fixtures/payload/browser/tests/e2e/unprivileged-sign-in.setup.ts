import { saveSweepSession } from '@airness/node/a11y'
import { test } from '@playwright/test'

// Payload's own API-key strategy reads the key from the Authorization header alone, so the page holds no cookie.
test('signs in by the Authorization header', async ({ page }) => {
  await saveSweepSession(page, { authorization: 'users API-Key fixture-reader-api-key' })
})
