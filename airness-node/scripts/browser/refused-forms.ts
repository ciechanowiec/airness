// A form whose refusal the page keeps to itself is reported in every pinned engine, and nothing the check sends reaches
// the application. Each page asks as htmx asks and does with the answer what its case says.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import type { BrowserFinding } from '#harness/browser/scan/browser-findings'
import { silentRefusals } from '#harness/browser/scan/refused-forms'

const OK: number = 200

/** What a page does with a refusal, how many kinds of its forms leave the reader without a word, and what they ask. */
interface PlantedPage {
  readonly answered: string
  readonly silent: number
  readonly asked?: readonly string[]
}

const CASES: Readonly<Record<string, PlantedPage>> = {
  '/nothing': { answered: '', silent: 1 },
  '/busy': { answered: "button.textContent = 'Send'", silent: 1 },
  '/hidden': { answered: "document.querySelector('#kept').textContent = 'Refused'", silent: 1 },
  '/swapped': {
    answered: "main.innerHTML = new DOMParser().parseFromString(text, 'text/html').querySelector('main').innerHTML",
    silent: 0,
  },
  '/told': { answered: "document.querySelector('#said').hidden = false", silent: 0 },
  '/marked': { answered: "document.querySelector('input').setAttribute('aria-invalid', 'true')", silent: 0 },
  '/alerted': { answered: "alert('Refused')", silent: 0 },
  '/late': { answered: "setTimeout(() => { document.querySelector('#said').hidden = false }, 1000)", silent: 0 },
  // A form repeated in every row is one kind of form, whatever record each names, and another action is another kind.
  '/rows': {
    answered: '',
    silent: 2,
    asked: ['/orders/12', '/orders/3f2b8c1e-7a4d-4e0b-9c55-0d1e2f3a4b5c?page=2', '/orders/12/pay', '/orders/13/pay'],
  },
}

const formOf = (address: string): string =>
  `<form hx-post="${address}"><label>Name <input required></label><button>Send</button></form>`

const pageOf = ({
  answered,
  asked = ['/orders/12'],
}: PlantedPage): string => `<!doctype html><html lang="en"><title>Form</title><main>
${asked.map((address: string): string => formOf(address)).join('\n')}
<p id="said" hidden>Refused</p><p id="kept" style="display: none"></p></main>
<script>
const main = document.querySelector('main')
document.addEventListener('submit', async (event) => {
  event.preventDefault()
  const button = event.target.querySelector('button')
  button.textContent = 'Sending'
  const answer = await fetch(event.target.getAttribute('hx-post'), { method: 'POST', headers: { 'HX-Request': 'true' } })
  const text = await answer.text()
  button.textContent = 'Send'
  ${answered}
})
</script></html>`

const reached: Set<string> = new Set<string>()
const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  if (request.method !== 'GET') {
    // eslint-disable-next-line functional/immutable-data -- what reaches the site is kept until every case is judged
    reached.add(`${request.method ?? ''} ${request.url ?? ''}`)
  }
  response.writeHead(OK, { 'Content-Type': 'text/html' })
  response.end(pageOf(CASES[request.url ?? ''] ?? { answered: '', silent: 0 }))
})
await new Promise<void>((resolve): void => {
  site.listen(0, '127.0.0.1', resolve)
})
const address: ReturnType<Server['address']> = site.address()
if (address === null || typeof address === 'string') {
  throw new Error('The site did not bind a TCP port')
}
const origin: string = `http://127.0.0.1:${String(address.port)}`
const server: PinnedServer = await startPinnedServer('refused-forms')

const shortfallsOf = async (engine: string): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  try {
    const page: Page = await browser.newPage()
    return await Object.entries(CASES).reduce(
      async (earlier: Promise<readonly string[]>, [route, planted]): Promise<readonly string[]> => {
        const done: readonly string[] = await earlier
        await page.goto(`${origin}${route}`)
        const found: readonly BrowserFinding[] = await silentRefusals(page)
        return found.length === planted.silent
          ? done
          : [...done, `${engine} ${route}: ${String(found.length)} findings`]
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
  const shortfalls: readonly string[] = [
    ...perEngine.flat(),
    ...[...reached].map((request: string): string => `${request} reached the application`),
  ]
  if (shortfalls.length > 0) {
    throw new Error(`A refusal a page keeps to itself must be found in every engine:\n${shortfalls.join('\n')}`)
  }
  console.info('every pinned engine tells a refusal a page shows from one it keeps to itself')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
