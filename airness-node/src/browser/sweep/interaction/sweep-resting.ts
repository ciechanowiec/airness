// The sweep's resting passes: every resting rule on a fresh load at each viewport, in Chromium, in the
// other engines, and in the dark scheme.
import { type Page, test } from '@playwright/test'
import { enginePassParts } from '#src/browser/browser-run'
import type { BrowserFinding, FindingPlace, Viewport } from '#src/browser/scan/browser-findings'
import { BASELINE_VIEWPORTS, pageViewports, STRESS_VIEWPORTS } from '#src/browser/scan/browser-viewports'
import { outerScan, type PageScan } from '#src/browser/scan/outer-scan'
import {
  axeFindings,
  engineOf,
  isStressViewport,
  judgeRestingPlace,
  type PlaceScan,
  settleFindings,
} from '#src/browser/scan/scanner'
import {
  armBudget,
  type Budget,
  type Discovery,
  EMPTY_VISIT,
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
  RESTING_JUDGED,
  readDiscovery,
  type Shard,
  type ShardVisits,
  type SweepLocation,
  sampledLocations,
  screenshotOf,
  shardLocations,
  type Visit,
  visitAll,
} from '#src/browser/sweep/sweep-shared'
import { withinLimit } from '#src/deadline'
import { projectSettings } from '#src/project-settings'
import { CLASS_SILENCED_RULE } from './class-silenced-policy.js'
import { ARIA_RESTING_RULES, ariaVisit } from './sweep-aria.js'
import { classSilencedVisit } from './sweep-class-silenced.js'
import { type ChangeWatch, unrequestedChangeFindings, watchUnrequestedChange } from './sweep-unrequested.js'

const restingVisit = async (page: Page, item: PlaceItem, index: number): Promise<Visit> => {
  const place: FindingPlace = placeAt(page, item.location, item.viewport, 'resting')
  const loaded: readonly BrowserFinding[] = await loadLocation(page, item.location, item.viewport, place)
  const unsettled: readonly BrowserFinding[] = await settleFindings(page, place)
  const judged: PlaceScan = await judgeRestingPlace(page, place)
  const axe: readonly BrowserFinding[] = isStressViewport(item.viewport) ? await axeFindings(page, place) : []
  const scan: PlaceScan = {
    ...judged,
    findings: [...loaded, ...unsettled, ...judged.findings, ...axe],
  }
  await screenshotOf(page, scan, place, index)
  return merged([{ ...scan, notes: [] }, await healthOf(page, place)])
}

// The resting pass alone adds the ARIA rules and `class-silenced`, at the two axe widths: they read the DOM and
// the order of its stylesheets rather than its rendering, which another engine or colour scheme does not change,
// and the widths are where a page's navigation, disclosures and media-query rules change between a phone's
// layout and a desktop's.
const restingAriaVisit = async (page: Page, item: PlaceItem, index: number): Promise<Visit> => {
  const visit: Visit = await restingVisit(page, item, index)
  if (!isStressViewport(item.viewport)) {
    return visit
  }
  const place: FindingPlace = placeAt(page, item.location, item.viewport, 'resting')
  return merged([visit, await ariaVisit(page, place, item.location.isStory), await classSilencedVisit(page, place)])
}

// The widths beyond the baseline, asked last of the page the visit loaded, since they resize it. A story renders one
// component apart from the page that gives it its picture and its width, so only pages are asked.
const outerVisit = async (page: Page, item: PlaceItem): Promise<Visit> => {
  if (item.location.isStory || !isStressViewport(item.viewport)) {
    return EMPTY_VISIT
  }
  const place: FindingPlace = placeAt(page, item.location, item.viewport, 'resting')
  const outer: PageScan = await outerScan(page, place, false)
  return merged([{ ...outer, notes: [] }, await healthOf(page, place)])
}

