// A lazily loaded picture is the main picture of a page only on the screen the page opened with. The scan of a page in
// place resizes the window, and WebKit goes on naming the largest paint then, so a picture that comes up from below the
// fold must be reported in no engine, and the one a page opens with in every engine.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import type { BrowserFinding } from '#harness/browser/scan/browser-findings'
import { scanPageInPlace } from '#harness/browser/scan/scanner'

const OK: number = 200
const SHAPES: number = 50
// Chromium takes a file of few bytes for its size for a placeholder and never for the largest paint.
const PICTURE: string =
  '<svg xmlns="http://www.w3.org/2000/svg" width="200" height="150">' +
  `${'<path d="M0 0h200v150H0z" fill="teal"/>'.repeat(SHAPES)}</svg>`

// What stands above the picture, and whether the picture is then the one a reader waits for.
const PAGES: Readonly<Record<string, { readonly above: string; readonly isReported: boolean }>> = {
  '/opened': { above: '', isReported: true },
  '/below': { above: '<div style="height: 860px"></div>', isReported: false },
  // Below the fold of a phone, and on the first screen of a tablet only once the window grew.
  '/grown': {
    above: '<style>div { height: 1000px } @media (min-width: 700px) { div { height: 720px } }</style><div></div>',
    isReported: false,
  },
}

const pageOf = (above: string): string =>
  '<!doctype html><html lang="en"><title>Picture</title><style>body { margin: 0 }</style><main><h1>Harbour</h1>' +
  `${above}<img src="/picture.svg" alt="The harbour" loading="lazy" width="200" height="150"></main></html>`

const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  const above: string | undefined = PAGES[request.url ?? '']?.above
  response.writeHead(OK, { 'Content-Type': above === undefined ? 'image/svg+xml' : 'text/html' })
  response.end(above === undefined ? PICTURE : pageOf(above))
})
await new Promise<void>((resolve): void => {
  site.listen(0, '127.0.0.1', resolve)
})
const address: ReturnType<Server['address']> = site.address()
if (address === null || typeof address === 'string') {
  throw new Error('The site did not bind a TCP port')
}
const origin: string = `http://127.0.0.1:${String(address.port)}`
const RULE: string = 'image-lazy'
const server: PinnedServer = await startPinnedServer('main-picture')

const shortfallsOf = async (engine: string): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  try {
    return await Object.entries(PAGES).reduce(
      async (earlier: Promise<readonly string[]>, [route, { isReported }]): Promise<readonly string[]> => {
        const done: readonly string[] = await earlier
        const page: Page = await browser.newPage()
        await page.goto(`${origin}${route}`)
        const found: readonly BrowserFinding[] = await scanPageInPlace(page, false)
        await page.close()
        return found.some(({ rule }: BrowserFinding): boolean => rule === RULE) === isReported
          ? done
          : [...done, `${engine} ${isReported ? 'reports nothing on' : 'reports'} ${route}`]
      },
      Promise.resolve<readonly string[]>([]),
    )
  } finally {
    await browser.close()
  }
}

try {
  const perEngine: readonly (readonly string[])[] = await Promise.all(
    ['chromium', 'firefox', 'webkit'].map(
      async (engine: string): Promise<readonly string[]> => await shortfallsOf(engine),
    ),
  )
  if (perEngine.flat().length > 0) {
    throw new Error(`The main picture is the one a page opens with:\n${perEngine.flat().join('\n')}`)
  }
  console.info('every pinned engine takes the picture a page opens with for its main one, and no other')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
