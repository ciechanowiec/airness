// Runs every pass of the sweep on a page only a project's own specification reaches, in the session the specification
// holds. Each pass visits the page's address in a context of its own, as it visits a page the sweep reached, so the
// page the specification drives stays as it is. Which pages are judged so is decided in `project-scan-policy`.
import {
  type Browser,
  type BrowserContext,
  type BrowserContextOptions,
  type Page,
  type Request,
  type Response,
  type TestInfo,
  test,
} from '@playwright/test'
import { ITEM_LIMIT_RULE, itemLimitMs } from '#src/browser/browser-run'
import type { DeclaredRoute } from '#src/browser/routes/route-map'
import { type BrowserFinding, distinctFindings, findingAt } from '#src/browser/scan/browser-findings'
import { contextOptionsOf } from '#src/browser/scan/reopening-options'
import { isPageTypeJudged, recordPageTypeScan } from '#src/browser/scan/scan-evidence'
import { settleForScan } from '#src/browser/settle'
import { onFreshStack } from '#src/browser/sweep/fresh-stack'
import { dialogReflowSteps } from '#src/browser/sweep/interaction/sweep-dialog-reflow'
import { disclosureSteps } from '#src/browser/sweep/interaction/sweep-disclosures'
import { interactionSteps } from '#src/browser/sweep/interaction/sweep-interaction'
import { textStressSteps, widthSteps } from '#src/browser/sweep/interaction/sweep-reflow'
import { darkSteps, restingSteps } from '#src/browser/sweep/interaction/sweep-resting'
import { scrollingSteps } from '#src/browser/sweep/interaction/sweep-scrolling'
import { shortViewportSteps } from '#src/browser/sweep/interaction/sweep-short-viewport'
import { extendTimeout } from '#src/browser/sweep/story/playwright-turns'
import { pageLocation, readPageFacts } from '#src/browser/sweep/sweep-page-facts'
import { noticeLine } from '#src/browser/sweep/sweep-progress'
import {
  type DiscoveryReport,
  discoveryReports,
  type SweepLocation,
  type Visit,
} from '#src/browser/sweep/sweep-records'
import { renderingSteps } from '#src/browser/sweep/sweep-rendering'
import { unopenedAnswer } from '#src/browser/sweep/sweep-seeds'
import { guardNetwork, isChromium, origin, type PageStep, placeAt, preparePage } from '#src/browser/sweep/sweep-shared'
import type { Visitor } from '#src/browser/sweep/sweep-visitors'
import { touchSteps } from '#src/browser/sweep/touch/sweep-tap'
import { withinLimit } from '#src/deadline'
import { hasHeldWrite, holdWrites } from './held-writes.js'
import { answeredFor, isSweptType, pageTypeOf, shownTypeOf } from './project-scan-policy.js'

/** What a project says of its pages. */
export interface ProjectRoutes {
  readonly declared: readonly DeclaredRoute[]
  /** Whether the sweep leaves a path to others, such as the admin panel of a framework. */
  readonly isSkipped: (path: string) => boolean
}

/** The passes that share one kind of window, and what that window is. */
interface Window {
  readonly options: BrowserContextOptions
  readonly steps: readonly PageStep[]
}

const readyPage = async (page: Page): Promise<void> => {
  await holdWrites(page.context())
  await guardNetwork(page.context())
  await preparePage(page)
}

// The windows the shipped specification opens its passes in: a desktop, a touch phone, and a desktop zoomed to 200%.
const windowsOf = (location: SweepLocation, known: readonly string[]): readonly Window[] => [
  {
    options: {},
    steps: [
      ...restingSteps(location),
      ...interactionSteps(location, known),
      ...disclosureSteps(location),
      ...textStressSteps(location),
      ...widthSteps(location),
      ...dialogReflowSteps(location),
      ...renderingSteps(location),
      ...darkSteps(location),
    ],
  },
  {
    options: { hasTouch: true, isMobile: true },
    steps: [...scrollingSteps(location), ...touchSteps(location, readyPage)],
  },
  { options: { deviceScaleFactor: 2 }, steps: shortViewportSteps(location) },
]

const MS_PER_SECOND: number = 1000

const stepLimitMs = (step: PageStep): number => itemLimitMs(step.pass, step.units)

const unfinished = (page: Page, location: SweepLocation, step: PageStep): BrowserFinding =>
  findingAt(
    placeAt(page, location, undefined, step.pass),
    ITEM_LIMIT_RULE,
    `the ${step.pass} pass did not finish on this page within ` +
      `${String(stepLimitMs(step) / MS_PER_SECOND)}s, so neither it nor ` +
      'a pass after it in the same window was judged',
  )

/** The page as a pass visits it, and its type as the run prints it. */
interface ScannedPage {
  readonly location: SweepLocation
  readonly shown: string
}

