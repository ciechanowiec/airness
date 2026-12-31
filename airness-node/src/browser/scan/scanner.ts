// The one scanner every browser check runs: the managed sweep's passes, and the helpers a project's own
// specifications call for a state the sweep cannot reach. A page judged through either is judged by the
// same rules, so a story, a signed-in view and a crawled route cannot disagree about what a defect is.
//
// Every verdict is a governance function over measured values. This module measures, and collects what
// the browser reports, and nothing else.
import { AxeBuilder } from '@axe-core/playwright'
import { expect, type Locator, type Page, type Request } from '@playwright/test'
import { type AccessibilityLevels, accessibilityLevels } from '#src/accessibility-levels'
import { movedMessage, PAGE_NOT_STABLE_RULE, reportedText } from '#src/browser/browser-health'
import { LAYOUT_SCAN_VIEWPORTS, measurePage } from '#src/browser/layout/layout'
import { type JudgedPage, judgeLayout, LAYOUT_RULES } from '#src/browser/layout/layout-defects'
import { heldFontFaces } from '#src/browser/layout/layout-fonts'
import type { LayoutSnapshot } from '#src/browser/layout/layout-snapshot'
import { type SettleOutcome, settleForScan } from '#src/browser/settle'
import { hitTargetInPage } from '#src/browser/sweep/interaction/sweep-hit-target'
import { isArray } from '#src/json-shapes'
import { projectSettings } from '#src/project-settings'
import { FOCUS_GUARD_RULE, type FocusArrival, isFocusGuard } from './a11y-focus-guard.js'
import { classifyHitTarget } from './a11y-hit-target.js'
import { findDefiniteIncomplete, undecidedContrastNodes } from './a11y-incomplete.js'
import { type AxeRunOptions, axeRunOptions, TARGET_SIZE_RULE, targetSizeHelp } from './axe-rules.js'
import { axeRulesExcludedAt } from './browser-discovery.js'
import { type DeclaredExemption, staleExemptions, type UsedExemption } from './browser-exemptions.js'
import {
  type BrowserFinding,
  distinctFindings,
  type FindingPlace,
  findingAt,
  findingLine,
  type Viewport,
} from './browser-findings.js'
import {
  instability,
  type PageFinding,
  RESTING_ELEMENT_RULES,
  restingCandidates,
  restingPageFindings,
} from './browser-rules.js'
import { hasMarkedLayerView, unmarkLayerView, VIEW_ROOT_SELECTOR } from './browser-scope.js'
import { STRESS_VIEWPORTS } from './browser-viewports.js'
import { choosePictures } from './picture-choice.js'
import { undecidedContrastFindings } from './sweep-text-contrast.js'

// Collected beside the scan, and read where a sweep pass reads the scan.
export { type HealthReading, healthFindings, lastNavigationIndex } from '#src/browser/page-health'

// The browser names the page functions below call, declared for the reason `settle.ts` records.
declare const requestAnimationFrame: (callback: () => void) => number

interface GuardElement {
  readonly tabIndex: number
  readonly hasAttribute: (name: string) => boolean
  readonly contains: (other: GuardElement) => boolean
  readonly closest: (selector: string) => GuardElement | null
  readonly querySelectorAll: (selector: string) => ArrayLike<GuardElement>
  readonly focus: (options: { readonly preventScroll: boolean }) => void
}

declare const document: {
  readonly activeElement: GuardElement | null
  readonly body: GuardElement
  readonly querySelector: (selector: string) => GuardElement | null
}

/** Every rule the resting scan applies to elements, for judging which exemptions are stale. */
const RESTING_RULES: readonly string[] = [...LAYOUT_RULES, ...RESTING_ELEMENT_RULES]

/** What scanning one place yields. */
export interface PlaceScan extends JudgedPage {
  /** The measurement the findings were judged on, for the outline a failure screenshot draws. */
  readonly snapshot: LayoutSnapshot | undefined
}

/** The engine a page runs in. */
export const engineOf = (page: Page): string => page.context().browser()?.browserType().name() ?? 'chromium'

