// The fragments a page requested as htmx does are read from its requests in every pinned engine, though the element
// that named each has left the page. The page asks as htmx asks, by a GET carrying `HX-Request`, and swaps what comes
// back over the element that asked.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import { loadedFragments, requestedFragments } from '#harness/browser/scan/a11y'
import type { FragmentVerdict } from '#harness/browser/scan/htmx-fragments'

const OK: number = 200
const FOUND: number = 302
const REFUSED: number = 403
const FAILED: number = 500

// A route of the server: its status, and where a redirect leads.
const ANSWERS: Readonly<Record<string, readonly [number, string?]>> = {
  '/notes?page=1': [OK],
  '/named': [OK],
  '/guarded': [FOUND, '/sign-in'],
  '/sign-in': [OK],
  '/refused': [REFUSED],
  '/broken': [FAILED],
  '/boosted': [OK],
  '/plain': [OK],
  '/posted': [OK],
}

const ASK: string = `
const ask = (url, headers, method = 'GET') => fetch(url, { method, headers }).then((answer) => answer.text())
const part = document.querySelector('#part')
ask(part.getAttribute('hx-get'), { 'HX-Request': 'true' }).then((text) => { part.outerHTML = text })
const asked = [
  ask('/guarded', { 'HX-Request': 'true' }), ask('/refused', { 'HX-Request': 'true' }),
  ask('/broken', { 'HX-Request': 'true' }), ask('/boosted', { 'HX-Request': 'true', 'HX-Boosted': 'true' }),
  ask('/plain', {}), ask('/posted', { 'HX-Request': 'true' }, 'POST'),
]
const left = new AbortController()
fetch('/slow', { headers: { 'HX-Request': 'true' }, signal: left.signal }).catch(() => undefined)
setTimeout(() => left.abort(), 50)
Promise.all(asked).then(() => { document.body.dataset.asked = 'yes' })
`
const PAGE: string =
  '<!doctype html><html lang="en"><title>Parts</title><main><div id="part" hx-get="/notes?page=1">Loading</div>' +
  `<div hx-get="/named">Named</div></main><script>${ASK}</script></html>`

const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  const url: string = request.url ?? ''
  if (url === '/slow') {
    return
  }
  const [status, location]: readonly [number, string?] = ANSWERS[url] ?? [OK]
  response.writeHead(status, { 'Content-Type': 'text/html', ...(location !== undefined && { Location: location }) })
  response.end(url === '/' ? PAGE : '<p>A part</p>')
})
await new Promise<void>((resolve): void => {
  site.listen(0, '127.0.0.1', resolve)
})
const address: ReturnType<Server['address']> = site.address()
if (address === null || typeof address === 'string') {
  throw new Error('The site did not bind a TCP port')
}
const origin: string = `http://127.0.0.1:${String(address.port)}`

const EXPECTED: string = JSON.stringify({
  credited: ['/notes', '/named'],
  problems: [`htmx fragment ${origin}/broken answered 500`],
})

const server: PinnedServer = await startPinnedServer('fragment-requests')

const shortfallOf = async (engine: string): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  try {
    const page: Page = await browser.newPage()
    await page.goto(`${origin}/`)
    await page.locator('body[data-asked="yes"]:not(:has(#part))').waitFor()
    const verdict: FragmentVerdict = await requestedFragments(page, ['/named'], await loadedFragments(page))
    const found: string = JSON.stringify(verdict)
    return found === EXPECTED ? [] : [`${engine} read ${found} rather than ${EXPECTED}`]
  } finally {
    await browser.close()
  }
}

try {
  const perEngine: readonly (readonly string[])[] = await Promise.all(
    ['chromium', 'firefox', 'webkit'].map(
      async (engine: string): Promise<readonly string[]> => await shortfallOf(engine),
    ),
  )
  const shortfalls: readonly string[] = perEngine.flat()
  if (shortfalls.length > 0) {
    throw new Error(`The fragments a page requested must be read alike in every engine:\n${shortfalls.join('\n')}`)
  }
  console.info('every pinned engine credits the fragments a page requested')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
