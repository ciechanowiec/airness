// The sweep's reflow passes: the WCAG 1.4.12 spacing and 1.4.4 resize stresses, and the width sweep
// that reports each reflow defect with the exact widths it holds at. Both judge a page as an earlier step
// left it, so the dialog reflow pass runs them again with a dialog held open.
import { type Page, test } from '@playwright/test'
import { measureOpenedDialog, measurePage } from '#src/browser/layout/layout'
import { isAboutOpenedDialog, REFLOW_RULES, reflowCandidates } from '#src/browser/layout/layout-defects'
import type { LayoutSnapshot } from '#src/browser/layout/layout-snapshot'
import { adoptStyle } from '#src/browser/layout/page-style'
import {
  applyExemptions,
  type CandidateFinding,
  type ExemptedFindings,
  type UsedExemption,
} from '#src/browser/scan/browser-exemptions'
import { type BrowserFinding, type FindingPlace, findingAt, type Viewport } from '#src/browser/scan/browser-findings'
import {
  bisectionWidth,
  failingRanges,
  STRESS_VIEWPORTS,
  SWEEP_HEIGHT,
  sweepWidths,
} from '#src/browser/scan/browser-viewports'
import { settleFindings } from '#src/browser/scan/scanner'
import { settleForScan } from '#src/browser/settle'
import {
  armBudget,
  type Budget,
  type ComputedStyleOf,
  DESKTOP,
  type Discovery,
  type DomDocument,
  type DomElement,
  type DomNode,
  type DomStyle,
  finishPass,
  healthOf,
  isChromium,
  itemLabel,
  loadLocation,
  locationOfItem,
  merged,
  type PageStep,
  type PlaceItem,
  placeAt,
  preparePage,
  readDiscovery,
  type Shard,
  type ShardVisits,
  type SweepLocation,
  sampledLocations,
  shardLocations,
  type Visit,
  visitAll,
} from '#src/browser/sweep/sweep-shared'

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument
declare const getComputedStyle: ComputedStyleOf

// ---------------------------------------------------------------------------------------------------
// Text stress: WCAG 1.4.12 spacing and 1.4.4 resize

const SPACING_STYLE: string =
  '* { line-height: 1.5 !important; letter-spacing: 0.12em !important; word-spacing: 0.16em !important; } ' +
  'p { margin-bottom: 2em !important; }'

interface ResizeOutcome {
  readonly label: string
  readonly from: number
  readonly to: number
  /** Whether the element lies inside the dialog a pass holds open (`data-airness-dialog`). */
  readonly isInOpenedDialog: boolean
}

// Every element's text at twice its original computed size, and a line height that keeps its proportion
// where one was set. Answers the elements whose rendered text did not grow.
const doubleTextInPage = (): readonly ResizeOutcome[] => {
  const factor: number = 2
  const tolerance: number = 0.5
  const textNode: number = 3
  const elements: readonly DomElement[] = [document.body, ...Array.from(document.body.querySelectorAll('*'))]
  const before: readonly (readonly [number, string])[] = elements.map(
    (element: DomElement): readonly [number, string] => {
      const style: DomStyle = getComputedStyle(element)
      return [Number(style.fontSize.replace('px', '')), style.lineHeight]
    },
  )
  for (const [index, element] of elements.entries()) {
    const [size = 0, lineHeight = 'normal'] = before[index] ?? []
    element.style?.setProperty('font-size', `${String(size * factor)}px`, 'important')
    if (!lineHeight.endsWith('px')) {
      continue
    }
    const doubled: number = Number(lineHeight.replace('px', '')) * factor
    element.style?.setProperty('line-height', `${String(doubled)}px`, 'important')
  }
  return elements.flatMap((element: DomElement, index: number): readonly ResizeOutcome[] => {
    const [size = 0] = before[index] ?? []
    const hasText: boolean = Array.from(element.childNodes).some(
      (node: DomNode): boolean => node.nodeType === textNode && (node.textContent ?? '').trim().length > 0,
    )
    const after: number = Number(getComputedStyle(element).fontSize.replace('px', ''))
    return hasText && element.checkVisibility() && after < size * factor - tolerance
      ? [
          {
            label: [element.tagName.toLowerCase(), ...(element.id.length > 0 ? [element.id] : [])].join('#'),
            from: size,
            to: after,
            isInOpenedDialog: element.closest('[data-airness-dialog]') !== null,
          },
        ]
      : []
  })
}