/** The route path or story a page shows, as a finding names it. */
export const locationOf = (page: Page): string => new URL(page.url()).pathname

const SETTLE_MESSAGES: Readonly<Record<Exclude<SettleOutcome, 'settled'>, string>> = {
  ceiling: 'the page kept changing until the settle ceiling; nothing measured on it can be trusted',
  busy: 'a visible aria-busy="true" region never cleared',
  interrupted: 'the page navigated or closed while it was settling',
}

/**
 * Settle the page, and report a page that did not settle.
 * @param page the page.
 * @param place where it is.
 * @param shouldWaitForMotion whether finite animations must complete before measurement.
 * @returns a finding, or nothing when the page settled.
 */
export const settleFindings = async (
  page: Page,
  place: FindingPlace,
  shouldWaitForMotion: boolean = true,
): Promise<readonly BrowserFinding[]> => {
  const outcome: SettleOutcome = await settleForScan(page, shouldWaitForMotion)
  return outcome === 'settled' ? [] : [findingAt(place, PAGE_NOT_STABLE_RULE, SETTLE_MESSAGES[outcome])]
}

// Two measurements inside one frame read the same layout whatever the page is doing, so the second is
// taken two animation frames after the first: a page that moves between frames shows it.
const nextFramesInPage = async (): Promise<void> => {
  const frame = async (): Promise<void> => {
    await new Promise<void>((resolve: () => void): void => {
      requestAnimationFrame(resolve)
    })
  }
  await frame()
  await frame()
}

const answeredRequests = async (page: Page): Promise<readonly Request[]> => {
  const requests: readonly Request[] = await page.requests()
  return requests.filter((request: Request): boolean => request.existingResponse() !== null)
}

const answeredSince = async (page: Page, before: readonly Request[]): Promise<readonly string[]> => {
  const answered: readonly Request[] = await answeredRequests(page)
  return answered
    .filter((request: Request): boolean => !before.includes(request))
    .map((request: Request): string => `${request.method()} ${new URL(request.url()).pathname}`)
}

/**
 * Measure a settled page twice, and judge it by the resting rules: the layout rules and the resting element rules.
 *
 * Geometry that differs between the two measurements is a finding of its own, and the page is then
 * judged on neither: every other verdict on a page that moves is a coin toss. It names the requests answered
 * between the two, since an answer that changed the page is what a specification has to wait for.
 * @param page the settled page.
 * @param place where it is.
 * @returns the findings, the exemptions used and declared, and the measurement.
 */
export const judgeRestingPlace = async (page: Page, place: FindingPlace): Promise<PlaceScan> => {
  const answeredBefore: readonly Request[] = await answeredRequests(page)
  const first: LayoutSnapshot = await measurePage(page, place.location)
  await page.evaluate(nextFramesInPage)
  const second: LayoutSnapshot = await measurePage(page, place.location)
  const moved: string | undefined = instability(first, second)
  if (moved !== undefined) {
    const answered: readonly string[] = await answeredSince(page, answeredBefore)
    return {
      findings: [findingAt(place, PAGE_NOT_STABLE_RULE, movedMessage(moved, answered))],
      used: [],
      declared: [],
      snapshot: second,
    }
  }
  const judged: JudgedPage = judgeLayout(
    { ...second, fontFaces: heldFontFaces(first.fontFaces, second.fontFaces) },
    place,
    {
      minimumGap: projectSettings.layoutMinimumGap,
      extra: restingCandidates(second),
    },
  )
  return {
    ...judged,
    findings: [
      ...judged.findings,
      ...restingPageFindings(second).map(
        ({ rule, message }: PageFinding): BrowserFinding => findingAt(place, rule, message),
      ),
    ],
    snapshot: second,
  }
}

type AxeRun = Awaited<ReturnType<AxeBuilder['analyze']>>

/** What the findings are read from: the violations of an axe run and what it could not decide. */
export type AxeResults = Pick<AxeRun, 'violations' | 'incomplete'>

