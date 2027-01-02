// The sweep's short-viewport pass: the window a desktop browser zoomed to 200% shows, with a mouse. Every other pass
// measures at a tall viewport - the width sweep holds 900 px and the scrolling pass crosses an 844 px phone - so a
// panel sized `100vh` whose content needs more room, a pinned header and a fixed bar that together leave nothing to
// read between them, and a section whose reveal waits for more of itself than fits in view all pass there, and fail
// the reader who zoomed in. The pass reuses the passes that judge each of those: the reflow rules on the page held
// still, both keyboard walks with motion allowed, and at the first short viewport the scrolling crossing with its
// inner scrollers. The context renders two device pixels to the CSS pixel, as zoom does, so a `resolution` media query
// and a `srcset` choose as they do for that reader.
import { type Page, test } from '@playwright/test'
import { measurePage } from '#src/browser/layout/layout'
import { type JudgedPage, judgeLayout, REFLOW_RULES } from '#src/browser/layout/layout-defects'
import { declaredFor } from '#src/browser/scan/browser-exemptions'
import type { BrowserFinding, FindingPlace } from '#src/browser/scan/browser-findings'
import { settleFindings } from '#src/browser/scan/scanner'
import { settleForScan } from '#src/browser/settle'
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
  passUnits,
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
import { projectSettings } from '#src/project-settings'
import { SCROLLING_RULES } from './scroll-policy.js'
import { type ShortPlace, shortPlaceUnits, shortViewportPlan } from './short-viewport-plan.js'
import { keyboardWalks } from './sweep-interaction.js'
import { crossingVisit } from './sweep-scrolling.js'

/** The state a place held still is judged in, as findings name it. */
const SHORT_STATE: string = 'short viewport'

/** The state the keyboard walks judge in, which leaves out the still pixel checks of the interaction pass. */
const MOTION_STATE: string = 'normal motion'

/** The rules the pass judges: the reflow rules, the focus rules of the walks, and those of the crossing. */
const SHORT_VIEWPORT_RULES: readonly string[] = [
  ...REFLOW_RULES,
  'focus-visible',
  'focus-obscured',
  'focus-order',
  ...SCROLLING_RULES.filter((rule: string): boolean => rule !== 'reduced-motion'),
]

// The page held still at the short viewport, judged by the rules the width sweep and the text stress apply.
const reflowVisit = async (page: Page, item: ShortPlace): Promise<Visit> => {
  const place: FindingPlace = placeAt(page, item.location, item.viewport, SHORT_STATE)
  const loaded: readonly BrowserFinding[] = await loadLocation(page, item.location, item.viewport, place)
  const unsettled: readonly BrowserFinding[] = await settleFindings(page, place)
  const judged: JudgedPage = judgeLayout(await measurePage(page, item.location.location, false), place, {
    minimumGap: projectSettings.layoutMinimumGap,
    rules: REFLOW_RULES,
  })
  return { ...judged, findings: [...loaded, ...unsettled, ...judged.findings], notes: [] }
}

// The page with motion allowed, walked with Tab and Shift+Tab, as a reader with the keyboard moves through it.
const walkVisit = async (page: Page, item: ShortPlace): Promise<Visit> => {
  const place: FindingPlace = placeAt(page, item.location, item.viewport, MOTION_STATE)
  const loaded: readonly BrowserFinding[] = await loadLocation(page, item.location, item.viewport, {
    ...place,
    motion: 'no-preference',
  })
  await settleForScan(page, false)
  const walks: Visit = await keyboardWalks(page, place, item.location.controls)
  return merged([{ ...EMPTY_VISIT, findings: loaded }, walks])
}

// The page with motion allowed, loaded afresh and crossed by wheel from top to bottom and back.
const scrolledVisit = async (page: Page, item: ShortPlace): Promise<Visit> => {
  const place: FindingPlace = placeAt(page, item.location, item.viewport, 'scrolling')
  const loaded: readonly BrowserFinding[] = await loadLocation(page, item.location, item.viewport, {
    ...place,
    motion: 'no-preference',
  })
  const unsettled: readonly BrowserFinding[] = await settleFindings(page, place)
  return merged([
    { ...EMPTY_VISIT, findings: [...loaded, ...unsettled] },
    await crossingVisit(page, place, item.viewport),
  ])
}

const shortVisit = async (page: Page, item: ShortPlace): Promise<Visit> => {
  const still: Visit = await reflowVisit(page, item)
  const walked: Visit = await walkVisit(page, item)
  const crossed: Visit = item.isCrossed ? await scrolledVisit(page, item) : EMPTY_VISIT
  const place: FindingPlace = placeAt(page, item.location, item.viewport, SHORT_STATE)
  const visit: Visit = merged([still, walked, crossed, await healthOf(page, place)])
  // A short window can render other siblings, which moves an element's key, so an exemption declared here counts
  // only for the rules judged here; the other passes declare it where the rest are judged.
  return { ...visit, declared: declaredFor(visit.declared, SHORT_VIEWPORT_RULES) }
}

/**
 * The short-viewport pass over one page alone, which needs a context that emulates a zoomed desktop.
 * @param location the page.
 * @returns the pass's visits of it, in order.
 */
export const shortViewportSteps = (location: SweepLocation): readonly PageStep[] =>
  shortViewportPlan([location]).map(
    (item: ShortPlace): PageStep => ({
      pass: 'short-viewport',
      units: shortPlaceUnits(item),
      visit: async (page: Page): Promise<Visit> => await shortVisit(page, item),
    }),
  )

/**
 * Visit one shard of one route per template and one story per component at the short windows of a desktop browser
 * zoomed to 200%, and judge the reflow rules, the keyboard walks and, at the first, the wheel crossing there.
 * @param page the test's page, in a context that renders two device pixels to the CSS pixel with a mouse.
 * @param shard the part of the pass this test visits.
 */
export const expectShortViewport = async (page: Page, shard: Shard): Promise<void> => {
  test.info().skip(!isChromium(page), 'the short-viewport pass runs in Chromium')
  const discovery: Discovery = readDiscovery(test.info())
  const places: readonly ShortPlace[] = shortViewportPlan(sampledLocations(discovery))
  const budget: Budget = armBudget(page, 'short-viewport', shard, passUnits(places, shortPlaceUnits))
  await preparePage(page)
  const { visits, taken }: ShardVisits<ShortPlace> = await visitAll(places, {
    budget,
    labelOf: itemLabel,
    unitsOf: shortPlaceUnits,
    visit: async (item: ShortPlace): Promise<Visit> => await shortVisit(page, item),
  })
  finishPass(page, {
    budget,
    pass: 'short-viewport',
    visits,
    judgedRules: SHORT_VIEWPORT_RULES,
    locations: shardLocations(taken, locationOfItem),
  })
}
