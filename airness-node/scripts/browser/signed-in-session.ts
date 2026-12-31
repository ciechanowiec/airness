// A page behind a sign-in opens in every pinned engine with the session a sign-in setup saves, whatever keeps the
// application's cookies to HTTPS.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import { cookiesKeptBack, type SessionState, sessionStateIn } from '#harness/browser/scan/session-state'

const OK: number = 200
const FOUND: number = 302

type Cookie = SessionState['cookies'][number]

const cookie = (name: string, sameSite: Cookie['sameSite']): Cookie => ({
  name,
  value: 'held',
  domain: '127.0.0.1',
  path: '/',
  expires: -1,
  httpOnly: true,
  secure: true,
  sameSite,
})

// Each is what a framework may give the cookie of a session. WebKit alone keeps back the last two, for their name.
const COOKIES: readonly Cookie[] = [
  cookie('session', 'Lax'),
  cookie('strict-session', 'Strict'),
  cookie('anywhere-session', 'None'),
  cookie('__Host-session', 'Lax'),
  cookie('__Secure-session', 'Lax'),
]

const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  const url: URL = new URL(request.url ?? '/', 'http://127.0.0.1')
  const isHeld: boolean = (request.headers.cookie ?? '').split('; ').includes(`${url.pathname.slice(1)}=held`)
  if (isHeld || url.pathname === '/sign-in') {
    response.writeHead(OK, { 'Content-Type': 'text/html' })
    response.end('<!doctype html><html lang="en"><title>Page</title><main>Page</main></html>')
    return
  }
  response.writeHead(FOUND, { Location: '/sign-in' })
  response.end()
})
await new Promise<void>((resolve): void => {
  site.listen(0, '127.0.0.1', resolve)
})
const address: ReturnType<Server['address']> = site.address()
if (address === null || typeof address === 'string') {
  throw new Error('The site did not bind a TCP port')
}
const origin: string = `http://127.0.0.1:${String(address.port)}`
const server: PinnedServer = await startPinnedServer('signed-in-session')

const shortfallsOf = async (engine: string): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  try {
    return await COOKIES.reduce(
      async (earlier: Promise<readonly string[]>, held: Cookie): Promise<readonly string[]> => {
        const done: readonly string[] = await earlier
        const saved: SessionState = { cookies: [held], origins: [] }
        const expected: string = cookiesKeptBack(saved, engine, origin).length === 0 ? `/${held.name}` : '/sign-in'
        const page: Page = await browser.newPage({ storageState: sessionStateIn(saved, engine, origin) })
        await page.goto(`${origin}/${held.name}`)
        const shown: string = new URL(page.url()).pathname
        await page.close()
        return shown === expected ? done : [...done, `${engine} with the cookie ${held.name} shows ${shown}`]
      },
      Promise.resolve<readonly string[]>([]),
    )
  } finally {
    await browser.close()
  }
}

try {
  const shortfalls: readonly (readonly string[])[] = await Promise.all(
    ['chromium', 'firefox', 'webkit'].map(
      async (engine: string): Promise<readonly string[]> => await shortfallsOf(engine),
    ),
  )
  if (shortfalls.flat().length > 0) {
    throw new Error(`Each engine must send the session it is said to send:\n${shortfalls.flat().join('\n')}`)
  }
  console.info('every pinned engine opens a page behind a sign-in with the session it can be handed')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