// A second copy of axe in the page - a Storybook accessibility addon checking what it rendered - shares
// axe's one-run-at-a-time lock, so a scan started while that copy runs is refused rather than queued.
const AXE_BUSY: string = 'Axe is already running'
export const AXE_BUSY_RETRIES: number = 20
const AXE_BUSY_WAIT_MS: number = 250

/**
 * Run axe, and run it again while a second copy of axe in the page holds axe's one-run-at-a-time lock.
 * @param page the page.
 * @param run one run.
 * @param retries how many more times a refused run is tried.
 * @returns what the run answered.
 */
export const analyzed = async <Results>(page: Page, run: () => Promise<Results>, retries: number): Promise<Results> => {
  try {
    return await run()
  } catch (error: unknown) {
    if (retries <= 0 || !(error instanceof Error && error.message.includes(AXE_BUSY))) {
      throw error
    }
    // eslint-disable-next-line sonarjs/no-fixed-wait-in-tests -- the other axe copy's run lock exposes no event or state to wait on, so the scan backs off between bounded retries
    await page.waitForTimeout(AXE_BUSY_WAIT_MS)
    return await analyzed(page, run, retries - 1)
  }
}

const axeTarget = (target: unknown): string => (isArray(target) ? target.map(String).join(' ') : String(target))

// Focus each element of the reported subtree that Tab can reach, and read where focus rests once the
// page's own focus handlers have run, which a focus guard does synchronously. The focus the page had
// is given back after each one.
const focusArrivalsInPage = (selector: string): readonly FocusArrival[] => {
  const subtree: GuardElement | null = document.querySelector(selector)
  if (subtree === null) {
    return []
  }
  const previous: GuardElement | null = document.activeElement
  return [subtree, ...Array.from(subtree.querySelectorAll('*'))]
    .filter((element: GuardElement): boolean => element.tabIndex >= 0 && !element.hasAttribute('disabled'))
    .map((element: GuardElement): FocusArrival => {
      element.focus({ preventScroll: true })
      const active: GuardElement | null = document.activeElement
      const arrival: FocusArrival = {
        staysInSubtree: active !== null && subtree.contains(active),
        restsOnBody: active === null || active === document.body,
        restsHidden: active?.closest('[aria-hidden="true"]') !== null,
      }
      previous?.focus({ preventScroll: true })
      return arrival
    })
}

// A subtree named by more than one selector lies inside a frame or a shadow root the probe cannot
// address from the document, so it stays reported.
const isFocusGuardAt = async (page: Page, target: unknown): Promise<boolean> =>
  isArray(target) &&
  target.length === 1 &&
  typeof target[0] === 'string' &&
  isFocusGuard(await page.evaluate(focusArrivalsInPage, target[0]))

type AxeViolation = AxeResults['violations'][number]
type AxeNode = AxeViolation['nodes'][number]

// A pointer cannot reach what the visually-hidden pattern clips to a pixel, such as a skip link waiting for
// focus, so it is no target to size. axe measures its box all the same, and with the spacing allowance off
// nothing excuses it; the hit-target classification the hover pass trusts decides instead.
const isVisuallyHiddenAt = async (page: Page, target: unknown): Promise<boolean> => {
  if (!(isArray(target) && target.length === 1 && typeof target[0] === 'string')) {
    return false
  }
  const element: Locator = page.locator(target[0]).first()
  return (
    (await element.count()) > 0 &&
    classifyHitTarget(await element.evaluate(hitTargetInPage)).verdict === 'visually-hidden'
  )
}

const isExcusedAt = async (page: Page, rule: string, target: unknown): Promise<boolean> => {
  if (rule === FOCUS_GUARD_RULE) {
    return await isFocusGuardAt(page, target)
  }
  return rule === TARGET_SIZE_RULE && (await isVisuallyHiddenAt(page, target))
}

