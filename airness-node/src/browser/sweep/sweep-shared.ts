// What every pass of the managed browser sweep shares: the browser surface its page functions touch,
// the files the passes hand each other, loading a location, and the budget each pass runs under. The records
// and files live in sweep-records.ts and the budget in sweep-budget.ts; every pass reads all three from here.
import { type Page, test } from '@playwright/test'
import { allowedOrigins, isAllowedRequest, PAGE_ERROR_RULE } from '#src/browser/browser-health'
import { REAL_CLOCK, type ShardItem, type SweepPass } from '#src/browser/browser-run'
import { outlineElements } from '#src/browser/layout/layout'
import { LAYOUT_RULES } from '#src/browser/layout/layout-defects'
import { adoptStyle } from '#src/browser/layout/page-style'
import {
  type DiscoveredStory,
  storyLocation,
  storySamples,
  type TemplateSample,
} from '#src/browser/scan/browser-discovery'
import {
  type BrowserFinding,
  type FindingPlace,
  failingPlaces,
  findingAt,
  type Viewport,
} from '#src/browser/scan/browser-findings'
import { RESTING_ELEMENT_RULES, RESTING_PAGE_RULES } from '#src/browser/scan/browser-rules'
import { engineOf, type HealthReading, healthFindings, type PlaceScan } from '#src/browser/scan/scanner'
import { sweepScreenshot } from '#src/browser/scan/sweep-screenshot'
import { projectSettings } from '#src/project-settings'
import { leaveStory, loadStory } from './story/story-load.js'
import { storyTimeoutError } from './story/story-timeout.js'
import { type Discovery, type DomDocument, EMPTY_VISIT, type SweepLocation, type Visit } from './sweep-records.js'

export type { Shard } from '#src/browser/browser-run'
export {
  armBudget,
  type Budget,
  finishPass,
  passUnits,
  type ShardVisits,
  visitAll,
  WHOLE_PASS,
} from './sweep-budget.js'
export {
  CHROME,
  CONTROLS,
  type ComputedStyleOf,
  type CssRule,
  DESKTOP,
  DISCLOSURE_ATTRIBUTE,
  type Discovery,
  type DiscoveryReport,
  type DomDocument,
  type DomElement,
  type DomNode,
  type DomRect,
  type DomStyle,
  discoveryFile,
  discoveryReportFile,
  EMPTY_VISIT,
  isDiscovery,
  isDiscoveryReport,
  isPassReport,
  merged,
  NOTHING_DISCOVERED,
  type PassReport,
  PROBE_ATTRIBUTE,
  readDiscovery,
  readJson,
  reportFile,
  reportName,
  type ScopeRecord,
  type SweepLocation,
  sweepRoot,
  type Visit,
  visitedAs,
  wasRecorded,
} from './sweep-records.js'

declare const document: DomDocument

// Motion is disabled so every run measures the same frame: what a reader is left looking at.
const STILL_STYLE: string =
  '*, *::before, *::after { animation-duration: 0s !important; animation-delay: 0s !important; ' +
  'transition-duration: 0s !important; transition-delay: 0s !important; caret-color: transparent !important; ' +
  'scroll-behavior: auto !important; }'

// Enough to show what each failing place looked like without turning a broken site into gigabytes.
const MAX_SCREENSHOTS: number = 60

// ---------------------------------------------------------------------------------------------------
// Pages

const ORIGINS: readonly string[] = allowedOrigins([
  projectSettings.serverUrl,
  ...projectSettings.auxiliaryServers.map((server): string => server.url),
])

export const origin: string = new URL(projectSettings.serverUrl).origin

