// What the signed-in crawl needs beyond the anonymous one: each page's structure, which tells the two
// visitors' renders apart, the anonymous visit it is compared with, and a watch over its session.
//
// A visit that ends the session would leave the rest of the crawl signed out without saying so, so the crawl
// proves its session on the first route that opens only with it, and asks that route again after every later
// visit; the decisions are the pure ones of `sweep-visitors.ts`. Once it has crawled, the pages it opened are asked
// again as the unprivileged account, whose answers the same module judges.
import {
  type APIRequestContext,
  type APIResponse,
  expect,
  type Page,
  type Response,
  type Route,
  request,
  type TestInfo,
  test,
} from '@playwright/test'
import { engineOf } from '#src/browser/scan/scanner'
import { cookiesKeptBack, isSessionState, NO_SESSION, type SessionState } from '#src/browser/scan/session-state'
import {
  type Discovery,
  type DiscoveryReport,
  type DomDocument,
  type DomElement,
  discoveryFile,
  discoveryReportFile,
  isDiscovery,
  isDiscoveryReport,
  origin,
  readJson,
  type SweepLocation,
} from './sweep-shared.js'
import {
  endedSessionProblems,
  type GuardedAnswer,
  isOwnAnswer,
  opensOnlyWithSession,
  sessionFile,
  unheldSessionProblems,
} from './sweep-visitors.js'
import type { UnprivilegedSession } from './unprivileged-session.js'

// The browser surface the page function below touches, declared for the reason `settle.ts` records.
declare const document: DomDocument

// What carries no structure: scripts and styles, and the hidden inputs, such as a form's request-forgery token,
// that differ between any two renders.
const STRUCTURED_ELEMENTS: string = 'body *:not(script, style, template, noscript, input[type="hidden"])'

/**
 * Every element of the page by its tag, role and input type, in document order, without any text. It runs in
 * the page, which receives only its source, so everything it reads arrives as its argument.
 * @param selector the elements that carry structure.
 * @returns the page's structure signature.
 */
const structureInPage = (selector: string): string =>
  Array.from(document.querySelectorAll(selector), (element: DomElement): string => {
    const role: string | null = element.getAttribute('role')
    const type: string | null = element.getAttribute('type')
    return (
      element.tagName.toLowerCase() + (role === null ? '' : `[role=${role}]`) + (type === null ? '' : `[type=${type}]`)
    )
  }).join(' ')

/**
 * Read the structure of the page the crawl is on.
 * @param page the crawl's page.
 * @returns the page's structure signature.
 */
export const pageStructure = async (page: Page): Promise<string> =>
  await page.evaluate(structureInPage, STRUCTURED_ELEMENTS)

/** What the anonymous visit handed on, which the signed-in visit is compared with. */
export interface EarlierVisit {
  /** The routes it reached, which count towards the route ceiling with the signed-in crawl's own. */
  readonly routes: readonly string[]
  /** The locations it handed its passes, with their structure. */
  readonly locations: readonly SweepLocation[]
}

export const NO_EARLIER_VISIT: EarlierVisit = { routes: [], locations: [] }

/**
 * What the anonymous visit recorded. A signed-in visit whose anonymous one recorded nothing compares itself with
 * nothing, so it misses nothing.
 * @param info the running test.
 * @returns the anonymous visit's routes and locations.
 */
export const earlierVisit = (info: TestInfo): EarlierVisit => {
  const report: DiscoveryReport | undefined = readJson(discoveryReportFile(info, 'anonymous'), isDiscoveryReport)
  const discovery: Discovery | undefined = readJson(discoveryFile(info, 'anonymous'), isDiscovery)
  return {
    routes: [...(report?.visitedRoutes ?? []), ...(report?.answeredRoutes ?? [])],
    locations: discovery?.locations ?? [],
  }
}

/** What the signed-in crawl tells its session apart with: a request context that carries no session. */
export interface SessionWatch {
  readonly withoutSession: APIRequestContext
}

// Without following a redirect, so a page that forwards a visitor to its sign-in page answers as forwarding.
const statusOf = async (context: APIRequestContext, route: string): Promise<number | undefined> => {
  try {
    const response: APIResponse<unknown> = await context.get(`${origin}${route}`, { maxRedirects: 0 })
    return response.status()
  } catch {
    return undefined
  }
}

/**
 * Ask the route that proved the session at discovery again.
 * @param context the request context that holds the session, with every cookie its answers changed.
 * @param probe the route, or undefined where discovery proved no session.
 * @returns why what was asked since proves nothing, or nothing while the session still opens the route.
 */
export const endedSessionIn = async (
  context: APIRequestContext,
  probe: string | undefined,
): Promise<readonly string[]> =>
  probe === undefined
    ? []
    : endedSessionProblems(probe, await statusOf(context, probe)).map(
        (problem: string): string => `signed in: ${problem}`,
      )

const shownInstead = async (page: Page, probe: string): Promise<string | undefined> => {
  const opened: Page = await page.context().newPage()
  try {
    // The document alone answers whether the session reached the application.
    await opened.route('**/*', async (route: Route): Promise<void> => {
      await (route.request().isNavigationRequest() ? route.continue() : route.abort())
    })
    const answer: Response | null = await opened.goto(`${origin}${probe}`, { waitUntil: 'commit' })
    return answer?.ok() === true ? answer.url().replace(origin, '') : undefined
  } finally {
    await opened.close()
  }
}

