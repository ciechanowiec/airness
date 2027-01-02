// What the sweep and a specification's own scan say of the same page, in every pinned engine.
//
// The sweep loads a page anew at each size and intercepts its requests, which turns off the image cache of an engine. A
// specification's scan resizes one page in place and intercepts nothing. Both must report the same of a page at rest, and
// what a picture reserves must be what the engine keeps free for it while its file never arrives. Left out is the rule
// on the main picture of a page, which holds for the size the page opened at alone, as `main-picture.ts` proves.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import type { ConsoleMessage } from '@playwright/test'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import { grain, photo } from '#browser/visual-images'
import {
  type BrowserFinding,
  type FindingPlace,
  findingLine,
  type Viewport,
} from '#harness/browser/scan/browser-findings'
import { BASELINE_VIEWPORTS } from '#harness/browser/scan/browser-viewports'
import { scanPageInPlace } from '#harness/browser/scan/page-scan'
import { judgeRestingPlace, settleFindings } from '#harness/browser/scan/scanner'

/** The box of the picture of a page, as the page function below reads it. */
interface PictureBox {
  readonly width: number
  readonly height: number
}

// The one browser call the page function below makes; the lint project compiles without the DOM lib.
declare const document: {
  readonly querySelector: (selector: string) => { readonly getBoundingClientRect: () => PictureBox } | null
}

const OK: number = 200
const NOT_FOUND: number = 404
const NEVER: string = '?never'
const WIDTH: number = 400
const HEIGHT: number = 300
const FILES: Readonly<Record<string, Buffer>> = {
  '/narrow.png': photo(WIDTH, HEIGHT),
  '/wide.png': photo(WIDTH + WIDTH, HEIGHT + HEIGHT),
  '/grain.png': grain(WIDTH, HEIGHT),
}

const CHOICE: string = 'srcset="/narrow.png 400w, /wide.png 800w"'
const SIZED: string = 'width="800" height="600" alt="The harbour"'
const FREE: string = 'style="width: auto; height: auto; max-width: 100%"'

const PAGES: Readonly<Record<string, string>> = {
  '/lazy-slot': `<img loading="lazy" src="/wide.png" ${CHOICE} sizes="(min-width: 500px) 400px, 100vw" ${SIZED} ${FREE}>`,
  '/lazy-full': `<img loading="lazy" src="/wide.png" ${CHOICE} sizes="100vw" ${SIZED} ${FREE}>`,
  '/lazy-below': `<div style="height: 3000px"></div><img loading="lazy" src="/wide.png" ${CHOICE} sizes="100vw" ${SIZED} ${FREE}>`,
  '/eager-free': `<img src="/wide.png" ${SIZED} ${FREE}>`,
  '/reserved': `<img src="/wide.png" ${SIZED} style="max-width: 100%; height: auto">`,
  '/unreserved': '<img src="/narrow.png" alt="The harbour">',
  '/width-only': '<img src="/narrow.png" alt="The harbour" width="320">',
  '/ratio': '<img src="/narrow.png" alt="The harbour" style="width: 320px; aspect-ratio: 4 / 3">',
  '/picture':
    '<picture><source srcset="/narrow.png" media="(min-width: 500px)" width="400" height="300">' +
    `<img src="/wide.png" ${SIZED} ${FREE}></picture>`,
  '/picture-unreserved': '<picture><source srcset="/narrow.png"><img src="/wide.png" alt="The harbour"></picture>',
  '/distorted': '<img src="/narrow.png" alt="The harbour" width="320" height="100">',
  '/upscaled': '<img src="/narrow.png" alt="The harbour" style="width: 600px; height: 450px">',
  '/oversized': '<img src="/wide.png" alt="The harbour" width="80" height="60">',
  '/heavy': '<img src="/grain.png" alt="The harbour" width="400" height="300" style="max-width: 100%; height: auto">',
  '/missing': '<img src="/missing.png" alt="The harbour" width="80" height="60">',
  '/small-text':
    '<p style="font-size: 9px">The harbour opens at seven.</p><img src="/narrow.png" alt="" width="40" height="30">',
}