// Only `Date` is fixed. Playwright's clock fakes `performance.now()` too and keeps counting it across
// navigations, while each new document's animation timeline starts again at zero, so a library that
// starts its Web Animations at `performance.now()` would schedule them further ahead on every page the
// sweep loads. Timers, frames and animations therefore stay on the browser's own clock.
const fixDateInPage = (instant: number): void => {
  const RealDate: DateConstructor = Date
  const FixedDate: DateConstructor = new Proxy(RealDate, {
    construct: (target: DateConstructor, values: readonly unknown[], newTarget: DateConstructor): object => {
      const made: unknown = Reflect.construct(target, values.length === 0 ? [instant] : values, newTarget)
      return typeof made === 'object' && made !== null ? made : new RealDate(instant)
    },
    apply: (): string => new RealDate(instant).toString(),
    get: (target: DateConstructor, key: string | symbol): unknown => {
      const value: unknown = Reflect.get(target, key)
      return key === 'now' ? (): number => instant : value
    },
  })
  Reflect.set(globalThis, 'Date', FixedDate)
}

/**
 * Block every request outside the application and its auxiliary servers.
 * @param target the page, or its context, whose guard covers a page that opens another as well.
 */
export const guardNetwork = async (target: Pick<Page, 'route'>): Promise<void> => {
  await target.route(
    (url: URL): boolean => !isAllowedRequest(url.href, ORIGINS),
    async (route): Promise<void> => {
      await route.abort('blockedbyclient')
    },
  )
}

/** Block every request outside the application and its auxiliary servers, and fix the browser's `Date`. */
export const preparePage = async (page: Page): Promise<void> => {
  await guardNetwork(page)
  if (projectSettings.clock !== REAL_CLOCK) {
    await page.addInitScript(fixDateInPage, Date.parse(projectSettings.clock))
  }
}

const hasStoryFailedInPage = (): boolean => document.querySelector('body.sb-show-errordisplay') !== null

/**
 * The page errors and failed requests of a location since its last navigation.
 * @param page the test's page.
 * @param place where the page is.
 * @returns the visit carrying them.
 */
export const healthOf = async (page: Page, place: FindingPlace): Promise<Visit> => {
  const reading: HealthReading = await healthFindings(page, { ...place, viewport: undefined }, ORIGINS)
  return {
    ...EMPTY_VISIT,
    findings: reading.findings,
    notes: reading.isRequestLogFull
      ? [`${place.location}: the request log was full, so earlier requests went unread`]
      : [],
  }
}

/** Where findings about a load are made, and how the page is to move. */
type LoadPlace = FindingPlace & {
  /** The motion preference to emulate, `reduce` unless said. */
  readonly motion?: 'reduce' | 'no-preference'
  /** Whether reduced motion is also held still; only the reduced-motion check, which judges what moves, lets it run. */
  readonly isStill?: boolean
}

/**
 * Load a location fresh at a viewport, still, with a story rendered and played.
 * @param page the test's page.
 * @param location the location.
 * @param viewport the viewport.
 * @param place where findings about the load are made, and how the page is to move.
 * @returns findings about the load itself.
 * @throws {Error} the error `storyTimeoutOf` reads, when a story does not finish: the visit ends there, so that no
 * page is judged unfinished, and the pass loads the item once more on its own.
 */
export const loadLocation = async (
  page: Page,
  location: SweepLocation,
  viewport: Viewport,
  place: LoadPlace,
): Promise<readonly BrowserFinding[]> => {
  await page.emulateMedia({ reducedMotion: place.motion ?? 'reduce' })
  await page.setViewportSize(viewport)
  const prepare = async (): Promise<void> => {
    if (place.motion !== 'no-preference' && place.isStill !== false) {
      await adoptStyle(page, STILL_STYLE)
    }
  }
  if (!location.isStory) {
    await page.goto(location.url)
    await prepare()
    return []
  }
  const details: string | undefined = await loadStory(page, { url: location.url, prepare })
  if (details !== undefined) {
    const loadedAt: FindingPlace = { location: place.location, state: place.state, engine: place.engine, viewport }
    throw storyTimeoutError({
      place: loadedAt,
      details,
      leave: async (): Promise<Visit> =>
        (await leaveStory(page, async (): Promise<Visit> => await healthOf(page, loadedAt))) ?? EMPTY_VISIT,
    })
  }
  return (await page.evaluate(hasStoryFailedInPage))
    ? [findingAt({ ...place, viewport: undefined }, PAGE_ERROR_RULE, 'the story rendered its error display')]
    : []
}

