// The sweep's discovery pass: what the later passes scan, read from the running application.
import { existsSync } from 'node:fs'
import { expect, type Page, type Response, type TestInfo, test } from '@playwright/test'
import { BROKEN_LINK_RULE } from '#src/browser/browser-health'
import { type DeclaredRoute, resolvedRouteOf } from '#src/browser/routes/route-map'
import { declaredRoutes, isSkippedSweepRoute, MAX_SWEEP_ROUTES } from '#src/browser/scan/a11y'
import {
  alternateHrefs,
  type DiscoveredStory,
  localAddress,
  templateSamples,
} from '#src/browser/scan/browser-discovery'
import { type BrowserFinding, type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { breakpointEdges } from '#src/browser/scan/browser-viewports'
import { isFragmentDocument } from '#src/browser/scan/htmx-fragments'
import { repeatedTitles, type TitledPage } from '#src/browser/scan/page-titles'
import { formTemplate } from '#src/browser/scan/refused-forms-policy'
import { clearCompletedScans } from '#src/browser/scan/scan-evidence'
import { engineOf } from '#src/browser/scan/scanner'
import {
  type CrawledLoad,
  settledUnrequested,
  type WatchedRead,
} from '#src/browser/sweep/interaction/sweep-unrequested'
import { projectDirectory, projectSettings } from '#src/project-settings'
import { distinctInputs, type SweepInputs } from './hostile/hostile-input-policy.js'
import { type StoryFinds, storyLocations } from './story/story-reads.js'
import { type AnswersSoFar, coversItsRoute, NO_ANSWERS, type PageAnswers, pageAnswers } from './sweep-answers.js'
import { parseUrl, sitemapPages, storiesOf } from './sweep-discovery-sources.js'
import { discoverNotFound, type NotFoundDiscovery } from './sweep-not-found.js'
import { type PageFacts, readPageFacts } from './sweep-page-facts.js'
import {
  type Chosen,
  type NamedScope,
  namedScope,
  type ScopedFinds,
  scopedFinds,
  scopeRecordOf,
} from './sweep-scope.js'
import {
  answeredSeed,
  INVENTORY_SOURCE,
  inventorySeeds,
  type Queued,
  type QueuedCrawl,
  queuedRoute,
  seedAnswer,
  seededRoutesOf,
  withSeeds,
} from './sweep-seeds.js'
import {
  type EarlierVisit,
  earlierVisit,
  guardedAnswers,
  guardedSession,
  NO_EARLIER_VISIT,
  pageStructure,
  type SessionWatch,
  withSessionWatch,
} from './sweep-session.js'
import {
  armBudget,
  type Budget,
  type Discovery,
  type DiscoveryReport,
  discoveryFile,
  discoveryReportFile,
  origin,
  preparePage,
  type SweepLocation,
  visitedAs,
  WHOLE_PASS,
  wasRecorded,
} from './sweep-shared.js'
import { noticeUncovered } from './sweep-uncovered.js'
import {
  distinctLocations,
  hasSignedInVisitor,
  hasUnprivilegedVisitor,
  locationsToRevisit,
  sessionProblems,
  structureOf,
  unprivilegedProblems,
  unprivilegedSetupProblems,
  type Visitor,
  visitorOfTags,
} from './sweep-visitors.js'
import { type UnprivilegedSession, unprivilegedSession } from './unprivileged-session.js'

const SEED_ROUTE: string = '/'

const STATIC_ASSET: RegExp = /\.[a-z\d]+$/iu

const toRoute = (href: string): string | undefined => {
  const url: URL | undefined = parseUrl(href)
  if (url?.origin !== origin) {
    return undefined
  }
  return isSkippedSweepRoute(url.pathname) || STATIC_ASSET.test(url.pathname) ? undefined : url.pathname
}

// Whether a page the crawl landed on is one it sweeps: on the origin and outside the skipped prefixes. A seeded
// page with a file extension is a page the inventory declares, so the extension alone does not leave it unswept.
const isSweptLanding = (href: string, isSeed: boolean): boolean => {
  const url: URL | undefined = parseUrl(href)
  return isSeed && url?.origin === origin ? !isSkippedSweepRoute(url.pathname) : toRoute(href) !== undefined
}

interface CrawlState extends QueuedCrawl, AnswersSoFar {
  readonly answered: ReadonlySet<string>
  /** The answered addresses that cover themselves, rather than only the page a temporary redirect showed. */
  readonly credited: ReadonlySet<string>
  readonly reachable: readonly SweepLocation[]
  /** The title of each page the crawl settled on, with what tells the page from another. */
  readonly titled: readonly TitledPage[]
  readonly findings: readonly BrowserFinding[]
  /** The route that proves the signed-in session, once the signed-in crawl found one. */
  readonly probe: string | undefined
  /** The route whose visit ended the signed-in session, when one did. */
  readonly endedAt: string | undefined
}

const enqueue = (state: CrawlState, hrefs: readonly string[], from: string): CrawlState =>
  hrefs.reduce((current: CrawlState, href: string): CrawlState => {
    const route: string | undefined = toRoute(href)
    return route === undefined ? current : queuedRoute(current, route, from, MAX_SWEEP_ROUTES)
  }, state)

const linkFinding = (queued: Queued, page: Page, reason: string): BrowserFinding =>
  findingAt(
    {
      location: queued.from,
      state: 'discovery',
      engine: engineOf(page),
      viewport: undefined,
    },
    BROKEN_LINK_RULE,
    `link to ${queued.route} ${reason}`,
  )

const visited = async (page: Page, url: string): Promise<Response | null> => {
  try {
    return await page.goto(url)
  } catch {
    return null
  }
}

/** What discovery reads from a settled page, with the structure of its elements. */
interface StructuredFacts extends PageFacts {
  readonly structure: string
}

const routeLocation = (url: string, facts: StructuredFacts): SweepLocation => {
  return {
    location: new URL(url).pathname,
    url,
    isStory: false,
    edges: breakpointEdges(facts.mediaTexts),
    hasDarkMedia: facts.hasDarkMedia,
    controls: facts.controls,
    structure: structureOf(facts.structure),
  }
}

// A route that did not answer OK: a broken link when a link or the sitemap named it. A seed was named by no link,
// so it is no broken link; what it answered is kept for the coverage finding the route then draws.
const unanswered = (page: Page, next: CrawlState, queued: Queued, response: Response | null): CrawlState => {
  if (queued.from === INVENTORY_SOURCE) {
    return answeredSeed(next, queued.route, seedAnswer(response?.status(), false, ''))
  }
  const reason: string = response === null ? 'did not answer' : `answered ${String(response.status())}`
  return queued.route === SEED_ROUTE
    ? next
    : { ...next, findings: [...next.findings, linkFinding(queued, page, reason)] }
}

// A seed that answers a fragment, such as a part a page loads in place, covers its route as a fragment and is not
// swept as a page it never was.
const isSeededFragment = async (queued: Queued, response: Response): Promise<boolean> =>
  queued.from === INVENTORY_SOURCE && isFragmentDocument(response.headers()['content-type'], await response.text())

const crawledFragment = (state: CrawlState, route: string): CrawlState =>
  answeredSeed(
    {
      ...state,
      answered: new Set<string>([...state.answered, route]),
      fragments: new Set<string>([...state.fragments, route]),
    },
    route,
    undefined,
  )

const titledPage = (route: string, { title, language, text }: StructuredFacts): TitledPage => ({
  route,
  title,
  language,
  text: structureOf(text),
})

const linkedAddresses = (url: string, facts: PageFacts): readonly string[] =>
  [...facts.hrefs, ...alternateHrefs(facts.alternates)].flatMap((href: string): readonly string[] => {
    const address: string | undefined = localAddress(href, url, facts.canonical, origin)
    return address === undefined ? [] : [address]
  })

const settledRead = async (
  page: Page,
  state: CrawlState,
  load: CrawledLoad,
): Promise<WatchedRead<CrawlState, StructuredFacts>> =>
  await settledUnrequested(
    page,
    state,
    load,
    async (): Promise<StructuredFacts> => ({ ...(await readPageFacts(page)), structure: await pageStructure(page) }),
  )

// One route of the crawl: visited, judged, and its links queued.
const crawlRoute = async (page: Page, next: CrawlState, queued: Queued): Promise<CrawlState> => {
  const response: Response | null = await visited(page, `${origin}${queued.route}`)
  if (response?.ok() !== true) {
    return unanswered(page, next, queued, response)
  }
  const isCredited: boolean = await coversItsRoute(response, queued.route, page)
  if (isCredited && (await isSeededFragment(queued, response))) {
    return crawledFragment(next, queued.route)
  }
  const landed: URL = new URL(page.url())
  const answered: CrawlState = answeredSeed(
    {
      ...next,
      answered: new Set<string>([...next.answered, queued.route]),
      credited: isCredited ? new Set<string>([...next.credited, queued.route]) : next.credited,
    },
    queued.route,
    seedAnswer(response.status(), isCredited, landed.origin === origin ? landed.pathname : landed.href),
  )
  if (!isSweptLanding(page.url(), queued.from === INVENTORY_SOURCE)) {
    return answered
  }
  const {
    state: settled,
    facts,
    url,
  }: WatchedRead<CrawlState, StructuredFacts> = await settledRead(page, answered, {
    route: queued.route,
    loaded: response.url(),
  })
  const location: SweepLocation = routeLocation(url, facts)
  const answers: PageAnswers = await pageAnswers(page, settled, {
    response,
    route: queued.route,
    hrefs: facts.hrefs,
    fragments: facts.fragments,
  })
  return enqueue(
    {
      ...settled,
      ...answers,
      reachable: [...settled.reachable, location],
      titled: [...settled.titled, titledPage(location.location, facts)],
      findings: [...settled.findings, ...answers.findings],
    },
    linkedAddresses(url, facts),
    queued.route,
  )
}

const crawl = async (page: Page, state: CrawlState, watch: SessionWatch | undefined): Promise<CrawlState> => {
  const [queued, ...rest] = state.queue
  if (queued === undefined) {
    return state
  }
  const crawled: CrawlState = await crawlRoute(page, { ...state, queue: rest }, queued)
  return await crawl(
    page,
    watch === undefined ? crawled : await guardedSession(page, crawled, queued.route, watch),
    watch,
  )
}

// The links first, then every inventory route they did not reach, whose own links are followed in turn. Seeds come
// last so that a page ending the session on a GET is reached after everything else, and never once a visit
// already ended it, which would let the crawl go on without the session it proves. A route a crawled page already
// requested as an htmx fragment is covered as one, and is not requested again as a page it never was.
const crawlWithSeeds = async (
  page: Page,
  start: CrawlState,
  seeds: readonly string[],
  watch: SessionWatch | undefined,
): Promise<CrawlState> => {
  const linked: CrawlState = await crawl(page, start, watch)
  const pages: readonly string[] = seeds.filter((route: string): boolean => !linked.fragments.has(route))
  return linked.endedAt === undefined ? await crawl(page, withSeeds(linked, pages, MAX_SWEEP_ROUTES), watch) : linked
}

const crawlAs = async (
  page: Page,
  visitor: Visitor,
  start: CrawlState,
  seeds: readonly string[],
): Promise<CrawlState> =>
  visitor === 'anonymous'
    ? await crawlWithSeeds(page, start, seeds, undefined)
    : await withSessionWatch(
        async (watch: SessionWatch): Promise<CrawlState> => await crawlWithSeeds(page, start, seeds, watch),
      )

// The seed route first, then every page the sitemaps list.
const crawlStart = (fromSitemap: readonly string[], earlier: readonly string[]): CrawlState =>
  enqueue(
    {
      queue: [{ route: SEED_ROUTE, from: SEED_ROUTE }],
      seen: new Set<string>([SEED_ROUTE]),
      dropped: new Set<string>(),
      answered: new Set<string>(),
      credited: new Set<string>(),
      ...NO_ANSWERS,
      reachable: [],
      titled: [],
      findings: [],
      earlier,
      seeded: new Map<string, string | undefined>(),
      probe: undefined,
      endedAt: undefined,
    },
    fromSitemap,
    'sitemap.xml',
  )

// Pages compared once: a signed-in crawl passes over two pages the anonymous one already compared.
const titleFindings = (page: Page, crawled: CrawlState): readonly BrowserFinding[] =>
  repeatedTitles(
    crawled.titled,
    new Set<string>(crawled.earlier),
    (location: string): FindingPlace => ({ location, state: 'discovery', engine: engineOf(page), viewport: undefined }),
  )

const problemsOf = (crawled: CrawlState): readonly string[] => [
  ...(crawled.answered.has(SEED_ROUTE) ? [] : [`the crawl could not start: ${SEED_ROUTE} did not answer`]),
  ...(crawled.dropped.size === 0
    ? []
    : [
        `the sweep reached the ${String(MAX_SWEEP_ROUTES)}-route cap; raise the harness limit only after ` +
          'measuring the resulting run time',
      ]),
]

const discoveryOf = (
  finds: ScopedFinds,
  read: StoryFinds,
  declared: readonly DeclaredRoute[],
  inputs: SweepInputs,
): Discovery => {
  const routes: readonly SweepLocation[] = finds.routes.map((route: Chosen<SweepLocation>): SweepLocation => route.item)
  const names: readonly string[] = routes.map((route: SweepLocation): string => route.location)
  return {
    routes: names,
    stories: read.stories,
    locations: [...routes, ...read.locations],
    samples: templateSamples(names, declared),
    inputs: distinctInputs(
      inputs,
      (path: string): string => resolvedRouteOf(declared, path)?.route ?? formTemplate(path),
    ),
  }
}

const NO_NOT_FOUND: NotFoundDiscovery = { locations: [], problems: [], findings: [] }

/** What one visitor's crawl found, before the scope narrows it. */
interface VisitFinds {
  readonly crawled: CrawlState
  /** Every location the crawl reached, each once. */
  readonly reachable: readonly SweepLocation[]
  /** The locations the passes visit: every one for the anonymous visitor, what is new signed in otherwise. */
  readonly revisited: readonly SweepLocation[]
  readonly missing: NotFoundDiscovery
  readonly stories: readonly DiscoveredStory[]
}

// Stories and not-found states look the same to every visitor, so only the anonymous visit reads them.
const visitFinds = async (page: Page, visitor: Visitor, declared: readonly DeclaredRoute[]): Promise<VisitFinds> => {
  const earlier: EarlierVisit = visitor === 'anonymous' ? NO_EARLIER_VISIT : earlierVisit(test.info())
  const fromSitemap: readonly string[] = await sitemapPages(page, [`${origin}/sitemap.xml`])
  const seeds: readonly string[] = inventorySeeds(declared, isSkippedSweepRoute)
  const crawled: CrawlState = await crawlAs(page, visitor, crawlStart(fromSitemap, earlier.routes), seeds)
  const reachable: readonly SweepLocation[] = distinctLocations(crawled.reachable)
  if (visitor === 'signed-in') {
    const revisited: readonly SweepLocation[] = locationsToRevisit(reachable, earlier.locations)
    return { crawled, reachable, revisited, missing: NO_NOT_FOUND, stories: [] }
  }
  const missing: NotFoundDiscovery = await discoverNotFound(
    page,
    reachable.map((location: SweepLocation): string => location.location),
    crawled.judgedAnswers,
  )
  return { crawled, reachable, revisited: reachable, missing, stories: await storiesOf(page) }
}

const visitProblems = (visitor: Visitor, { crawled, revisited }: VisitFinds): readonly string[] =>
  visitor === 'anonymous' ? [] : sessionProblems({ ...crawled, revisited: revisited.length })

// The unprivileged account asks again every page the signed-in visit opened, once that visit has crawled. The
// anonymous visit, which runs once and first, reports a setup it cannot honour.
const unprivilegedVisitProblems = async (
  visitor: Visitor,
  crawled: CrawlState,
  info: TestInfo,
): Promise<readonly string[]> => {
  if (!hasUnprivilegedVisitor(projectDirectory, existsSync)) {
    return []
  }
  const session: UnprivilegedSession | undefined = unprivilegedSession(info.project.outputDir)
  if (visitor === 'anonymous') {
    return unprivilegedSetupProblems({
      hasSignedIn: hasSignedInVisitor(projectDirectory, existsSync),
      hasSession: session !== undefined,
      hasAuthorization: session?.extraHTTPHeaders['authorization'] !== undefined,
      open: projectSettings.unprivilegedRoutes,
    })
  }
  return session === undefined
    ? []
    : unprivilegedProblems(await guardedAnswers([...crawled.credited], session), projectSettings.unprivilegedRoutes)
}

/**
 * Discover every page the sweep scans, and record it with whatever made the discovery incomplete.
 *
 * Routes come from a link crawl from `/`, every same-origin `hreflang` alternate, and `sitemap.xml`, and
 * then from every concrete route of the route inventory no link reached, whose own links are followed too;
 * stories from each auxiliary server that answers `/index.json`; breakpoints and colour schemes from each
 * page's stylesheets. A crawled internal link that does not answer is a broken link; a seed that does not
 * answer is reported with the route's coverage instead, since no link names it. Under a `delta` run's
 * change scope the crawl still reaches and checks every route, and the passes are handed
 * only the routes and stories the change reaches, each with the reason it is swept. Every pass depends
 * on this test, so it fails only when it could not write its record; the summary judges the findings
 * and problems it recorded.
 *
 * The signed-in visit crawls again in the session the sign-in setup left, after the anonymous visit, and
 * hands its passes only the pages that are new to it: those the anonymous visit did not reach and those
 * whose structure signing in changed. It watches its session as it goes, and stops at a visit that ends it. Where
 * the member names an unprivileged account, every page it opened that a visitor without a session cannot is then
 * asked again as that account, and each that opens for it is a problem unless the member names it.
 *
 * The last visit ends with a notice in the run log of every inventory route nothing covers yet.
 * @param page the test's page.
 */
export const expectDiscoveredSite = async (page: Page): Promise<void> => {
  const info: TestInfo = test.info()
  const visitor: Visitor = visitorOfTags(info.tags)
  if (visitor === 'anonymous') {
    clearCompletedScans(info.project.outputDir)
  }
  const budget: Budget = armBudget(page, 'discovery', WHOLE_PASS, MAX_SWEEP_ROUTES)
  await preparePage(page)
  const { scope, problem }: NamedScope = namedScope()
  const declared: readonly DeclaredRoute[] = declaredRoutes()
  const found: VisitFinds = await visitFinds(page, visitor, declared)
  const { crawled, missing }: VisitFinds = found
  const finds: ScopedFinds = scopedFinds(scope, declared, {
    routes: [...found.revisited, ...missing.locations],
    stories: found.stories,
  })
  const read: StoryFinds = await storyLocations(
    page,
    finds.stories.map((story: Chosen<DiscoveredStory>): DiscoveredStory => story.item),
  )
  const discovery: Discovery = discoveryOf(finds, read, declared, crawled.inputs)
  const report: DiscoveryReport = {
    visitedRoutes: found.reachable.map((location: SweepLocation): string => location.location),
    answeredRoutes: [...crawled.credited],
    fragmentRoutes: [...crawled.fragments],
    seededRoutes: seededRoutesOf(crawled.seeded),
    findings: visitedAs(
      [...crawled.findings, ...titleFindings(page, crawled), ...missing.findings, ...read.findings],
      visitor,
    ),
    notes: read.notes,
    problems: [
      ...missing.problems,
      ...problemsOf(crawled),
      ...read.problems,
      ...(problem === undefined ? [] : [problem]),
      ...visitProblems(visitor, found),
      ...(await unprivilegedVisitProblems(visitor, crawled, info)),
    ],
    places: crawled.answered.size + read.loaded,
    locations: discovery.locations.map((location: SweepLocation): string => location.location),
    elapsedMs: Math.round(performance.now() - budget.startedAt),
    scope: scopeRecordOf(scope, finds),
    ...(crawled.probe !== undefined && crawled.endedAt === undefined && { probeRoute: crawled.probe }),
  }
  const isRecorded: boolean =
    wasRecorded(discoveryReportFile(info), report) && wasRecorded(discoveryFile(info), discovery)
  expect(isRecorded, 'discovery could not write its record to the test output directory').toBe(true)
  noticeUncovered(declared, visitor, info)
}