const pageOf = (body: string): string =>
  '<!doctype html><html lang="en"><title>Harbour</title><style>body { margin: 8px }</style><main><h1>Harbour</h1>' +
  `${body}<p>The quay.</p></main></html>`

// What the placeholder of a picture waits for, which no page may ask the site for.
const PENDING: string = 'airness-pending'
const asked: string[] = []

const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  const address: string = request.url ?? ''
  if (address.includes(PENDING)) {
    // eslint-disable-next-line functional/immutable-data -- what the site was asked is what the last check of this contract reads
    asked.push(address)
  }
  if (!address.includes('.png')) {
    response.writeHead(OK, {
      'Content-Type': 'text/html',
      'Cache-Control': 'no-store',
      'Content-Security-Policy': "img-src 'self'",
    })
    response.end(pageOf(PAGES[address.replace(NEVER, '')] ?? ''))
    return
  }
  if (request.headers.referer?.endsWith(NEVER) === true) {
    return
  }
  const file: Buffer | undefined = FILES[address]
  response.writeHead(file === undefined ? NOT_FOUND : OK, {
    'Content-Type': 'image/png',
    'Cache-Control': 'max-age=3600',
  })
  response.end(file)
})
await new Promise<void>((resolve): void => {
  site.listen(0, '127.0.0.1', resolve)
})
const bound: ReturnType<Server['address']> = site.address()
if (bound === null || typeof bound === 'string') {
  throw new Error('The site did not bind a TCP port')
}
const origin: string = `http://127.0.0.1:${String(bound.port)}`

// The rules allow a picture one pixel, and the page functions round each box for themselves.
const TOLERANCE: number = 2
const OPENED_AT: string = '[image-lazy]'

const pictureInPage = (): PictureBox => {
  const box: PictureBox | undefined = document.querySelector('img')?.getBoundingClientRect()
  return { width: Math.round(box?.width ?? 0), height: Math.round(box?.height ?? 0) }
}

/** What the sweep reports of a route at one size, and the boxes of its picture there. */
interface Visited {
  readonly findings: readonly string[]
  readonly kept: PictureBox
  readonly loaded: PictureBox
}

const isNear = (left: PictureBox, right: PictureBox): boolean =>
  Math.max(Math.abs(left.width - right.width), Math.abs(left.height - right.height)) <= TOLERANCE

// The room a picture is given while its file never arrives.
const keptAt = async (browser: Browser, route: string, viewport: Viewport): Promise<PictureBox> => {
  const page: Page = await browser.newPage({ viewport })
  await page.goto(`${origin}${route}${NEVER}`, { waitUntil: 'domcontentloaded' })
  const kept: PictureBox = await page.evaluate(pictureInPage)
  await page.close()
  return kept
}

const linesOf = (findings: readonly BrowserFinding[]): readonly string[] =>
  findings
    .map((finding: BrowserFinding): string => findingLine(finding))
    .filter((line: string): boolean => !line.startsWith(OPENED_AT))

const sweptAt = async (browser: Browser, engine: string, route: string, viewport: Viewport): Promise<Visited> => {
  const page: Page = await browser.newPage({ viewport })
  await page.route(
    (url: URL): boolean => url.origin !== origin,
    async (request): Promise<void> => {
      await request.abort()
    },
  )
  await page.goto(`${origin}${route}`)
  const place: FindingPlace = { location: route, state: 'resting', engine, viewport }
  const unsettled: readonly BrowserFinding[] = await settleFindings(page, place)
  const { findings }: { readonly findings: readonly BrowserFinding[] } = await judgeRestingPlace(page, place)
  const loaded: PictureBox = await page.evaluate(pictureInPage)
  await page.close()
  return { findings: linesOf([...unsettled, ...findings]), kept: await keptAt(browser, route, viewport), loaded }
}

