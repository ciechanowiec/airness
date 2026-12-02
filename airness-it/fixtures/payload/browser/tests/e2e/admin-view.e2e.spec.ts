import { expect, test } from '@playwright/test'
import { expectSweptPage } from '@airness/node/a11y'

test('scans a real custom admin view and reports defects only in its own content', async ({ page, baseURL }) => {
  // Native login is off, so the seeded account signs in by its API key, in a cookie the sweep carries into every
  // context it opens.
  await page.context().addCookies([{ name: 'fixture-api-key', value: 'fixture-browser-api-key', url: baseURL ?? '' }])
  await page.goto('/admin/proof')
  await expect(page.getByRole('heading', { name: 'Owned view' })).toBeVisible()
  await page.addStyleTag({ content: '.app-header { font-size: 5px !important; }' })
  await expectSweptPage(page)
  await page.addStyleTag({ content: '#owned-copy { font-size: 5px !important; }' })
  await expect(expectSweptPage(page)).rejects.toThrow('small-text')
})
