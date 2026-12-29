import { saveSweepSession } from '@airness/node/a11y'
import { test } from '@playwright/test'

test('signs nobody in, by a key no account holds', async ({ page }) => {
  await saveSweepSession(page, { authorization: 'users API-Key a-key-no-account-holds' })
})