const reportedNodes = async (page: Page, violation: AxeViolation): Promise<readonly AxeNode[]> => {
  if (violation.id !== FOCUS_GUARD_RULE && violation.id !== TARGET_SIZE_RULE) {
    return violation.nodes
  }
  const excused: readonly boolean[] = await Promise.all(
    violation.nodes.map(async (node: AxeNode): Promise<boolean> => await isExcusedAt(page, violation.id, node.target)),
  )
  return violation.nodes.filter((_node: AxeNode, index: number): boolean => excused[index] !== true)
}

// The levels the project holds the two costly rules to, which every scan of the sweep measures at.
const LEVELS: AccessibilityLevels = accessibilityLevels(projectSettings)

const helpOf = (violation: AxeViolation): string =>
  (violation.id === TARGET_SIZE_RULE ? targetSizeHelp(LEVELS) : undefined) ?? violation.help

/**
 * The findings of one axe run, one per violating element.
 * @param page the page it ran in.
 * @param place where it is.
 * @param results what the run answered.
 * @param reach whether a text whose contrast axe left open may be scrolled into view to be shot: a page scan may, a
 * probe of a control the pointer rests on may not.
 * @param reach.mayScroll whether the page may be scrolled.
 * @returns the findings, among them the texts the pixels beneath them show to contrast too little.
 */
export const findingsOf = async (
  page: Page,
  place: FindingPlace,
  results: AxeResults,
  reach: { readonly mayScroll: boolean },
): Promise<readonly BrowserFinding[]> => {
  const reported: readonly (readonly AxeNode[])[] = await Promise.all(
    results.violations.map(
      async (violation: AxeViolation): Promise<readonly AxeNode[]> => await reportedNodes(page, violation),
    ),
  )
  return [
    ...results.violations.flatMap((violation: AxeViolation, index: number): readonly BrowserFinding[] =>
      (reported[index] ?? []).map(
        (node: AxeNode): BrowserFinding =>
          findingAt(
            place,
            `axe:${violation.id}`,
            `${helpOf(violation)}: ${axeTarget(node.target)} - ${reportedText(node.failureSummary ?? '')}`,
          ),
      ),
    ),
    ...findDefiniteIncomplete(results.incomplete).map(
      (message: string): BrowserFinding => findingAt(place, 'axe:incomplete', message),
    ),
    ...(await undecidedContrastFindings(page, place, undecidedContrastNodes(results.incomplete), {
      level: LEVELS.contrast,
      mayScroll: reach.mayScroll,
    })),
  ]
}

/**
 * The axe scan of a page as findings, one per violating element.
 * @param page the settled page.
 * @param place where it is.
 * @param build narrows the builder, for a scan of one rule or one element.
 * @returns the findings.
 */
export const axeFindings = async (
  page: Page,
  place: FindingPlace,
  build: (builder: AxeBuilder) => AxeBuilder = (builder: AxeBuilder): AxeBuilder => builder,
): Promise<readonly BrowserFinding[]> => {
  // The options go in first and whole: the builder's `options` replaces what it held, and its
  // `disableRules` empties the rule switches before writing its own, so either applied after the other
  // would drop the rules this harness turns on. The narrowing a caller adds keeps them.
  const options: AxeRunOptions = axeRunOptions(axeRulesExcludedAt(place.location), LEVELS)
  const builder: AxeBuilder = build(new AxeBuilder({ page }).options(options))
  return await findingsOf(
    page,
    place,
    await analyzed(page, async (): Promise<AxeRun> => await builder.analyze(), AXE_BUSY_RETRIES),
    { mayScroll: true },
  )
}

/** The findings of every place one page was scanned at, with the exemptions they used and declared. */
interface PageScan {
  readonly findings: readonly BrowserFinding[]
  readonly used: readonly UsedExemption[]
  readonly declared: readonly DeclaredExemption[]
}

/**
 * Whether a viewport is one the axe scans and the text-stress passes run at.
 * @param viewport the viewport.
 * @returns true for the phone and desktop viewports.
 */
export const isStressViewport = (viewport: Viewport): boolean =>
  STRESS_VIEWPORTS.some(
    (stress: Viewport): boolean => stress.width === viewport.width && stress.height === viewport.height,
  )

