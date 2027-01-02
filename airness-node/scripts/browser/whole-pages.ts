// What the sweep sees of a page that holds more than it would fit: more requests than Playwright keeps of a page, and more
// Tab stops than a count of its links, buttons and fields tells. Every failed request is reported, every walk crosses a
// page a reader can cross, and a page no reader can cross with the keyboard fails.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import { collectRequests } from '#harness/browser/page-requests'
import type { BrowserFinding, FindingPlace } from '#harness/browser/scan/browser-findings'
import { healthFindings } from '#harness/browser/scan/scanner'
import { settleForScan } from '#harness/browser/settle'
import { keyboardWalks } from '#harness/browser/sweep/interaction/sweep-interaction'

const OK: number = 200
const NOT_FOUND: number = 404
const PICTURES: number = 250
const PARTS: number = 30
const FRAMED: number = 130

const repeated = (count: number, part: (index: number) => string): string =>
  Array.from({ length: count }, (_: unknown, index: number): string => part(index)).join('')

const SCROLLED: string = repeated(
  PARTS,
  (index: number): string =>
    `<div style="width: 200px; overflow-x: auto"><p style="width: 400px">Table ${String(index)}</p></div>`,
)
const BUTTONS: string = repeated(FRAMED, (index: number): string => `<button>${String(index)}</button>`)
const FRAME: string = `<iframe title="Form" srcdoc="${BUTTONS}"></iframe>`
const LINKS: string = repeated(PARTS, (index: number): string => `<a href="/${String(index)}">Link</a>`)

const ENDS: readonly [string, string] = ['<a href="/first">First</a>', '<a href="/last">Last</a>']
const between = (body: string): string => `${ENDS[0]}${body}${ENDS[1]}`

/** A page walked with the keyboard, and what the walk must say of it. */
interface WalkedPage {
  readonly body: string
  readonly gap?: string
}

const WALKED: Readonly<Record<string, WalkedPage>> = {
  '/scrolled': { body: between(SCROLLED) },
  '/framed': { body: between(FRAME) },
  '/player': { body: between('<audio controls></audio><video controls></video>') },
  '/edited': { body: between(repeated(PARTS, (): string => '<p contenteditable="true">Note</p>')) },
  // Each stop puts another link before the first one, so every control takes the position of the one before it.
  '/inserting': {
    body:
      `<main>${between(LINKS)}</main><script>` +
      "document.addEventListener('focusin', () => { const a = document.createElement('a'); a.textContent = 'New'; " +
      "document.querySelector('main').prepend(a) })</script>",
  },
  // A list that takes away the rows a reader has left behind, as a virtual one does, and draws new ones in their place.
  '/virtual': {
    body:
      `<ul></ul>${ENDS[1]}<script>const list = document.querySelector("ul"); let top = 0; const draw = () => { ` +
      'while (list.children.length > 12) { list.firstChild.remove() } while (list.children.length < 12 && top < 60) { ' +
      'const row = document.createElement("li"); row.innerHTML = "<a href=/" + top + ">Row " + top + "</a>"; top += 1; ' +
      'list.append(row) } }; draw(); list.addEventListener("focusin", (event) => { const row = ' +
      'event.target.closest("li"); while (list.children.length > 6 && list.children[5] !== row && ' +
      'row.compareDocumentPosition(list.children[5]) & 2) { list.firstChild.remove() } draw() })</script>',
  },
  // A component that holds a control, what the page puts into it, and another control.
  '/component': {
    body: between(
      '<my-shell><a href="/inner">Inner</a></my-shell><script>customElements.define("my-shell", class extends ' +
        'HTMLElement { constructor() { super(); this.attachShadow({ mode: "open" }).innerHTML = ' +
        '"<button>Menu</button><slot></slot><button>Help</button>" } })</script>',
    ),
  },
  // A control the page draws anew once focus leaves it.
  '/redrawn': {
    body: between(
      '<p><button>Save</button></p><script>document.querySelector("p").addEventListener("focusout", (event) => { ' +
        'event.currentTarget.innerHTML = "<button>Save</button>" })</script>',
    ),
  },
  '/trapped': {
    body: between(
      '<button id="one">One</button><button id="two">Two</button><script>const two = document.getElementById("two"); ' +
        'two.addEventListener("keydown", (event) => { if (event.key === "Tab") { event.preventDefault(); ' +
        'document.getElementById("one").focus() } })</script>',
    ),
    gap: 'focus comes back to button#one "One", a stop on the way',
  },
  '/holding': {
    body: between(
      '<textarea aria-label="Code"></textarea><script>document.querySelector("textarea").addEventListener("keydown", ' +
        '(event) => { if (event.key === "Tab") { event.preventDefault() } })</script>',
    ),
    gap: 'focus stays inside textarea',
  },
}

