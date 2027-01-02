// What the rules on pictures say of a page scanned in place, whose window is resized from one size to the next.
//
// A lazily loaded picture is the main picture of a page only on the screen the page opened with. The scan of a page in
// place resizes the window, and WebKit goes on naming the largest paint then, so a picture that comes up from below the
// fold must be reported in no engine, and the one a page opens with in every engine. A picture with a `srcset` is judged
// by the file it is given at each size, which WebKit chooses anew only when it is asked to.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import { photo } from '#browser/visual-images'
import type { BrowserFinding } from '#harness/browser/scan/browser-findings'
import { scanPageInPlace } from '#harness/browser/scan/page-scan'

const OK: number = 200
const SHAPES: number = 50
// Chromium takes a file of few bytes for its size for a placeholder and never for the largest paint.
const PICTURE: string =
  '<svg xmlns="http://www.w3.org/2000/svg" width="200" height="150">' +
  `${'<path d="M0 0h200v150H0z" fill="teal"/>'.repeat(SHAPES)}</svg>`

const WIDTH: number = 640
const HEIGHT: number = 360
const NARROW: Buffer = photo(WIDTH, HEIGHT)
const WIDE: Buffer = photo(WIDTH + WIDTH, HEIGHT + HEIGHT)
const FILES: Readonly<Record<string, readonly [string, Buffer | string]>> = {
  '/picture.svg': ['image/svg+xml', PICTURE],
  '/narrow.png': ['image/png', NARROW],
  '/wide.png': ['image/png', WIDE],
}

const LAZY: string = '<img src="/picture.svg" alt="The harbour" loading="lazy" width="200" height="150">'

/** A page, the rule its picture is judged by, and whether that reports it. */
interface PicturePage {
  readonly body: string
  readonly rule: string
  readonly isReported: boolean
}

const PAGES: Readonly<Record<string, PicturePage>> = {
  '/opened': { body: LAZY, rule: 'image-lazy', isReported: true },
  '/below': { body: `<div style="height: 860px"></div>${LAZY}`, rule: 'image-lazy', isReported: false },
  // Below the fold of a phone, and on the first screen of a tablet only once the window grew.
  '/grown': {
    body: `<style>div { height: 1000px } @media (min-width: 700px) { div { height: 720px } }</style><div></div>${LAZY}`,
    rule: 'image-lazy',
    isReported: false,
  },
  // Drawn wider on a tablet than on the desktop the page opens on.
  '/chosen': {
    body:
      '<style>img { width: min(100%, 720px); height: auto } @media (min-width: 1000px) { img { width: 600px } }' +
      '</style><img src="/wide.png" srcset="/narrow.png 640w, /wide.png 1280w" alt="The harbour" width="1280" ' +
      'height="720" sizes="(min-width: 1000px) 600px, min(100vw, 720px)">',
    rule: 'image-upscaled',
    isReported: false,
  },
}

const pageOf = (body: string): string =>
  '<!doctype html><html lang="en"><title>Picture</title><style>body { margin: 0 }</style><main><h1>Harbour</h1>' +
  `${body}</main></html>`

const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  const [type, content]: readonly [string, Buffer | string] = FILES[request.url ?? ''] ?? [
    'text/html',
    pageOf(PAGES[request.url ?? '']?.body ?? ''),
  ]
  response.writeHead(OK, { 'Content-Type': type })
  response.end(content)
})
await new Promise<void>((resolve): void => {
  site.listen(0, '127.0.0.1', resolve)
})
const address: ReturnType<Server['address']> = site.address()
if (address === null || typeof address === 'string') {
  throw new Error('The site did not bind a TCP port')
}
const origin: string = `http://127.0.0.1:${String(address.port)}`
const server: PinnedServer = await startPinnedServer('main-picture')

const shortfallsOf = async (engine: string): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  try {
    return await Object.entries(PAGES).reduce(
      async (
        earlier: Promise<readonly string[]>,
        [route, { rule: judged, isReported }],
      ): Promise<readonly string[]> => {
        const done: readonly string[] = await earlier
        const page: Page = await browser.newPage()
        await page.goto(`${origin}${route}`)
        const found: readonly BrowserFinding[] = await scanPageInPlace(page, false)
        await page.close()
        return found.some(({ rule }: BrowserFinding): boolean => rule === judged) === isReported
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
    throw new Error(`A picture is judged as the page opens with it:\n${perEngine.flat().join('\n')}`)
  }
  console.info('every pinned engine judges the pictures a page opens with, and no other')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
