// What the shipped browser sweep cannot know about the project it runs in, and the scans a project's own
// specifications share with it.
//
// The sweep is a managed file, byte-identical in every consumer, so this module is the whole of its
// configuration surface. The first two entries are one-directional: a project may add a route prefix
// the crawl must not follow and may lower the route ceiling, and can do neither in the other
// direction.
//
// The rules are not configuration at all. They live in the pure policy modules, where a spec exercises
// them against captured axe output, probe shapes and layout snapshots no browser has to produce on
// demand, and they are re-exported here because the sweep imports through one entry point.
//
// The scans are a third kind again: I/O the sweep cannot do without and cannot keep to itself. They are
// here rather than in the pure policy modules because that package forbids I/O, and here rather than
// inside the sweep because a project has to write its own scans for the pages the crawl cannot discover
// - an unlinked page, a state a specification drives, a second role, a custom admin view - and two
// definitions of a scan would drift. `expectSweptPage` runs both of the sweep's resting scans, and
// every other pass where the sweep visited no page of its type, so one call covers such a page. The pages
// behind a sign-in need no scan of their own: `saveSweepSession` hands the sweep the session a project's
// sign-in setup made, and the sweep visits the application in it as well.

export { LAYOUT_SCAN_VIEWPORTS } from '#src/browser/layout/layout'
export { type SettleOutcome, settleForScan } from '#src/browser/settle'
export type {
  HitTargetClassification,
  HitTargetProbe,
  HitTargetVerdict,
} from './a11y-hit-target.js'
export { classifyHitTarget } from './a11y-hit-target.js'
export { findDefiniteIncomplete } from './a11y-incomplete.js'
export { expectPerceivable } from './perceivable.js'
export { expectNoLayoutDefects, layoutDefectsOf } from './scanner.js'