// Whether `media-space` says of a picture what the engine does: nothing where it fills the room kept for it, and
// otherwise the room.
const isSpaceTrue = ({ findings, kept, loaded }: Visited): boolean => {
  const told: readonly PictureBox[] = findings.flatMap((line: string): readonly PictureBox[] => {
    const [width, height]: readonly string[] =
      /^\[media-space\].* reserves (\d+x\d+)px/u.exec(line)?.[1]?.split('x') ?? []
    return width === undefined ? [] : [{ width: Number(width), height: Number(height) }]
  })
  return isNear(kept, loaded)
    ? told.length === 0
    : told.length === 1 && told.every((box: PictureBox): boolean => isNear(box, kept))
}

/** What a scan in place reports of a route, and what the page's own policy refused while it ran. */
interface InPlace {
  readonly findings: readonly string[]
  readonly refused: readonly string[]
}

// The policy of the page allows pictures of its own origin alone, and the console names what it refused.
const scannedInPlace = async (browser: Browser, route: string): Promise<InPlace> => {
  const page: Page = await browser.newPage()
  await page.goto(`${origin}${route}`)
  const findings: readonly string[] = linesOf(await scanPageInPlace(page, false))
  const logged: readonly ConsoleMessage[] = await page.consoleMessages()
  const messages: readonly string[] = logged.map((message: ConsoleMessage): string => message.text())
  await page.close()
  return { findings, refused: messages.filter((text: string): boolean => text.includes('Content Security Policy')) }
}

const shortfallsOf = async (browser: Browser, engine: string, route: string): Promise<readonly string[]> => {
  const [scan, ...visits]: readonly [InPlace, ...Visited[]] = await Promise.all([
    scannedInPlace(browser, route),
    ...BASELINE_VIEWPORTS.map(
      async (viewport: Viewport): Promise<Visited> => await sweptAt(browser, engine, route, viewport),
    ),
  ])
  const scanned: readonly string[] = scan.findings
  const swept: readonly string[] = visits.flatMap(({ findings }: Visited): readonly string[] => findings)
  return [
    ...scan.refused.map((text: string): string => `${engine} ${route} is measured against its own policy: ${text}`),
    ...scanned
      .filter((line: string): boolean => !swept.includes(line))
      .map((line: string): string => `only in place: ${line}`),
    ...swept
      .filter((line: string): boolean => !scanned.includes(line))
      .map((line: string): string => `only swept: ${line}`),
    ...visits
      .filter((visited: Visited): boolean => !isSpaceTrue(visited))
      .map(
        ({ findings, kept, loaded }: Visited): string =>
          `${engine} ${route} keeps ${JSON.stringify(kept)} for ${JSON.stringify(loaded)}, but is told: ${findings.join(',')}`,
      ),
  ]
}

const server: PinnedServer = await startPinnedServer('scan-parity')
try {
  const perEngine: readonly (readonly string[])[] = await Promise.all(
    ['chromium', 'firefox', 'webkit'].map(async (engine: string): Promise<readonly string[]> => {
      const browser: Browser = await server.connect(engine)
      try {
        return await Object.keys(PAGES).reduce(
          async (earlier: Promise<readonly string[]>, route: string): Promise<readonly string[]> => [
            ...(await earlier),
            ...(await shortfallsOf(browser, engine, route)),
          ],
          Promise.resolve<readonly string[]>([]),
        )
      } finally {
        await browser.close()
      }
    }),
  )
  if (asked.length > 0) {
    throw new Error(`The measurement asked the site for ${asked.join(', ')}`)
  }
  if (perEngine.flat().length > 0) {
    throw new Error(`The sweep and a scan in place must agree on a page at rest:\n${perEngine.flat().join('\n')}`)
  }
  console.info('every pinned engine is told the same of a page by the sweep and by a scan in place')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