/** A text stress: the WCAG 1.4.12 spacing overrides, or the 1.4.4 doubling of every text size. */
export type StressMode = 'text-spacing' | 'text-resize'

const applyStress = async (page: Page, mode: StressMode): Promise<readonly ResizeOutcome[]> => {
  if (mode === 'text-resize') {
    return await page.evaluate(doubleTextInPage)
  }
  await adoptStyle(page, SPACING_STYLE)
  return []
}

const messageKey = (candidate: CandidateFinding): string =>
  `${candidate.rule}|${candidate.subjects.map((subject): string => subject.label).join('|')}`

/**
 * What a sweep or a stress judges on a page an earlier step left in some state: the page at rest, or the page
 * holding a dialog open, whose own defects alone are judged then, since the page beneath was judged at rest.
 */
export interface ReflowScope {
  /** The dialog the page holds open, as findings name it, or undefined for the page at rest. */
  readonly dialog?: string
  /** Whether the page still holds the state judged, asked after each resize: a dialog may close at a breakpoint. */
  readonly isHeld: () => Promise<boolean>
}

const PAGE_SCOPE: ReflowScope = { isHeld: (): Promise<boolean> => Promise.resolve(true) }

const stateOf = (scope: ReflowScope, mode: string): string =>
  scope.dialog === undefined ? mode : `dialog ${scope.dialog}, ${mode}`

const ownCandidates = (scope: ReflowScope, candidates: readonly CandidateFinding[]): readonly CandidateFinding[] =>
  scope.dialog === undefined ? candidates : candidates.filter(isAboutOpenedDialog)

// The page as a scope judges it: the whole page at rest, and with a dialog held open only what a finding about the
// dialog can name, since every other finding is set aside, so a dialog's sweep costs in proportion to the dialog.
const measureScope = async (
  page: Page,
  location: string,
  scope: ReflowScope,
  isMinimal: boolean,
): Promise<LayoutSnapshot> =>
  scope.dialog === undefined ? await measurePage(page, location, isMinimal) : await measureOpenedDialog(page, location)

/**
 * Stress the text of a page an earlier step loaded, settled and left in the scope's state, and judge what the
 * stress broke: the reflow defects the page did not show before it, and the text that did not grow.
 * @param page the test's page.
 * @param item the location and viewport the page was loaded at.
 * @param mode the stress.
 * @param scope what is judged.
 * @returns the visit, without the page's health, which its caller reads once the page is done with.
 */
export const stressOpenPage = async (
  page: Page,
  item: PlaceItem,
  mode: StressMode,
  scope: ReflowScope,
): Promise<Visit> => {
  const place: FindingPlace = placeAt(page, item.location, item.viewport, stateOf(scope, mode))
  const resting: LayoutSnapshot = await measureScope(page, item.location.location, scope, false)
  const existing: ReadonlySet<string> = new Set<string>(
    reflowCandidates(resting).map((candidate: CandidateFinding): string => messageKey(candidate)),
  )
  const outcomes: readonly ResizeOutcome[] = await applyStress(page, mode)
  const unchanged: readonly ResizeOutcome[] = outcomes.filter(
    (outcome: ResizeOutcome): boolean => scope.dialog === undefined || outcome.isInOpenedDialog,
  )
  const unsettled: readonly BrowserFinding[] = await settleFindings(page, place)
  const stressed: LayoutSnapshot = await measureScope(page, item.location.location, scope, false)
  const candidates: readonly CandidateFinding[] = ownCandidates(scope, reflowCandidates(stressed))
    .filter((candidate: CandidateFinding): boolean => !existing.has(messageKey(candidate)))
    .map(
      (candidate: CandidateFinding): CandidateFinding => ({
        ...candidate,
        rule: mode,
      }),
    )
  const judged: ExemptedFindings = applyExemptions(stressed, place, candidates)
  return {
    findings: [
      ...unsettled,
      ...judged.findings,
      ...unchanged.map(
        (outcome: ResizeOutcome): BrowserFinding =>
          findingAt(
            place,
            mode,
            `text did not grow from ${String(outcome.from)}px ` +
              `(it rendered at ${String(outcome.to)}px): ${outcome.label}`,
          ),
      ),
    ],
    used: judged.used,
    declared: [],
    notes: [],
  }
}

