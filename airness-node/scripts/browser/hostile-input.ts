// An input that fails the application, or that the application obeys, is reported by the rule it fails, and its safe
// twin is not. The site is read in every pinned engine, because what a page lets a visitor send is read in the page.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { readFileSync } from 'node:fs'
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import path from 'node:path'
import { buffer } from 'node:stream/consumers'
import { setTimeout } from 'node:timers/promises'
import { type APIRequestContext, request as requests } from '@playwright/test'
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import type { BrowserFinding } from '#harness/browser/scan/browser-findings'
import { settleForScan } from '#harness/browser/settle'
import {
  inputAddresses,
  NO_INPUTS,
  type SweepInputs,
  withPageInputs,
} from '#harness/browser/sweep/hostile/hostile-input-policy'
import { addressFindings, formFindings } from '#harness/browser/sweep/hostile/hostile-requests'
import { pageInputs } from '#harness/browser/sweep/hostile/page-inputs'

const OK: number = 200
const FOUND: number = 302
const REFUSED: number = 400
const FORBIDDEN: number = 403
const LIMITED: number = 429
const FAILED: number = 500

// The empty part before the first slash, the address, and the part of the path it reads.
const PATH_PARTS: number = 3

interface Reply {
  readonly status?: number
  readonly location?: string
  readonly htmxLocation?: string
  readonly cookie?: string
  readonly type?: string
  readonly body?: string
}

/** One address of the site: what it does with the value it is sent, and the rules it fails. */
interface Planted {
  readonly answer: (value: string) => Reply
  readonly rules: readonly string[]
}