// The resting visit loads, settles and judges a page with no input at all, which is what a change of context
// the reader did not ask for is measured against. Only the Chromium resting pass watches: it visits every
// location, and the finding holds for the page whatever the engine.
const watchedRestingVisit = async (page: Page, item: PlaceItem, index: number): Promise<Visit> => {
  const watch: ChangeWatch = watchUnrequestedChange(page)
  try {
    const visit: Visit = await restingAriaVisit(page, item, index)
    const changed: readonly BrowserFinding[] = unrequestedChangeFindings(
      await watch.stop(item.location.url),
      placeAt(page, item.location, item.viewport, 'resting'),
    )
    return merged([visit, { ...EMPTY_VISIT, findings: changed }, await outerVisit(page, item)])
  } catch (error: unknown) {
    // A story that did not finish ends its visit early, and the watch must not run on over the next page.
    await watch.stop(item.location.url)
    throw error
  }
}

const placeItems = (
  locations: readonly SweepLocation[],
  viewportsOf: (location: SweepLocation) => readonly Viewport[],
): readonly PlaceItem[] =>
  locations.flatMap((location: SweepLocation): readonly PlaceItem[] =>
    viewportsOf(location).map((viewport: Viewport): PlaceItem => ({ location, viewport })),
  )

// A breakpoint edge is where a page's layout changes. A story renders one component alone in a frame,
// so it is loaded at the baseline and declared viewports only: its own media queries are still met at
// ten widths, and edges on every story would multiply a large Storybook's loads for layouts it lacks.
const edgeViewports = (location: SweepLocation): readonly Viewport[] =>
  pageViewports(location.isStory ? [] : location.edges, projectSettings.layoutViewports)

/** How a resting-rule pass differs from the others: what it is, what it visits, and how. */
interface RestingPass {
  readonly pass: 'resting' | 'engine' | 'dark-scheme'
  readonly items: readonly PlaceItem[]
  readonly visit: (page: Page, item: PlaceItem, index: number) => Promise<Visit>
  readonly judgedRules: readonly string[]
}

// The engine pass visits each place in a page of its own. A WebKit page that has drawn a hundred stories in
// software slows until it stops answering, and a visit given up at its limit leaves its page busy, so one
// shared page turned one hang into every later visit hanging, and the part into one that never ended. A
// page left busy is closed when the part ends, within a limit of its own.
const ABANDONED_PAGE_CLOSE_MS: number = 10_000

const freshPageVisit = async (page: Page, item: PlaceItem, index: number): Promise<Visit> => {
  const fresh: Page = await page.context().newPage()
  await preparePage(fresh)
  const visit: Visit = await restingVisit(fresh, item, index)
  await fresh.close()
  return visit
}

const closeAbandonedPages = async (page: Page): Promise<void> => {
  await Promise.all(
    page
      .context()
      .pages()
      .filter((other: Page): boolean => other !== page)
      .map(async (other: Page): Promise<void> => {
        await withinLimit(other.close(), ABANDONED_PAGE_CLOSE_MS)
      }),
  )
}

const runRestingPass = async (page: Page, shard: Shard, restingPass: RestingPass): Promise<void> => {
  const budget: Budget = armBudget(page, restingPass.pass, shard, restingPass.items.length)
  await preparePage(page)
  const { visits, taken }: ShardVisits<PlaceItem> = await visitAll(restingPass.items, {
    budget,
    labelOf: itemLabel,
    visit: async (item: PlaceItem, index: number): Promise<Visit> => await restingPass.visit(page, item, index),
  })
  await closeAbandonedPages(page)
  await page.emulateMedia({ colorScheme: null })
  finishPass(page, {
    budget,
    pass: restingPass.pass,
    visits,
    judgedRules: restingPass.judgedRules,
    locations: shardLocations(taken, locationOfItem),
  })
}

/**
 * Judge one shard of every location at every baseline and breakpoint-edge viewport by every resting rule.
 * @param page the test's page.
 * @param shard the part of the pass this test visits.
 */
export const expectRestingRules = async (page: Page, shard: Shard): Promise<void> => {
  test.info().skip(!isChromium(page), 'the resting pass runs in Chromium; other engines run the engine pass')
  const discovery: Discovery = readDiscovery(test.info())
  await runRestingPass(page, shard, {
    pass: 'resting',
    items: placeItems(discovery.locations, edgeViewports),
    visit: watchedRestingVisit,
    judgedRules: [...RESTING_JUDGED, ...ARIA_RESTING_RULES, CLASS_SILENCED_RULE],
  })
}