import { type Dirent, existsSync, readdirSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { AxeBuilder } from '@axe-core/playwright'
import { type APIResponse, expect, type Page, type Request, type Response, type TestInfo, test } from '@playwright/test'
import { accessibilityLevels } from '#src/accessibility-levels'
import { type NotFoundBoundary, notFoundBoundaries } from '#src/browser/routes/not-found-routes'
import { findUnsweptRoutes, type UnsweptRoute } from '#src/browser/routes/route-coverage'
import { isSkippedRoute } from '#src/browser/routes/route-exclusions'
import { inventoryRoutes } from '#src/browser/routes/route-inventory'
import { appRootOf, type DeclaredRoute, declaredRoutesOf } from '#src/browser/routes/route-map'
import { everyPassFindings } from '#src/browser/sweep/project-scan/project-scan'
import {
  authorizationProblems,
  SIGN_IN_SETUP,
  sessionFileOf,
  UNPRIVILEGED_SETUP,
} from '#src/browser/sweep/sweep-visitors'
import { saveUnprivilegedAuthorization } from '#src/browser/sweep/unprivileged-session'
import { projectSettings } from '#src/project-settings'
import { findDefiniteIncomplete } from './a11y-incomplete.js'
import type { SpecSource } from './axe-coverage.js'
import { type AxeRunOptions, axeRunOptions } from './axe-rules.js'
import { type BrowserFinding, findingLine } from './browser-findings.js'
import {
  FRAGMENT_SELECTOR,
  type FragmentAnswer,
  type FragmentVerdict,
  fragmentUrls,
  judgeFragments,
  observedFragments,
  type PageRequest,
} from './htmx-fragments.js'
import { scanInOtherEngines } from './other-engines.js'
import { silentRefusals } from './refused-forms.js'
import { contextOptionsOf } from './reopening-options.js'
import { recordCompletedScan } from './scan-evidence.js'
import { lastNavigationIndex, locationOf, scanPageInPlace } from './scanner.js'

export const SKIPPED_ROUTE_PREFIXES: readonly string[] = projectSettings.accessibilitySkipRoutes

/** Whether the configured sweep excludes this path. Shared with its completeness check. */
export const isSkippedSweepRoute = (route: string): boolean =>
  isSkippedRoute(route, SKIPPED_ROUTE_PREFIXES, projectSettings.accessibilityCustomSkipRoutes)

export const MAX_SWEEP_ROUTES: number = projectSettings.accessibilityRouteBudget

/** What axe answers, taken from the builder's own surface rather than from a transitive package. */
export type AxeResults = Awaited<ReturnType<AxeBuilder['analyze']>>

/**
 * An axe builder covering the complete document, including dialogs and application portals, with the
 * sweep's own rule set: axe's defaults plus the AAA, target-size and experimental rules it turns on, the target
 * size and the contrast of text measured at the levels the project holds them to, AA unless it raised one.
 *
 * Narrow it with `include`, `exclude` or `withRules`. Calling its `options` or `disableRules` replaces
 * the rule set rather than adding to it.
 * @param page the page to scan.
 * @returns a builder without selector restrictions.
 */
export const scopedAxe = (page: Page): Promise<AxeBuilder> => {
  const options: AxeRunOptions = axeRunOptions([], accessibilityLevels(projectSettings))
  return Promise.resolve(new AxeBuilder({ page }).options(options))
}

// axe answers in three buckets. `incomplete` means "the check ran and could not decide", and an EXACTLY
// equal foreground and background is filed there rather than as a violation, because axe reads two
// identical colours as text hidden on purpose and defers to a human. `findDefiniteIncomplete` picks out
// only the entries that need no human - see its own module for why the list is one key long.
/**
 * Fail the calling test on an axe violation or a definite defect axe filed as undecided.
 * @param scan the axe result.
 * @param label what was scanned, for the failure message.
 */
export const expectNoAxeDefects = (scan: AxeResults, label: string): void => {
  expect(scan.violations, label).toEqual([])
  expect(findDefiniteIncomplete(scan.incomplete), `${label} (undecidable-but-definite)`).toEqual([])
}

/**
 * Run the sweep's resting scan on a page: axe, and the layout, text and media rules at every viewport.
 *
 * The one call a project's own specification needs for a page the crawl cannot reach. The route
 * coverage check reads it as evidence of both scans. The page is resized in place rather than reloaded,
 * so the state the specification drove it into is what is judged. Its address is then opened again beside it: to send
 * each form htmx posts and have it refused, and, where the run covers every engine, to judge its layout in the others.
 * Where the sweep visited no page of its type, every pass of the sweep judges that address too, once in the run.
 * @param page the page, already on the route and in the state to judge.
 * @returns nothing; it fails the test with one line per defect.
 */
export const expectSweptPage = async (page: Page): Promise<void> => {
  const url: string = page.url()
  // Read before the scan too: the page keeps only its latest requests, and one that polls would push out the first.
  const loaded: readonly FragmentAnswer[] = await loadedFragments(page)
  const scanned: readonly BrowserFinding[] = [
    ...(await scanPageInPlace(page, true)),
    ...(await silentRefusals(page, contextOptionsOf(test.info().project.use))),
    ...(await scanInOtherEngines(page)),
    ...(await everyPassFindings(page, { declared: declaredRoutes(), isSkipped: isSkippedSweepRoute })),
  ]
  const findings: readonly string[] = scanned.map((finding: BrowserFinding): string => findingLine(finding))
  expect(findings, `defects on ${locationOf(page)}`).toEqual([])
  expect(page.url(), 'the page changed address during its scan').toBe(url)
  const fragments: FragmentVerdict = await requestedFragments(page, await fragmentValues(page), [
    ...loaded,
    ...(await loadedFragments(page)),
  ])
  expect(fragments.problems, `htmx fragments of ${locationOf(page)}`).toEqual([])
  const info: TestInfo = test.info()
  recordCompletedScan(info.project.outputDir, info.testId, url)
  for (const fragment of fragments.credited) {
    recordCompletedScan(info.project.outputDir, info.testId, new URL(fragment, url).href, 'fragment')
  }
}

/** What signs an account in beside the cookies its page holds. */
export interface SweepSessionOptions {
  /**
   * The value of the Authorization header that signs a request in, for an application that knows its callers by that
   * header rather than by a cookie. Only the unprivileged sign-in setup hands one over: its account is asked by
   * requests alone, while a page the sweep opens would send the header to every origin it loads from.
   */
  readonly authorization?: string
}

/**
 * Hand the sweep the session the page is signed in with, so it visits the application signed in as well.
 *
 * The one call the project's sign-in setup, `tests/e2e/sign-in.setup.ts`, makes after it signed in as the
 * account that may open the most pages. Every pass then judges, in every engine, the pages that account
 * reaches and a visitor without it does not, and the pages whose structure signing in changes. The unprivileged
 * sign-in setup, `tests/e2e/unprivileged-sign-in.setup.ts`, makes the same call after it signed in as the account
 * that may do least, and every page the first account opened is then asked again as that one.
 * @param page the page, signed in.
 * @param options what signs the account in beside the page's cookies.
 * @returns nothing; the session is written where the sweep opens it.
 */
export const saveSweepSession = async (page: Page, options: SweepSessionOptions = {}): Promise<void> => {
  const info: TestInfo = test.info()
  const setup: string = path.relative(process.cwd(), info.file).split(path.sep).join('/')
  const file: string | undefined = sessionFileOf(setup, info.project.outputDir)
  expect(
    file,
    `saveSweepSession is called from ${SIGN_IN_SETUP} or ${UNPRIVILEGED_SETUP}, which the sweep runs before it visits`,
  ).toBeDefined()
  expect(authorizationProblems(setup, options.authorization), 'the sign-in the setup hands over').toEqual([])
  if (file !== undefined) {
    await page.context().storageState({ path: file })
  }
  if (setup === UNPRIVILEGED_SETUP) {
    saveUnprivilegedAuthorization(info.project.outputDir, options.authorization)
  }
}

/**
 * The `hx-get` values the page renders, in either spelling.
 * @param page the page.
 * @returns the values, as rendered.
 */
export const fragmentValues = async (page: Page): Promise<readonly string[]> =>
  await page
    .locator(FRAGMENT_SELECTOR)
    .evaluateAll((elements: readonly (HTMLElement | SVGElement)[]): string[] =>
      elements.map(
        (element: HTMLElement | SVGElement): string => element.getAttribute('hx-get') ?? element.dataset['hxGet'] ?? '',
      ),
    )

const answerOf = async (page: Page, url: string): Promise<FragmentAnswer> => {
  try {
    const response: APIResponse<unknown> = await page.request.get(url, {
      headers: { 'HX-Request': 'true', 'HX-Current-URL': page.url() },
      maxRedirects: 0,
      failOnStatusCode: false,
    })
    return { url, status: response.status(), contentType: response.headers()['content-type'] }
  } catch {
    return { url, status: 0, contentType: undefined }
  }
}

const pageRequestOf = (request: Request): PageRequest => {
  const response: Response | null = request.existingResponse()
  return {
    url: request.url(),
    method: request.method(),
    headers: request.headers(),
    isRedirected: request.redirectedFrom() !== null,
    status: response?.status(),
    contentType: response?.headers()['content-type'],
  }
}

/**
 * What the fragments htmx requested since the page's last navigation answered, whether or not the element that named
 * each still stands in the page.
 * @param page the page.
 * @returns the answer of each distinct fragment address on the page's origin.
 */
export const loadedFragments = async (page: Page): Promise<readonly FragmentAnswer[]> => {
  const requests: readonly Request[] = await page.requests()
  return observedFragments(
    requests
      .slice(lastNavigationIndex(page, requests) + 1)
      .map((request: Request): PageRequest => pageRequestOf(request)),
    new URL(page.url()).origin,
  )
}

/**
 * Request the fragments a page names, as htmx would, in the page's own session: a fragment behind a sign-in is
 * reached with the specification's signed-in context, and a redirect is not followed, so a sign-in form never
 * stands in for the fragment. One htmx has already requested on the page is judged by what it answered there.
 * @param page the page, whose origin and session the requests use.
 * @param values the `hx-get` values the page renders.
 * @param loaded what the fragments htmx requested on the page answered, as `loadedFragments` reads them.
 * @returns the verdict over every distinct fragment on the page's origin.
 */
export const requestedFragments = async (
  page: Page,
  values: readonly string[],
  loaded: readonly FragmentAnswer[],
): Promise<FragmentVerdict> => {
  const answered: ReadonlySet<string> = new Set<string>(loaded.map((answer: FragmentAnswer): string => answer.url))
  const urls: readonly string[] = fragmentUrls(values, page.url(), new URL(page.url()).origin).filter(
    (url: string): boolean => !answered.has(url),
  )
  return judgeFragments([
    ...loaded,
    ...(await Promise.all(urls.map(async (url: string): Promise<FragmentAnswer> => await answerOf(page, url)))),
  ])
}

// What the sweep cannot work out from inside the browser: which pages this project declares.
//
// The crawl knows what it reached. Only the file tree knows what exists, so the completeness check
// needs both, and reading the tree is I/O - which is why the walk is here and every DECISION it feeds
// is in the pure policy modules, where a coverage floor measures it. What follows is a directory walk
// and two file reads; which file is a route file, and what address it answers at, are not decided
// here.
//
// This is a function rather than the module-scope constants above it, and that is load-bearing.
// `@airness/node/a11y` is imported by a project's own specs too - that is why `settleForScan` lives here -
// and a recursive walk evaluated at import time would run once per spec module, in every worker.

// Where a project's own code can be. Walking from the member root would descend into `node_modules`
// and `.next`, which are large, and into `dist`, which holds a compiled copy of the same routes.
const WALKED_ROOTS: readonly string[] = ['src', 'tests']

// The extensions a route file or a specification can have. Filtering here rather than in the rule
// keeps the corpus small; the rule still decides what a `page.tsx` means.
const READ_EXTENSIONS: readonly string[] = ['.ts', '.tsx', '.jsx', '.js', '.mdx']

/** Where a project's specifications live, which is an Airness convention rather than a setting. */
const SPEC_ROOT: string = 'tests/'

const filesUnder = (root: string, relative: string): readonly string[] => {
  const entries: readonly Dirent[] = readdirSync(path.join(root, relative), {
    withFileTypes: true,
  })
  return entries.flatMap((entry: Dirent): readonly string[] => {
    // Forward slashes throughout, because the rules receive these paths as addresses-in-waiting and a
    // backslash from a Windows walk would split into segments nothing matches.
    const child: string = relative === '' ? entry.name : `${relative}/${entry.name}`
    if (entry.isDirectory()) {
      return filesUnder(root, child)
    }
    return READ_EXTENSIONS.some((extension: string): boolean => child.endsWith(extension)) ? [child] : []
  })
}

const projectFiles = (root: string): readonly string[] =>
  WALKED_ROOTS.flatMap((walked: string): readonly string[] =>
    existsSync(path.join(root, walked)) ? filesUnder(root, walked) : [],
  )

const readSpecs = (root: string, paths: readonly string[]): readonly SpecSource[] =>
  paths
    .filter((file: string): boolean => file.startsWith(SPEC_ROOT))
    .map(
      (file: string): SpecSource => ({
        path: file,
        source: readFileSync(path.join(root, file), 'utf8'),
      }),
    )

// The routes of the application: its app directory's, or, for an application this member serves without one,
// such as a Java web application, the inventory its build wrote. Undefined when neither declares any.
const appRoutes = (paths: readonly string[]): readonly DeclaredRoute[] | undefined => {
  const appRoot: string | undefined = appRootOf(paths)
  return appRoot === undefined ? inventoryRoutes(process.env) : declaredRoutesOf(paths, appRoot)
}

/**
 * The routes this project declares, for grouping crawled routes by template.
 * @returns every declared route, or none when the member declares no application routes.
 */
export const declaredRoutes = (): readonly DeclaredRoute[] => appRoutes(projectFiles(process.cwd())) ?? []

/** Authored error boundaries that belong to the public browser sweep. */
export const declaredNotFoundBoundaries = (): readonly NotFoundBoundary[] => {
  const paths: readonly string[] = projectFiles(process.cwd())
  const appRoot: string | undefined = appRootOf(paths)
  return appRoot === undefined
    ? []
    : notFoundBoundaries(paths, appRoot).filter(
        (boundary: NotFoundBoundary): boolean => !isSkippedSweepRoute(boundary.route),
      )
}

/** What the sweep reached, which the pages it did not cover are read against. */
export interface SweptRoutes {
  /** The addresses the crawl reached and scanned. */
  readonly visitedRoutes: readonly string[]
  /** The addresses credited for answering, permanently forwarding ones included. */
  readonly answeredRoutes: readonly string[]
  /** The addresses completed project scans reached, when the run's teardown reads them. */
  readonly completedRoutes?: readonly string[]
  /** The htmx fragments the crawl requested that rendered. */
  readonly fragmentRoutes?: readonly string[]
  /** Per inventory route requested with no link to it, what each visitor's request came to when it did not cover it. */
  readonly seedAnswers?: ReadonlyMap<string, readonly string[]>
}

/**
 * The pages this project declares that the sweep did not cover, each with what to do about it.
 *
 * Answers with nothing when the member declares no application routes at all, neither an app directory nor
 * a route inventory, which is the honest result for a package without pages rather than a claim that its
 * pages are covered.
 * @param swept what the sweep reached.
 * @returns one sentence per uncovered page, ready to be shown as a failure.
 */
export const unsweptRoutes = (swept: SweptRoutes): readonly string[] => {
  const root: string = process.cwd()
  const paths: readonly string[] = projectFiles(root)
  const declared: readonly DeclaredRoute[] | undefined = appRoutes(paths)
  if (declared === undefined) {
    return []
  }
  const specs: readonly SpecSource[] = readSpecs(root, paths)
  return findUnsweptRoutes({
    declaredRoutes: declared,
    visitedRoutes: swept.visitedRoutes,
    answeredRoutes: swept.answeredRoutes,
    fragmentRoutes: swept.fragmentRoutes ?? [],
    skippedPrefixes: SKIPPED_ROUTE_PREFIXES,
    customSkippedPrefixes: projectSettings.accessibilityCustomSkipRoutes,
    specs,
    everyFile: specs,
    completedRoutes: swept.completedRoutes,
    seedAnswers: swept.seedAnswers,
  }).map((unswept: UnsweptRoute): string => `${unswept.file} [${unswept.rule}] ${unswept.reason}`)
}