const stressVisit = async (page: Page, item: PlaceItem, mode: StressMode): Promise<Visit> => {
  const place: FindingPlace = placeAt(page, item.location, item.viewport, mode)
  const loaded: readonly BrowserFinding[] = await loadLocation(page, item.location, item.viewport, place)
  await settleForScan(page)
  const stressed: Visit = await stressOpenPage(page, item, mode, PAGE_SCOPE)
  return merged([{ ...stressed, findings: [...loaded, ...stressed.findings] }, await healthOf(page, place)])
}

const stressedVisit = async (page: Page, item: PlaceItem): Promise<Visit> =>
  merged([
    await stressVisit(page, item, 'text-spacing'),
    // WCAG 1.4.4 asks for text enlarged at a desktop width; a phone's narrow column is the reflow
    // criterion's question, which the baseline's 320 px and the width sweep already ask.
    ...(item.viewport.width === DESKTOP.width ? [await stressVisit(page, item, 'text-resize')] : []),
  ])

const stressItems = (locations: readonly SweepLocation[]): readonly PlaceItem[] =>
  locations.flatMap((location: SweepLocation): readonly PlaceItem[] =>
    STRESS_VIEWPORTS.map((viewport: Viewport): PlaceItem => ({ location, viewport })),
  )

/**
 * The text-stress pass over one page alone.
 * @param location the page.
 * @returns the pass's visits of it, in order.
 */
export const textStressSteps = (location: SweepLocation): readonly PageStep[] =>
  stressItems([location]).map(
    (item: PlaceItem): PageStep => ({
      pass: 'text-stress',
      units: 1,
      visit: async (page: Page): Promise<Visit> => await stressedVisit(page, item),
    }),
  )

/**
 * Apply the WCAG text-spacing overrides, then double every text size, and judge the reflow each time,
 * on one shard of the sampled locations.
 * @param page the test's page.
 * @param shard the part of the pass this test visits.
 */
export const expectTextStress = async (page: Page, shard: Shard): Promise<void> => {
  test.info().skip(!isChromium(page), 'the text-stress pass runs in Chromium')
  const discovery: Discovery = readDiscovery(test.info())
  const items: readonly PlaceItem[] = stressItems(sampledLocations(discovery))
  const budget: Budget = armBudget(page, 'text-stress', shard, items.length)
  await preparePage(page)
  const { visits, taken }: ShardVisits<PlaceItem> = await visitAll(items, {
    budget,
    labelOf: itemLabel,
    visit: async (item: PlaceItem): Promise<Visit> => await stressedVisit(page, item),
  })
  finishPass(page, {
    budget,
    pass: 'text-stress',
    visits,
    judgedRules: ['text-spacing', 'text-resize'],
    locations: shardLocations(taken, locationOfItem),
  })
}

// ---------------------------------------------------------------------------------------------------
// Width sweep

interface WidthReading {
  readonly width: number
  /** Whether the page still held the scope's state at this width; a width it did not is not judged. */
  readonly isHeld: boolean
  readonly found: ReadonlyMap<string, BrowserFinding>
  readonly used: readonly UsedExemption[]
}