const CROWDED: string = repeated(
  PICTURES,
  (index: number): string => `<img alt="" width="4" height="4" src="/${index === 0 ? 'missing' : String(index)}.svg">`,
)

const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  const address: string = request.url ?? ''
  const isPicture: boolean = address.endsWith('.svg')
  response.writeHead(address === '/missing.svg' ? NOT_FOUND : OK, {
    'Content-Type': isPicture ? 'image/svg+xml' : 'text/html',
  })
  response.end(
    isPicture
      ? '<svg xmlns="http://www.w3.org/2000/svg" width="4" height="4"/>'
      : `<!doctype html><html lang="en"><title>Page</title><h1>Page</h1>${WALKED[address]?.body ?? CROWDED}</html>`,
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
const server: PinnedServer = await startPinnedServer('whole-pages')

const placeAt = (location: string): FindingPlace => ({
  location,
  state: 'normal motion',
  engine: 'chromium',
  viewport: { width: 1280, height: 720 },
})

const walkShortfall = async (browser: Browser, route: string, { gap }: WalkedPage): Promise<readonly string[]> => {
  const page: Page = await browser.newPage()
  await page.goto(`${origin}${route}`)
  await settleForScan(page)
  const { findings }: { readonly findings: readonly BrowserFinding[] } = await keyboardWalks(page, placeAt(route), 0)
  await page.close()
  const gaps: readonly string[] = findings
    .filter(({ rule }: BrowserFinding): boolean => rule === 'keyboard-walk')
    .map(({ message }: BrowserFinding): string => message)
  const isTold: boolean = gap === undefined ? gaps.length === 0 : gaps.length === 1 && gaps.join('').includes(gap)
  return isTold ? [] : [`${route} should be walked until ${gap ?? 'its end'}, but: ${gaps.join(',')}`]
}

const requestShortfall = async (browser: Browser, engine: string): Promise<readonly string[]> => {
  const page: Page = await browser.newPage()
  collectRequests(page)
  await page.goto(`${origin}/crowded`)
  const findings: readonly BrowserFinding[] = await healthFindings(page, { ...placeAt('/crowded'), engine }, [origin])
  await page.close()
  return findings.some(({ message }: BrowserFinding): boolean => message.includes('/missing.svg answered 404'))
    ? []
    : [`${engine} loses the first of ${String(PICTURES)} requests, which failed`]
}

const inEngine = async (engine: string): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  try {
    const shortfalls: readonly (readonly string[])[] = await Promise.all([
      requestShortfall(browser, engine),
      ...(engine === 'chromium' ? Object.entries(WALKED) : []).map(
        async ([route, walked]: readonly [string, WalkedPage]): Promise<readonly string[]> =>
          await walkShortfall(browser, route, walked),
      ),
    ])
    return shortfalls.flat()
  } finally {
    await browser.close()
  }
}

try {
  const perEngine: readonly (readonly string[])[] = await Promise.all(
    ['chromium', 'firefox', 'webkit'].map(async (engine: string): Promise<readonly string[]> => await inEngine(engine)),
  )
  if (perEngine.flat().length > 0) {
    throw new Error(`A page must be judged whole:\n${perEngine.flat().join('\n')}`)
  }
  console.info('every request of a page is read, and every page a reader can cross is walked whole')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
