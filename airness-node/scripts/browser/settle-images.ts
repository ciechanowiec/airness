// The settle waits for the picture a wider window asks for, in every pinned engine. A picture with a `srcset` that is
// drawn wider picks a larger file, and an engine may ask for it only after the page was laid out again, while the
// smaller one is still shown and decodes at once. Settled, the picture must be loaded, and be the larger file in the
// engines that pick again when the window grows, which WebKit does not.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import { settleForScan } from '#harness/browser/settle'

// The one browser call the page function below makes; the lint project compiles without the DOM lib.
declare const document: {
  readonly images: ArrayLike<{ readonly complete: boolean; readonly currentSrc: string }>
}

const pictureInPage = (): string =>
  Array.from(
    document.images,
    (image: { readonly complete: boolean; readonly currentSrc: string }): string =>
      `${image.currentSrc.replace(/^.*\//u, '')} ${image.complete ? 'loaded' : 'loading'}`,
  ).join(', ')

const OK: number = 200
const LARGER_DELAY_MS: number = 1000
const LARGER: string = '/larger.svg'
const EXPECTED: Readonly<Record<string, string>> = {
  chromium: 'larger.svg loaded',
  firefox: 'larger.svg loaded',
  webkit: 'smaller.svg loaded',
}

const PAGE: string =
  '<!doctype html><html lang="en"><title>Picture</title><main>' +
  '<img alt="A square" srcset="/smaller.svg 390w, /larger.svg 1280w" sizes="100vw" style="width: 100%"></main></html>'
const PICTURE: string =
  '<svg xmlns="http://www.w3.org/2000/svg" width="1280" height="720"><rect width="9" height="9"/></svg>'

const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  const isPage: boolean = request.url === '/'
  setTimeout(
    (): void => {
      response.writeHead(OK, { 'Content-Type': isPage ? 'text/html' : 'image/svg+xml' })
      response.end(isPage ? PAGE : PICTURE)
    },
    request.url === LARGER ? LARGER_DELAY_MS : 0,
  )
})
await new Promise<void>((resolve): void => {
  site.listen(0, '127.0.0.1', resolve)
})
const address: ReturnType<Server['address']> = site.address()
if (address === null || typeof address === 'string') {
  throw new Error('The site did not bind a TCP port')
}
const origin: string = `http://127.0.0.1:${String(address.port)}/`
const HEIGHT: number = 844
const NARROW: number = 390
const WIDE: number = 1280
const server: PinnedServer = await startPinnedServer('settle-images')

const shortfallOf = async (engine: string): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  try {
    const page: Page = await browser.newPage({ viewport: { width: NARROW, height: HEIGHT } })
    await page.goto(origin)
    await settleForScan(page)
    await page.setViewportSize({ width: WIDE, height: HEIGHT })
    const outcome: string = await settleForScan(page)
    const picture: string = await page.evaluate(pictureInPage)
    return outcome === 'settled' && picture === EXPECTED[engine] ? [] : [`${engine} settled ${outcome} with ${picture}`]
  } finally {
    await browser.close()
  }
}

try {
  const perEngine: readonly (readonly string[])[] = await Promise.all(
    Object.keys(EXPECTED).map(async (engine: string): Promise<readonly string[]> => await shortfallOf(engine)),
  )
  const shortfalls: readonly string[] = perEngine.flat()
  if (shortfalls.length > 0) {
    throw new Error(`The settle must wait for the picture a wider window asks for: ${shortfalls.join('; ')}`)
  }
  console.info('every pinned engine settles with the picture of its width loaded')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