/**
 * Fail a signed-in pass whose engine does not hold the session, before it judges the sign-in page in the place of every
 * page it was given. The route that proves the session is opened by the engine itself, because a request context sends
 * cookies an engine keeps back. The discovery finds that route, so nothing is asked before it. A cookie whose name alone
 * keeps it from the engine is the one case the project cannot mend, so it is told rather than failed.
 * @param page the test's page, in the session.
 */
export const expectHeldSession = async (page: Page): Promise<void> => {
  const probe: string | undefined = readJson(
    discoveryReportFile(test.info(), 'signed-in'),
    isDiscoveryReport,
  )?.probeRoute
  const problems: readonly string[] =
    probe === undefined ? [] : unheldSessionProblems(engineOf(page), probe, await shownInstead(page, probe))
  const saved: SessionState = readJson(sessionFile(test.info().project.outputDir), isSessionState) ?? NO_SESSION
  const keptBack: readonly string[] = cookiesKeptBack(saved, engineOf(page), origin)
  if (problems.length > 0 && keptBack.length > 0) {
    process.stdout.write(
      `[airness-sweep] notice: ${engineOf(page)} sends no cookie named ${keptBack.join(', ')} over plain HTTP, so ` +
        'the pages behind the sign-in are not judged in it\n',
    )
    return
  }
  expect(problems, 'the engine holds the signed-in session').toEqual([])
}

const isSessionProbe = async (page: Page, route: string, watch: SessionWatch): Promise<boolean> => {
  const signedIn: number | undefined = await statusOf(page.request, route)
  const anonymous: number | undefined = await statusOf(watch.withoutSession, route)
  return signedIn !== undefined && anonymous !== undefined && opensOnlyWithSession(signedIn, anonymous)
}

/** The part of a crawl's state the watch reads and moves on. */
export interface WatchedCrawl {
  readonly queue: readonly unknown[]
  /** The routes that answered themselves, rather than only the page a temporary redirect showed. */
  readonly credited: ReadonlySet<string>
  readonly probe: string | undefined
  readonly endedAt: string | undefined
}

/**
 * Watch the session after a visit. The first route the session opens and a visitor without it cannot becomes
 * the probe; after every later visit the probe is asked again in the page's own session, and a visit after
 * which it no longer opens is the one that ended the session. The crawl stops there, because what it reached
 * afterwards it reached without signing in.
 * @param page the crawl's page, in the session.
 * @param state the crawl so far.
 * @param route the route just visited.
 * @param watch the request context without the session.
 * @returns the crawl with its probe found, or stopped where the session ended.
 */
export const guardedSession = async <State extends WatchedCrawl>(
  page: Page,
  state: State,
  route: string,
  watch: SessionWatch,
): Promise<State> => {
  if (state.probe === undefined) {
    return state.credited.has(route) && (await isSessionProbe(page, route, watch)) ? { ...state, probe: route } : state
  }
  const status: number | undefined = await statusOf(page.request, state.probe)
  return status !== undefined && isOwnAnswer(status) ? state : { ...state, endedAt: route, queue: [] }
}

/**
 * Run a crawl beside a request context without a session, which is disposed of however the crawl ends.
 * @param crawlWith the crawl, given the watch.
 * @returns what the crawl returned.
 */
export const withSessionWatch = async <Result>(
  crawlWith: (watch: SessionWatch) => Promise<Result>,
): Promise<Result> => {
  // Inside a test, a new request context inherits the test's options, the signed-in session among them, so the
  // context is handed an empty storage state of its own.
  const withoutSession: APIRequestContext = await request.newContext({ storageState: { cookies: [], origins: [] } })
  try {
    return await crawlWith({ withoutSession })
  } finally {
    await withoutSession.dispose()
  }
}

// As a browser navigating to a page asks, so the application answers each visitor as it answers a reader: one without
// a session is sent to sign in, and an account the page refuses is refused.
const NAVIGATION: Readonly<Record<string, string>> = { accept: 'text/html,application/xhtml+xml' }

const answerOf = async (
  route: string,
  withoutSession: APIRequestContext,
  unprivileged: APIRequestContext,
): Promise<GuardedAnswer> => ({
  route,
  anonymous: await statusOf(withoutSession, route),
  unprivileged: await statusOf(unprivileged, route),
})

/**
 * Ask each page again as a visitor without a session and as the unprivileged account, one page after the other and
 * without following a redirect.
 * @param routes the pages the signed-in visit opened.
 * @param session the session the unprivileged sign-in setup saved.
 * @returns what each page answered the two.
 */
export const guardedAnswers = async (
  routes: readonly string[],
  session: UnprivilegedSession,
): Promise<readonly GuardedAnswer[]> => {
  const withoutSession: APIRequestContext = await request.newContext({
    storageState: { cookies: [], origins: [] },
    extraHTTPHeaders: NAVIGATION,
  })
  const unprivileged: APIRequestContext = await request.newContext({
    storageState: session.storageState,
    extraHTTPHeaders: { ...NAVIGATION, ...session.extraHTTPHeaders },
  })
  try {
    return await routes.reduce(
      async (earlier: Promise<readonly GuardedAnswer[]>, route: string): Promise<readonly GuardedAnswer[]> => [
        ...(await earlier),
        await answerOf(route, withoutSession, unprivileged),
      ],
      Promise.resolve<readonly GuardedAnswer[]>([]),
    )
  } finally {
    await withoutSession.dispose()
    await unprivileged.dispose()
  }
}