/** One page being swept: where it is, and what of it is judged. */
interface SweepContext {
  readonly page: Page
  readonly location: SweepLocation
  readonly scope: ReflowScope
}

const readWidth = async (context: SweepContext, width: number): Promise<WidthReading> => {
  const { page, location, scope }: SweepContext = context
  await page.setViewportSize({ width, height: SWEEP_HEIGHT })
  await settleForScan(page)
  if (!(await scope.isHeld())) {
    return { width, isHeld: false, found: new Map<string, BrowserFinding>(), used: [] }
  }
  const snapshot: LayoutSnapshot = await measureScope(page, location.location, scope, true)
  const place: FindingPlace = placeAt(page, location, undefined, stateOf(scope, 'width-sweep'))
  const candidates: readonly CandidateFinding[] = ownCandidates(scope, reflowCandidates(snapshot))
  const judged: ExemptedFindings = applyExemptions(snapshot, place, candidates)
  const kept: readonly CandidateFinding[] = candidates.filter((candidate: CandidateFinding): boolean =>
    judged.findings.some(
      (finding: BrowserFinding): boolean => finding.message === candidate.message && finding.rule === candidate.rule,
    ),
  )
  return {
    width,
    isHeld: true,
    found: new Map<string, BrowserFinding>(
      kept.map((candidate: CandidateFinding): readonly [string, BrowserFinding] => [
        messageKey(candidate),
        findingAt(place, candidate.rule, candidate.message),
      ]),
    ),
    used: judged.used,
  }
}

const readingAt = async (
  context: SweepContext,
  readings: readonly WidthReading[],
  width: number,
): Promise<readonly WidthReading[]> =>
  readings.some((reading: WidthReading): boolean => reading.width === width)
    ? readings
    : [...readings, await readWidth(context, width)]

const isPresentAt = (readings: readonly WidthReading[], width: number, key: string): boolean =>
  readings.find((reading: WidthReading): boolean => reading.width === width)?.found.has(key) === true

/** One defect of one swept page whose widths are being narrowed down. */
interface DefectSearch {
  readonly context: SweepContext
  readonly key: string
}

// Narrow one boundary of one defect down to adjacent widths.
const bisect = async (
  search: DefectSearch,
  readings: readonly WidthReading[],
  holds: number,
  fails: number,
): Promise<readonly WidthReading[]> => {
  const middle: number | undefined = bisectionWidth(holds, fails)
  if (middle === undefined) {
    return readings
  }
  const read: readonly WidthReading[] = await readingAt(search.context, readings, middle)
  return isPresentAt(read, middle, search.key)
    ? await bisect(search, read, holds, middle)
    : await bisect(search, read, middle, fails)
}

const boundariesOf = async (
  search: DefectSearch,
  steps: readonly number[],
  readings: readonly WidthReading[],
): Promise<readonly WidthReading[]> =>
  await steps.slice(1).reduce(async (earlier: Promise<readonly WidthReading[]>, width: number, index: number) => {
    const read: readonly WidthReading[] = await earlier
    const previous: number = steps[index] ?? width
    const isBefore: boolean = isPresentAt(read, previous, search.key)
    const isAfter: boolean = isPresentAt(read, width, search.key)
    if (isBefore === isAfter) {
      return read
    }
    return isAfter ? await bisect(search, read, previous, width) : await bisect(search, read, width, previous)
  }, Promise.resolve(readings))

/**
 * Sweep a page an earlier step loaded and left in the scope's state across the whole width range, resizing it in
 * place, and report each reflow defect with the exact widths it holds at. Widths at which the page no longer holds
 * the state, such as a dialog a breakpoint closed, are not judged.
 * @param page the test's page.
 * @param location the page's location.
 * @param scope what is judged.
 * @returns the findings and the exemptions they used.
 */