/**
 * Where a finding at a location was made.
 * @param page the test's page.
 * @param location the location.
 * @param viewport the viewport, or undefined for a finding about the whole location.
 * @param state the state the location was in.
 * @returns the place.
 */
export const placeAt = (
  page: Page,
  location: SweepLocation,
  viewport: Viewport | undefined,
  state: string,
): FindingPlace => ({
  location: location.location,
  state,
  engine: engineOf(page),
  viewport,
})

/**
 * Attach a screenshot of a failing place with its failing elements outlined, up to a cap per pass.
 * @param page the test's page.
 * @param scan what was found there.
 * @param place where it was found.
 * @param number how many places the pass visited before this one.
 */
export const screenshotOf = async (page: Page, scan: PlaceScan, place: FindingPlace, number: number): Promise<void> => {
  const elements: readonly number[] = failingPlaces(scan.findings).flatMap(
    (failing): readonly number[] => failing.elements,
  )
  if (scan.findings.length === 0 || number >= MAX_SCREENSHOTS) {
    return
  }
  await outlineElements(page, elements)
  await test.info().attach(`${place.state} ${place.location} ${String(place.viewport?.width ?? '')}`, {
    body: await sweepScreenshot(page, { fullPage: true }),
    contentType: 'image/png',
  })
}

/**
 * Whether the test runs in Chromium.
 * @param page the test's page.
 * @returns true in Chromium.
 */
export const isChromium = (page: Page): boolean => engineOf(page) === 'chromium'

/**
 * One visit a pass makes of one location, apart from the queue its parts share, which is how a page only a project's
 * own specification reaches is judged by the same passes.
 */
export interface PageStep {
  readonly pass: SweepPass
  /** The units of work it carries, which scale the time it may take. */
  readonly units: number
  readonly visit: (page: Page) => Promise<Visit>
}

/** A location at one viewport, the item most passes visit. */
export interface PlaceItem {
  readonly location: SweepLocation
  readonly viewport: Viewport
}

/**
 * How a budget finding names a location at a viewport.
 * @param item the location and viewport.
 * @returns its label.
 */
export const itemLabel = (item: PlaceItem): string =>
  `${item.location.location} @${String(item.viewport.width)}x${String(item.viewport.height)}`

/**
 * The locations a shard's items cover, each once.
 * @param items the shard's items.
 * @param locationOf the location an item visits.
 * @returns the locations' names.
 */
export const shardLocations = <Item>(
  items: readonly ShardItem<Item>[],
  locationOf: (item: Item) => SweepLocation,
): readonly string[] => [
  ...new Set<string>(items.map((shardItem: ShardItem<Item>): string => locationOf(shardItem.item).location)),
]

/**
 * The location of a place item.
 * @param item the location and viewport.
 * @returns the location.
 */
export const locationOfItem = (item: PlaceItem): SweepLocation => item.location

/** The rules a resting scan judges. */
export const RESTING_JUDGED: readonly string[] = [...LAYOUT_RULES, ...RESTING_ELEMENT_RULES, ...RESTING_PAGE_RULES]

/**
 * One route per template and every story, for the passes that sample instead of covering all.
 * @param discovery what discovery recorded.
 * @returns the sampled locations.
 */
export const sampledLocations = (discovery: Discovery): readonly SweepLocation[] => {
  const sampled: ReadonlySet<string> = new Set<string>(
    discovery.samples.map((sample: TemplateSample): string => sample.route),
  )
  const stories: ReadonlySet<string> = new Set<string>(
    storySamples(discovery.stories).map((story: DiscoveredStory): string => storyLocation(story)),
  )
  return discovery.locations.filter((location: SweepLocation): boolean =>
    (location.isStory ? stories : sampled).has(location.location),
  )
}