/**
 * Judge one shard of one route per template and every story by every resting rule in Firefox or WebKit.
 * @param page the test's page.
 * @param shard the part of the pass this test visits.
 */
export const expectEngineRules = async (page: Page, shard: Shard): Promise<void> => {
  test.info().skip(isChromium(page), 'Chromium runs the full resting pass')
  const engine: string = engineOf(page)
  const parts: number = enginePassParts(engine, shard.count)
  test.info().skip(shard.index >= parts, `${engine} runs its engine pass in ${String(parts)} parts`)
  const discovery: Discovery = readDiscovery(test.info())
  await runRestingPass(
    page,
    { index: shard.index, count: parts },
    {
      pass: 'engine',
      items: placeItems(sampledLocations(discovery), (): readonly Viewport[] => BASELINE_VIEWPORTS),
      visit: freshPageVisit,
      judgedRules: RESTING_JUDGED,
    },
  )
}

/**
 * The resting pass over one page alone.
 * @param location the page.
 * @returns the pass's visits of it, in order.
 */
export const restingSteps = (location: SweepLocation): readonly PageStep[] =>
  placeItems([location], edgeViewports).map(
    (item: PlaceItem, index: number): PageStep => ({
      pass: 'resting',
      units: 1,
      visit: async (page: Page): Promise<Visit> => await watchedRestingVisit(page, item, index),
    }),
  )

const darkVisit = async (page: Page, item: PlaceItem, index: number): Promise<Visit> => {
  await page.emulateMedia({ colorScheme: 'dark' })
  const place: FindingPlace = placeAt(page, item.location, item.viewport, 'dark')
  const loaded: readonly BrowserFinding[] = await loadLocation(page, item.location, item.viewport, place)
  const unsettled: readonly BrowserFinding[] = await settleFindings(page, place)
  const judged: PlaceScan = await judgeRestingPlace(page, place)
  const axe: readonly BrowserFinding[] = isStressViewport(item.viewport) ? await axeFindings(page, place) : []
  const scan: PlaceScan = {
    ...judged,
    findings: [...loaded, ...unsettled, ...judged.findings, ...axe],
  }
  await screenshotOf(page, scan, place, index)
  return merged([{ ...scan, notes: [] }, await healthOf(page, place)])
}

/**
 * The dark-scheme pass over one page alone, which has nothing to visit where no stylesheet answers the scheme.
 * @param location the page.
 * @returns the pass's visits of it, in order.
 */
export const darkSteps = (location: SweepLocation): readonly PageStep[] =>
  placeItems(location.hasDarkMedia ? [location] : [], (): readonly Viewport[] => STRESS_VIEWPORTS).map(
    (item: PlaceItem, index: number): PageStep => ({
      pass: 'dark-scheme',
      units: 1,
      visit: async (page: Page): Promise<Visit> => {
        const visit: Visit = await darkVisit(page, item, index)
        await page.emulateMedia({ colorScheme: null })
        return visit
      },
    }),
  )

/**
 * Judge one shard of every location whose stylesheets answer `prefers-color-scheme` again in the dark
 * scheme, from a fresh load. A `.dark` class is not followed: only the application's own code can set it,
 * so its presence does not show that a visitor can reach it. Only at the two axe widths: the dark scheme
 * changes colour, which axe judges there, while the geometry it shares with the light scheme is judged by
 * the resting pass at every viewport.
 * @param page the test's page.
 * @param shard the part of the pass this test visits.
 */
export const expectDarkScheme = async (page: Page, shard: Shard): Promise<void> => {
  test.info().skip(!isChromium(page), 'the dark-scheme pass runs in Chromium')
  const discovery: Discovery = readDiscovery(test.info())
  const locations: readonly SweepLocation[] = discovery.locations.filter(
    (location: SweepLocation): boolean => location.hasDarkMedia,
  )
  await runRestingPass(page, shard, {
    pass: 'dark-scheme',
    items: placeItems(locations, (): readonly Viewport[] => STRESS_VIEWPORTS),
    visit: darkVisit,
    judgedRules: RESTING_JUDGED,
  })
}