export const sweepOpenPage = async (page: Page, location: SweepLocation, scope: ReflowScope): Promise<Visit> => {
  const context: SweepContext = { page, location, scope }
  const steps: readonly number[] = sweepWidths()
  const sampled: readonly WidthReading[] = await steps.reduce(
    async (earlier: Promise<readonly WidthReading[]>, width: number): Promise<readonly WidthReading[]> =>
      await readingAt(context, await earlier, width),
    Promise.resolve<readonly WidthReading[]>([]),
  )
  const keys: readonly string[] = [
    ...new Set<string>(sampled.flatMap((reading: WidthReading): readonly string[] => [...reading.found.keys()])),
  ]
  const readings: readonly WidthReading[] = await keys.reduce(
    async (earlier: Promise<readonly WidthReading[]>, key: string): Promise<readonly WidthReading[]> =>
      await boundariesOf({ context, key }, steps, await earlier),
    Promise.resolve(sampled),
  )
  const measured: readonly number[] = readings
    .filter((reading: WidthReading): boolean => reading.isHeld)
    .map((reading: WidthReading): number => reading.width)
  const findings: readonly BrowserFinding[] = keys.flatMap((key: string): readonly BrowserFinding[] => {
    const failing: readonly WidthReading[] = readings.filter((reading: WidthReading): boolean => reading.found.has(key))
    const example: BrowserFinding | undefined = failing[0]?.found.get(key)
    return example === undefined
      ? []
      : failingRanges(
          failing.map((reading: WidthReading): number => reading.width),
          measured,
        ).map(
          (range): BrowserFinding => ({
            ...example,
            message: `from ${String(range.from)} to ${String(range.to)}px: ${example.message}`,
          }),
        )
  })
  return {
    findings,
    used: readings.flatMap((reading: WidthReading): readonly UsedExemption[] => reading.used),
    declared: [],
    notes: [],
  }
}

const sweepLocation = async (page: Page, location: SweepLocation): Promise<Visit> => {
  const start: Viewport = { width: sweepWidths()[0] ?? 0, height: SWEEP_HEIGHT }
  const place: FindingPlace = placeAt(page, location, start, 'width-sweep')
  const loaded: readonly BrowserFinding[] = await loadLocation(page, location, start, place)
  const swept: Visit = await sweepOpenPage(page, location, PAGE_SCOPE)
  return merged([{ ...swept, findings: [...loaded, ...swept.findings] }, await healthOf(page, place)])
}

/**
 * The width sweep over one page alone.
 * @param location the page.
 * @returns the pass's visits of it, in order.
 */
export const widthSteps = (location: SweepLocation): readonly PageStep[] => [
  {
    pass: 'width-sweep',
    units: sweepWidths().length,
    visit: async (page: Page): Promise<Visit> => await sweepLocation(page, location),
  },
]

/**
 * Resize one shard of one route per template and every story across the whole width range, and report
 * each reflow defect with the exact widths it holds at.
 * @param page the test's page.
 * @param shard the part of the pass this test visits.
 */
export const expectWidthSweep = async (page: Page, shard: Shard): Promise<void> => {
  test.info().skip(!isChromium(page), 'the width sweep runs in Chromium')
  const discovery: Discovery = readDiscovery(test.info())
  const locations: readonly SweepLocation[] = sampledLocations(discovery)
  const budget: Budget = armBudget(page, 'width-sweep', shard, locations.length * sweepWidths().length)
  await preparePage(page)
  const { visits, taken }: ShardVisits<SweepLocation> = await visitAll(locations, {
    budget,
    labelOf: (location: SweepLocation): string => location.location,
    unitsOf: (): number => sweepWidths().length,
    visit: async (location: SweepLocation): Promise<Visit> => await sweepLocation(page, location),
  })
  finishPass(page, {
    budget,
    pass: 'width-sweep',
    visits,
    judgedRules: REFLOW_RULES,
    locations: shardLocations(taken, (location: SweepLocation): SweepLocation => location),
  })
}
