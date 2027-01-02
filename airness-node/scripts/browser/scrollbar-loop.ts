// What the finding on a page that never comes to rest says of a page that switches between two layouts. Its styled
// scrollbar takes room, the layout a script draws from 768 pixels up overflows the window, and the one it draws below
// fits, so at 768 pixels WebKit, which takes the scrollbar off the width media queries read, switches on every frame.
// Chromium and Firefox keep the one layout, and so does WebKit where the scrollbar always stands or takes no room, or
// where it is the layout below that overflows.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import type { BrowserFinding, FindingPlace } from '#harness/browser/scan/browser-findings'
import { judgeRestingPlace, settleFindings } from '#harness/browser/scan/scanner'

const SIZE: { readonly width: number; readonly height: number } = { width: 768, height: 1024 }
const BAR: string = '::-webkit-scrollbar { width: 12px } ::-webkit-scrollbar-thumb { background: #888888 }'

// A component that draws another tree on each side of the breakpoint, as a responsive hook of a framework does.
const drawing = (wide: number, narrow: number): string =>
  '<script>const wide = matchMedia("(min-width: 768px)"); const main = document.querySelector("main"); ' +
  `const draw = () => { main.style.height = wide.matches ? "${String(wide)}px" : "${String(narrow)}px"; ` +
  'main.innerHTML = wide.matches ? "<p>Wide</p>" : "<p>Narrow</p><p>Menu</p>" }; draw(); ' +
  'wide.addEventListener("change", draw)</script>'

const pageOf = (style: string, script: string): string =>
  `<!doctype html><html lang="en"><title>Page</title><style>body { margin: 0 } ${style}</style><main><p>Text</p></main>` +
  `${script}</html>`

const TALL: number = 2000
const SHORT: number = 400

/** A page, and whether WebKit never brings it to rest. */
interface LoopPage {
  readonly html: string
  readonly isLooping: boolean
}

const PAGES: Readonly<Record<string, LoopPage>> = {
  tallAbove: { html: pageOf(BAR, drawing(TALL, SHORT)), isLooping: true },
  kept: { html: pageOf(`html { overflow-y: scroll } ${BAR}`, drawing(TALL, SHORT)), isLooping: false },
  plain: { html: pageOf('', drawing(TALL, SHORT)), isLooping: false },
  tallBelow: { html: pageOf(BAR, drawing(SHORT, TALL)), isLooping: false },
}

const STATES: RegExp =
  /goes through 2 states: .*a client width of (?:768|756)px and a document height of \d+px; .*a client width of (?:768|756)px/u

const shortfallOf = async (browser: Browser, engine: string, name: string): Promise<readonly string[]> => {
  const { html, isLooping }: LoopPage = PAGES[name] ?? { html: '', isLooping: false }
  const page: Page = await browser.newPage({ viewport: SIZE })
  await page.setContent(html)
  const place: FindingPlace = { location: `/${name}`, state: 'resting', engine, viewport: SIZE }
  const unsettled: readonly BrowserFinding[] = await settleFindings(page, place)
  const { findings }: { readonly findings: readonly BrowserFinding[] } = await judgeRestingPlace(page, place)
  await page.close()
  const told: readonly string[] = [...unsettled, ...findings]
    .filter(({ rule }: BrowserFinding): boolean => rule === 'page-not-stable')
    .map(({ message }: BrowserFinding): string => message)
  const isTold: boolean =
    isLooping && engine === 'webkit'
      ? told.some((message: string): boolean => STATES.test(message) && message.includes('width of a scrollbar'))
      : told.length === 0
  return isTold ? [] : [`${engine} ${name}: ${told.join(' | ') || 'nothing'}`]
}

const server: PinnedServer = await startPinnedServer('scrollbar-loop')
try {
  const perEngine: readonly (readonly (readonly string[])[])[] = await Promise.all(
    ['chromium', 'firefox', 'webkit'].map(async (engine: string): Promise<readonly (readonly string[])[]> => {
      const browser: Browser = await server.connect(engine)
      try {
        return await Promise.all(
          Object.keys(PAGES).map(
            async (name: string): Promise<readonly string[]> => await shortfallOf(browser, engine, name),
          ),
        )
      } finally {
        await browser.close()
      }
    }),
  )
  const shortfalls: readonly string[] = perEngine.flat().flat()
  if (shortfalls.length > 0) {
    throw new Error(`A page that switches layouts must name both:\n${shortfalls.join('\n')}`)
  }
  console.info('a page that switches between two layouts is reported with both of them and their cause')
} finally {
  server.stop()
}