const escaped = (value: string): string =>
  value.replaceAll(/[&<>"']/gu, (character: string): string => `&#${String(character.codePointAt(0))};`)

// What a template engine does with a value that became a part of its source.
const evaluated = (value: string): string =>
  value.replaceAll(/\$\{(\d+)\*(\d+)\}/gu, (_: string, first: string, second: string): string =>
    String(Number(first) * Number(second)),
  )

// A guard that looks for a leading pair of slashes and forgets that a browser takes a backslash for one.
const isHalfGuarded = (value: string): boolean => /^\/(?!\/)[\w./\\]*$/u.test(value)

const fileBelow = (value: string): Reply => {
  try {
    return {
      type: 'text/plain',
      body: readFileSync(path.join(import.meta.dirname, value.replaceAll('\0', '')), 'utf8'),
    }
  } catch {
    return { status: REFUSED }
  }
}

const ANSWERS: Readonly<Record<string, Planted>> = {
  // A quote ends the text of a query the value was joined into. The failure says nothing about its cause, as in
  // production, so only the status gives it away.
  '/joined': {
    answer: (value: string): Reply =>
      value.includes("'") ? { status: FAILED, body: 'Something went wrong' } : { body: 'Found' },
    rules: ['input-fault'],
  },
  '/bound': { answer: (): Reply => ({ body: 'Found' }), rules: [] },
  '/nul': {
    answer: (value: string): Reply => (value.includes('\0') ? { status: FAILED } : {}),
    rules: ['input-fault'],
  },
  '/nul-refused': { answer: (value: string): Reply => (value.includes('\0') ? { status: REFUSED } : {}), rules: [] },
  '/limited': { answer: (): Reply => ({ status: LIMITED }), rules: ['input-unproven'] },
  '/followed': {
    answer: (value: string): Reply => ({ status: FOUND, location: encodeURI(value).replaceAll('%5C', '\\') }),
    rules: ['input-redirect'],
  },
  '/half-guarded': {
    answer: (value: string): Reply => ({ status: FOUND, location: isHalfGuarded(value) ? value : '/' }),
    rules: ['input-redirect'],
  },
  '/guarded': {
    answer: (value: string): Reply => ({ status: FOUND, location: /^\/[a-z]*$/u.test(value) ? value : '/' }),
    rules: [],
  },
  '/named-elsewhere': {
    answer: (value: string): Reply => ({ status: FOUND, location: `/sign-in?next=${encodeURIComponent(value)}` }),
    rules: [],
  },
  '/followed-by-htmx': {
    answer: (value: string): Reply => ({ htmxLocation: encodeURI(value).replaceAll('%5C', '\\') }),
    rules: ['input-redirect'],
  },
  '/shown': { answer: (value: string): Reply => ({ body: `<p>${value}</p>` }), rules: ['input-markup'] },
  '/shown-escaped': { answer: (value: string): Reply => ({ body: `<p>${escaped(value)}</p>` }), rules: [] },
  // Inside an attribute only the quote around it has to be escaped.
  '/shown-in-attribute': {
    answer: (value: string): Reply => ({ body: `<input value="${value.replaceAll('"', '&quot;')}">` }),
    rules: [],
  },
  '/shown-as-json': {
    answer: (value: string): Reply => ({ type: 'application/json', body: JSON.stringify({ value }) }),
    rules: [],
  },
  '/evaluated': { answer: (value: string): Reply => ({ body: escaped(evaluated(value)) }), rules: ['input-template'] },
  '/opened': { answer: fileBelow, rules: ['input-file'] },
}

const TOKEN: string = 'a-token'

const linkTo = (address: string): string => `<a href="${address}?value=known">${address}</a>`
const formTo = (address: string, attributes: string, onButton: string = ''): string =>
  `<form action="${address}" ${attributes}><input type="hidden" name="token" value="${TOKEN}"><input name="value">` +
  `<button ${onButton}>Send</button></form>`

const ADDRESSES: readonly string[] = Object.keys(ANSWERS)

// Every address is reached by a link, and again through each kind of form, so each spelling is read and sent.
const PAGES: Readonly<Record<string, string>> = {
  '/links': ADDRESSES.map((address: string): string => linkTo(address)).join('\n'),
  '/asking': ADDRESSES.map((address: string): string => formTo(address, '')).join('\n'),
  '/posting': ADDRESSES.map((address: string): string => formTo(address, 'method="post"')).join('\n'),
  '/uploading': ADDRESSES.map((address: string): string =>
    formTo(address, 'method="post" enctype="multipart/form-data"'),
  ).join('\n'),
  '/htmx': ADDRESSES.map((address: string): string => formTo('/unused', `hx-post="${address}"`)).join('\n'),
  '/htmx-data': ADDRESSES.map((address: string): string => formTo('/unused', `data-hx-post="${address}"`)).join('\n'),
  '/htmx-button': ADDRESSES.map((address: string): string => formTo('/unused', '', `hx-post="${address}"`)).join('\n'),
  '/htmx-field': ADDRESSES.map((address: string): string => `<input name="value" hx-get="${address}">`).join('\n'),
}

/** A form that fails on a quote, once the request holds what its handler asks for first, and is refused otherwise. */
interface Reluctant {
  readonly markup: string
  readonly isReached: (values: ReadonlyMap<string, string>, request: IncomingMessage) => boolean
  readonly cookie?: string
  /** What the value fails on, a single quote where it says nothing. */
  readonly fault?: string
}

const reluctantForm = (address: string, content: string): string =>
  `<form method="post" action="${address}"><input name="value">${content}</form>`

const SEND: string = '<button>Send</button>'

const RELUCTANT: Readonly<Record<string, Reluctant>> = {
  // The first one signs its visitor in with the first value it takes, to whom the page then shows no form at all, and
  // refuses whoever is signed in, as a rotated token would. It fails on a value that comes later.
  '/signs-in': {
    markup: reluctantForm('/signs-in', SEND),
    isReached: (_: ReadonlyMap<string, string>, request: IncomingMessage): boolean =>
      request.headers.cookie === undefined,
    cookie: 'session=known',
    fault: '\0',
  },
  '/named-button': {
    markup: reluctantForm('/named-button', '<button name="action" value="save">Save</button>'),
    isReached: (values: ReadonlyMap<string, string>): boolean => values.get('action') === 'save',
  },
  '/consent': {
    markup: reluctantForm('/consent', `<input type="checkbox" name="consent" value="given" required>${SEND}`),
    isReached: (values: ReadonlyMap<string, string>): boolean => values.get('consent') === 'given',
  },
  '/any-status': {
    markup: reluctantForm('/any-status', `<select name="status"><option value="">Any</option></select>${SEND}`),
    isReached: (values: ReadonlyMap<string, string>): boolean => ['', "'"].includes(values.get('status') ?? 'none'),
  },
  '/htmx-alone': {
    markup: `<form hx-post="/htmx-alone"><input name="value">${SEND}</form>`,
    isReached: (_: ReadonlyMap<string, string>, request: IncomingMessage): boolean =>
      request.headers['hx-request'] === 'true',
  },
}

// A form the page draws once it has loaded, as a client-rendered page does.
const LATE_FORM: string = '/late'
const RELUCTANT_PAGE: string = '/reluctant'
const LATE_SCRIPT: string = `<div id="late"></div><script>
  fetch('/late-markup').then((answer) => answer.text()).then((text) => {
    document.querySelector('#late').innerHTML = text
  })
</script>`

const reluctantReply = (
  { isReached, cookie, fault = "'" }: Reluctant,
  values: ReadonlyMap<string, string>,
  request: IncomingMessage,
): Reply => {
  if (!isReached(values, request)) {
    return { status: REFUSED }
  }
  return {
    ...(cookie !== undefined && { cookie }),
    status: (values.get('value') ?? '').includes(fault) ? FAILED : OK,
  }
}

const reluctantPage = (request: IncomingMessage): string =>
  request.headers.cookie === undefined
    ? Object.values(RELUCTANT)
        .map((form: Reluctant): string => form.markup)
        .join('\n')
        .concat(LATE_SCRIPT)
    : 'Signed in'

// A record two requests write at once is refused by its constraint, which an application that looked first reports as a
// failure of its own.
const RACED: string = '/raced'
const RACE_MS: number = 20
const writing: Set<IncomingMessage> = new Set<IncomingMessage>()

const racedReply = async (request: IncomingMessage): Promise<Reply> => {
  const isAlone: boolean = writing.size === 0
  // eslint-disable-next-line functional/immutable-data -- the requests in flight are what the case is about
  writing.add(request)
  await setTimeout(RACE_MS)
  // eslint-disable-next-line functional/immutable-data -- the requests in flight are what the case is about
  writing.delete(request)
  return { status: isAlone ? OK : FAILED }
}

const sentValues = async (request: IncomingMessage, url: URL): Promise<ReadonlyMap<string, string>> => {
  if (request.method !== 'POST') {
    return new Map<string, string>(url.searchParams)
  }
  const form: FormData = await new Response(new Uint8Array(await buffer(request)), {
    headers: { 'content-type': request.headers['content-type'] ?? '' },
  }).formData()
  return new Map<string, string>(
    [...form].map(([name, value]): [string, string] => [name, typeof value === 'string' ? value : '']),
  )
}

// What the site answers a value with. A form is answered by its token, as an application that refuses forged requests
// answers it.
const answerTo = async (request: IncomingMessage, url: URL): Promise<Reply> => {
  const [, first = '', segment] = url.pathname.split('/', PATH_PARTS)
  const values: ReadonlyMap<string, string> = await sentValues(request, url)
  if (request.method === 'POST' && values.get('token') !== TOKEN) {
    return { status: FORBIDDEN }
  }
  const value: string = segment === undefined ? (values.get('value') ?? '') : decodeURIComponent(segment)
  return ANSWERS[`/${first}`]?.answer(value) ?? {}
}

const htmlPage = (content: string): Reply => ({
  body: `<!doctype html><html lang="en"><title>Page</title>${content}</html>`,
})

const formReply = async (request: IncomingMessage, url: URL): Promise<Reply> => {
  const reluctant: Reluctant | undefined =
    url.pathname === LATE_FORM ? { markup: '', isReached: (): boolean => true } : RELUCTANT[url.pathname]
  return reluctant === undefined
    ? await answerTo(request, url)
    : reluctantReply(reluctant, await sentValues(request, url), request)
}

const OWN_PAGES: Readonly<Record<string, (request: IncomingMessage) => Reply>> = {
  [RELUCTANT_PAGE]: (request: IncomingMessage): Reply => htmlPage(reluctantPage(request)),
  '/late-markup': (): Reply => ({ body: reluctantForm(LATE_FORM, SEND) }),
  '/racing': (): Reply => htmlPage(reluctantForm(RACED, SEND)),
}

const replyTo = async (request: IncomingMessage): Promise<Reply> => {
  const url: URL = new URL(request.url ?? '/', 'https://site.invalid')
  if (url.pathname === RACED) {
    // Each engine is a site's worth of visitors of its own, so only the chromium run asks this form.
    return await racedReply(request)
  }
  const page: string | undefined = PAGES[url.pathname]
  return page === undefined ? (OWN_PAGES[url.pathname]?.(request) ?? (await formReply(request, url))) : htmlPage(page)
}

const site: Server = createServer((request: IncomingMessage, response: ServerResponse): void => {
  void replyTo(request).then(
    ({ status = OK, location, htmxLocation, cookie, type = 'text/html', body = '' }: Reply): void => {
      response.writeHead(status, {
        'content-type': type,
        ...(location !== undefined && { location }),
        ...(htmxLocation !== undefined && { 'hx-redirect': htmxLocation }),
        ...(cookie !== undefined && { 'set-cookie': cookie }),
      })
      response.end(body)
    },
  )
})
await new Promise<void>((resolve): void => {
  site.listen(0, '127.0.0.1', resolve)
})
const address: ReturnType<Server['address']> = site.address()
if (address === null || typeof address === 'string') {
  throw new Error('The site did not bind a TCP port')
}
const origin: string = `http://127.0.0.1:${String(address.port)}`
const server: PinnedServer = await startPinnedServer('hostile-input')

const rulesAt = (findings: readonly BrowserFinding[], location: string): readonly string[] => [
  ...new Set<string>(
    findings
      .filter((finding: BrowserFinding): boolean => new URL(finding.location, origin).pathname === location)
      .map((finding: BrowserFinding): string => finding.rule),
  ),
]

/** The rules each address fails. */
type Expected = Readonly<Record<string, readonly string[]>>

const PLANTED: Expected = Object.fromEntries(
  Object.entries(ANSWERS).map(([named, planted]: readonly [string, Planted]) => [named, planted.rules]),
)

const RELUCTANT_RULES: Expected = Object.fromEntries(
  [...Object.keys(RELUCTANT), LATE_FORM].map((named: string) => [named, ['input-fault']]),
)

const shortfallsIn = (
  source: string,
  findings: readonly BrowserFinding[],
  expected: Expected,
  locationOf: (address: string) => string = (named: string): string => named,
): readonly string[] =>
  Object.entries(expected).flatMap(([named, rules]: readonly [string, readonly string[]]): readonly string[] => {
    const found: string = rulesAt(findings, locationOf(named)).join(', ')
    return found === rules.join(', ') ? [] : [`${source} ${named}: found [${found}] instead of [${rules.join(', ')}]`]
  })

// What discovery hands over beside the forms: the links of the page and what it loads through htmx.
const linksInPage = (): readonly string[] =>
  Array.from(document.querySelectorAll('a[href]'), (link: Element): string => link.getAttribute('href') ?? '')

const inputsOf = async (page: Page, route: string): Promise<SweepInputs> => {
  await page.goto(`${origin}${route}`)
  await settleForScan(page)
  const links: readonly string[] = await page.evaluate(linksInPage)
  return withPageInputs(NO_INPUTS, page.url(), await pageInputs(page, links), (): boolean => true)
}

const pageFindings = async (
  page: Page,
  context: APIRequestContext,
  route: string,
): Promise<readonly BrowserFinding[]> => {
  const { addresses, forms }: SweepInputs = await inputsOf(page, route)
  return [
    ...(await addressFindings(page, context, inputAddresses(origin, addresses, []))),
    ...(await formFindings(page, forms)),
  ]
}

const shortfallsOf = async (engine: string): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  const context: APIRequestContext = await requests.newContext()
  try {
    const page: Page = await browser.newPage()
    const cases: readonly (readonly [string, Expected])[] = [
      ...Object.keys(PAGES).map((route: string) => [route, PLANTED] as const),
      [RELUCTANT_PAGE, RELUCTANT_RULES],
      ...(engine === 'chromium' ? [['/racing', { [RACED]: [] }] as const] : []),
    ]
    return await cases.reduce(
      async (earlier: Promise<readonly string[]>, [route, expected]): Promise<readonly string[]> => [
        ...(await earlier),
        ...shortfallsIn(`${engine} ${route}`, await pageFindings(page, context, route), expected),
      ],
      Promise.resolve<readonly string[]>([]),
    )
  } finally {
    await context.dispose()
    await browser.close()
  }
}

// The parts of a path are asked without a page, so one engine names the findings for all of them.
const pathShortfalls = async (): Promise<readonly string[]> => {
  const browser: Browser = await server.connect('chromium')
  const context: APIRequestContext = await requests.newContext()
  try {
    const page: Page = await browser.newPage()
    const findings: readonly BrowserFinding[] = await addressFindings(
      page,
      context,
      inputAddresses(
        origin,
        [],
        ADDRESSES.map((named: string) => ({ route: `${named}/known`, template: `${named}/[value]` })),
      ),
    )
    return shortfallsIn('path', findings, PLANTED, (named: string): string => `${named}/known`)
  } finally {
    await context.dispose()
    await browser.close()
  }
}

try {
  const perSource: readonly (readonly string[])[] = await Promise.all([
    ...['chromium', 'firefox', 'webkit'].map(
      async (engine: string): Promise<readonly string[]> => await shortfallsOf(engine),
    ),
    pathShortfalls(),
  ])
  if (perSource.flat().length > 0) {
    throw new Error(`Every input must fail exactly the rules planted for it:\n${perSource.flat().join('\n')}`)
  }
  console.info('every input that fails the application or is obeyed by it is told from its safe twin')
} finally {
  server.stop()
  site.closeAllConnections()
  site.close()
}