const placeOf = (page: Page, viewport: Viewport, state: string): FindingPlace => ({
  location: locationOf(page),
  state,
  engine: engineOf(page),
  viewport,
})

/**
 * Scan a page in place at every required viewport, then restore its viewport.
 *
 * What a project's own specification calls on a state the sweep cannot reach. The page is resized
 * rather than reloaded, so the state the specification drove it into is what is judged. A trusted stack
 * layer may identify the view's content roots, leaving its framework's frame outside that scan.
 * @param page the page, on the route and in the state to judge.
 * @param shouldRunAxe whether to run axe as well, at the phone and desktop viewports.
 * @returns every finding, stale exemptions included.
 */
export const scanPageInPlace = async (page: Page, shouldRunAxe: boolean): Promise<readonly BrowserFinding[]> => {
  const isView: boolean = await hasMarkedLayerView(page)
  try {
    return await scanMarkedPage(page, shouldRunAxe, isView)
  } finally {
    await unmarkLayerView(page)
  }
}

const scanMarkedPage = async (
  page: Page,
  shouldRunAxe: boolean,
  isView: boolean,
): Promise<readonly BrowserFinding[]> => {
  const original: Viewport | null = page.viewportSize()
  const scans: readonly PageScan[] = await LAYOUT_SCAN_VIEWPORTS.reduce(
    async (earlier: Promise<readonly PageScan[]>, viewport: Viewport): Promise<readonly PageScan[]> => {
      const done: readonly PageScan[] = await earlier
      await page.setViewportSize(viewport)
      await choosePictures(page, engineOf(page))
      const place: FindingPlace = placeOf(page, viewport, 'resting')
      const unsettled: readonly BrowserFinding[] = await settleFindings(page, place)
      const judged: PlaceScan = await judgeRestingPlace(page, place)
      const axe: readonly BrowserFinding[] =
        shouldRunAxe && isStressViewport(viewport)
          ? await axeFindings(
              page,
              place,
              (builder: AxeBuilder): AxeBuilder => (isView ? builder.include(VIEW_ROOT_SELECTOR) : builder),
            )
          : []
      return [...done, { ...judged, findings: [...unsettled, ...judged.findings, ...axe] }]
    },
    Promise.resolve<readonly PageScan[]>([]),
  )
  if (original !== null) {
    await page.setViewportSize(original)
  }
  return distinctFindings([
    ...scans.flatMap((scan: PageScan): readonly BrowserFinding[] => scan.findings),
    ...staleExemptions(
      scans.flatMap((scan: PageScan): readonly DeclaredExemption[] => scan.declared),
      scans.flatMap((scan: PageScan): readonly UsedExemption[] => scan.used),
      RESTING_RULES,
      engineOf(page),
    ),
  ])
}

/**
 * Measure the page as it stands at every required viewport, and report what is wrong with its layout,
 * text and media.
 *
 * The page is resized in place rather than reloaded, so whatever state a spec drove it into - a
 * signed-in view, an open dialog - is what gets measured. Its viewport is restored afterwards.
 * @param page the page to measure, already on the route and in the state to judge.
 * @returns one line per defect, empty when there is none.
 */
export const layoutDefectsOf = async (page: Page): Promise<readonly string[]> => {
  const findings: readonly BrowserFinding[] = await scanPageInPlace(page, false)
  return findings.map((finding: BrowserFinding): string => findingLine(finding))
}

/**
 * Fail the calling test when the page has a layout, text or media defect at any required viewport.
 *
 * Call it in a project's own specification for a page the sweep cannot reach - one behind a sign-in,
 * or one whose address exists only once a record does - after driving the page into the state to judge.
 * @param page the page to measure.
 * @returns nothing; it fails the test with one line per defect.
 */
export const expectNoLayoutDefects = async (page: Page): Promise<void> => {
  expect(await layoutDefectsOf(page), `layout defects on ${locationOf(page)}`).toEqual([])
}