// One pass after another, until one does not finish: its page is still busy and would hold up every pass after it.
const judgedSteps = async (
  page: Page,
  { location, shown }: ScannedPage,
  steps: readonly PageStep[],
): Promise<readonly BrowserFinding[]> => {
  const [step, ...rest] = steps
  if (step === undefined) {
    return []
  }
  const earlier: readonly Request[] = await page.requests()
  const visit: Visit | undefined = await onFreshStack(
    async (): Promise<Visit | undefined> => await withinLimit(step.visit(page), stepLimitMs(step)),
  )
  if (visit === undefined) {
    return [unfinished(page, location, step)]
  }
  for (const note of visit.notes) {
    console.info(noticeLine(note.split(location.location).join(shown)))
  }
  const answered: readonly BrowserFinding[] = answeredFor(visit.findings, await hasHeldWrite(page, earlier))
  return [...answered, ...(await judgedSteps(page, { location, shown }, rest))]
}

const inWindow = async <Result>(
  browser: Browser,
  options: BrowserContextOptions,
  use: (page: Page) => Promise<Result>,
): Promise<Result> => {
  // Playwright fills in what is missing here from the specification, which may emulate a phone of its own.
  const context: BrowserContext = await browser.newContext({ hasTouch: false, isMobile: false, ...options })
  try {
    const page: Page = await context.newPage()
    await readyPage(page)
    return await use(page)
  } finally {
    await context.close()
  }
}

/** What opening the page's address again came to: the page, as a pass visits it, or why it did not open. */
type Reopened = { readonly location: SweepLocation } | { readonly unopened: string }

const reopened = async (page: Page, url: string, shownAt: (path: string) => string): Promise<Reopened> => {
  const response: Response | null = await page.goto(url)
  // A page may forward itself by script once it has loaded.
  await settleForScan(page)
  const landed: URL = new URL(page.url())
  const unopened: string | undefined = unopenedAnswer(
    response?.status(),
    page.url() === url,
    landed.origin === origin ? shownAt(landed.pathname) : `${landed.protocol}//${landed.host}`,
  )
  if (unopened !== undefined) {
    return { unopened }
  }
  return { location: pageLocation(url, await readPageFacts(page)) }
}

const everyPass = async (
  browser: Browser,
  options: BrowserContextOptions,
  windows: readonly Window[],
  scanned: ScannedPage,
): Promise<readonly BrowserFinding[]> => {
  const limitMs: number = windows
    .flatMap((window: Window): readonly PageStep[] => window.steps)
    .reduce((total: number, step: PageStep): number => total + stepLimitMs(step), 0)
  extendTimeout(test.info(), limitMs)
  return await windows.reduce(
    async (earlier: Promise<readonly BrowserFinding[]>, window: Window): Promise<readonly BrowserFinding[]> => [
      ...(await earlier),
      ...(await inWindow(
        browser,
        { ...options, ...window.options },
        async (page: Page): Promise<readonly BrowserFinding[]> => await judgedSteps(page, scanned, window.steps),
      )),
    ],
    Promise.resolve<readonly BrowserFinding[]>([]),
  )
}

// The paths the passes know, or nothing where the page is none the sweep could have visited: another origin's, one the
// sweep skips, one whose type it visited, or one a specification run without the sweep scans.
const knownPaths = (page: Page, info: TestInfo, routes: ProjectRoutes): readonly string[] | undefined => {
  const url: URL = new URL(page.url())
  const visited: readonly string[] = discoveryReports(info).flatMap(
    ([, report]: readonly [Visitor, DiscoveryReport]): readonly string[] => report.visitedRoutes,
  )
  const isLeftOut: boolean =
    visited.length === 0 || !isChromium(page) || url.origin !== origin || routes.isSkipped(url.pathname)
  return isLeftOut || isSweptType(routes.declared, visited, url.pathname) ? undefined : visited
}

/**
 * Judge the page a specification scans by every pass of the sweep, where the sweep visited no page of its type and no
 * earlier scan of this run did so. A page its address does not open again, such as one a used token opened, is left
 * with its scan at rest, and the run says so.
 * @param page the page, which is left as it is.
 * @param routes what the project says of its pages.
 * @returns every finding of the passes; none where they have nothing to add.
 */
export const everyPassFindings = async (page: Page, routes: ProjectRoutes): Promise<readonly BrowserFinding[]> => {
  const info: TestInfo = test.info()
  const browser: Browser | null = page.context().browser()
  const known: readonly string[] | undefined = knownPaths(page, info, routes)
  const url: string = page.url()
  const { pathname }: URL = new URL(url)
  const type: string = pageTypeOf(routes.declared, pathname)
  const { outputDir }: TestInfo['project'] = info.project
  if (browser === null || known === undefined || isPageTypeJudged(outputDir, type)) {
    return []
  }
  const shownAt = (path: string): string => shownTypeOf(routes.declared, known, path)
  const shown: string = shownAt(pathname)
  const options: BrowserContextOptions = {
    ...contextOptionsOf(info.project.use),
    storageState: await page.context().storageState(),
  }
  const again: Reopened = await inWindow(
    browser,
    options,
    async (opened: Page): Promise<Reopened> => await reopened(opened, url, shownAt),
  )
  if ('unopened' in again) {
    recordPageTypeScan(outputDir, { type, shown, unopened: again.unopened })
    console.info(
      noticeLine(`a page of ${shown} ${again.unopened} when it was opened again, so it is judged at rest alone`),
    )
    return []
  }
  recordPageTypeScan(outputDir, { type, shown })
  return distinctFindings(
    await everyPass(browser, options, windowsOf(again.location, known), {
      location: again.location,
      shown,
    }),
  )
}
