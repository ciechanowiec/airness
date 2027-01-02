// What the scan of a page in place says beyond the baseline: of text over a picture on a narrower phone than the one the
// page is judged at, and of the `sizes` of a picture on a wider desktop. Each page passes at every baseline size.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import type { BrowserContext } from '@playwright/test'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import { photo } from '#browser/visual-images'
import { type BrowserFinding, findingLine } from '#harness/browser/scan/browser-findings'
import { scanPageInPlace } from '#harness/browser/scan/page-scan'

const OK: number = 200
const WIDTH: number = 1600
const HEIGHT: number = 1200
const MIDDLE_WIDTH: number = 800
const MIDDLE_HEIGHT: number = 600
const FILES: Readonly<Record<string, Buffer>> = {
  '/middle.png': photo(MIDDLE_WIDTH, MIDDLE_HEIGHT),
  '/wide.png': photo(WIDTH, HEIGHT),
}

// The heading keeps to the right edge of the window and the picture to the left one, so its first letter reaches the
// pale stripe of the picture only below 390 pixels.
const harbour = (picture: string): string =>
  `<div style="padding: 24px 40px; background: #0f172a ${picture} 0 0 / 390px 100% no-repeat">` +
  '<h1 style="width: 200px; margin: 0 0 0 auto; color: #ffffff; text-wrap: balance">Harbour lights</h1></div>'

// The picture is as wide as the window until its container stops it at 1280 pixels.
const capped = (sizes: string): string =>
  '<h1>Harbour</h1><div style="max-width: 1280px; margin: 0 auto"><img src="/wide.png" alt="The harbour" ' +
  `srcset="/middle.png 800w, /wide.png 1600w" sizes="${sizes}" width="1600" height="1200" ` +
  'style="display: block; width: 100%; height: auto"></div>'

const PAGES: Readonly<Record<string, string>> = {
  '/striped': harbour('linear-gradient(90deg, #0f172a 105px, #e2e8f0 105px, #e2e8f0 145px, #0f172a 145px)'),
  '/even': harbour('linear-gradient(90deg, #0f172a, #1e293b)'),
  '/stale-sizes': capped('100vw'),
  '/capped-sizes': capped('(min-width: 1280px) 1280px, 100vw'),
}

const EXPECTED: Readonly<Record<string, readonly string[]>> = {
  '/striped': ['[text-contrast] /striped @360x800 (chromium, resting): h1'],
  '/even': [],
  '/stale-sizes': [
    '[image-sizes] /stale-sizes @1920x1080 (chromium, resting): image sizes gives a 1920px slot to an image drawn 1280px',
  ],
  '/capped-sizes': [],
}

const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  const address: string = request.url ?? ''
  const file: Buffer | undefined = FILES[address]
  response.writeHead(OK, { 'Content-Type': file === undefined ? 'text/html' : 'image/png' })
  response.end(
    file ??
      '<!doctype html><html lang="en"><head><title>Harbour</title>' +
        '<meta name="viewport" content="width=device-width"><style>body { margin: 0 }</style></head>' +
        `<body><main>${PAGES[address] ?? ''}</main></body></html>`,
  )
})
await new Promise<void>((resolve): void => {
  site.listen(0, '127.0.0.1', resolve)
})
const bound: ReturnType<Server['address']> = site.address()
if (bound === null || typeof bound === 'string') {
  throw new Error('The site did not bind a TCP port')
}
const origin: string = `http://127.0.0.1:${String(bound.port)}`
const server: PinnedServer = await startPinnedServer('outer-widths')

const shortfallOf = async (browser: Browser, route: string): Promise<readonly string[]> => {
  // axe opens a page of its own beside the page, which only a context made for it allows.
  const context: BrowserContext = await browser.newContext()
  const page: Page = await context.newPage()
  await page.goto(`${origin}${route}`)
  const reported: readonly BrowserFinding[] = await scanPageInPlace(page, true)
  const found: readonly string[] = reported.map((finding: BrowserFinding): string => findingLine(finding))
  await context.close()
  const expected: readonly string[] = EXPECTED[route] ?? []
  const isAsExpected: boolean =
    found.length === expected.length &&
    expected.every((line: string): boolean => found.some((other: string): boolean => other.startsWith(line)))
  return isAsExpected ? [] : [`${route} is reported as:`, ...found]
}

try {
  const browser: Browser = await server.connect('chromium')
  const shortfalls: readonly (readonly string[])[] = await Promise.all(
    Object.keys(PAGES).map(async (route: string): Promise<readonly string[]> => await shortfallOf(browser, route)),
  )
  await browser.close()
  if (shortfalls.flat().length > 0) {
    throw new Error(`A page must be judged beyond the baseline sizes:\n${shortfalls.flat().join('\n')}`)
  }
  console.info('text over a picture is judged on a narrower phone, and the sizes of a picture on a wider desktop')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
