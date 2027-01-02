// The sweep's interaction pass: hover (hover/sweep-hover.ts) and keyboard focus on every control.
import { type Locator, type Page, test } from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { subjectText } from '#src/browser/layout/layout-names'
import { axeElementFindings } from '#src/browser/scan/axe-probe'
import { contrastRules } from '#src/browser/scan/axe-rules'
import { type CarriedJudgement, judgeCarried } from '#src/browser/scan/browser-exemptions'
import { type BrowserFinding, type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import {
  FOCUS_CONTRAST_RATIO,
  FOCUS_RING_WIDTH,
  type FocusArea,
  type FocusPosition,
  type FocusSample,
  focusSampleShares,
  isFocusBackwards,
} from '#src/browser/scan/browser-rules'
import { PERIMETER_THICKNESS, perimeterArea } from '#src/browser/scan/focus-perimeter'
import { type FocusGeometry, focusGeometry } from '#src/browser/scan/focus-reach'
import type { FocusVerdict } from '#src/browser/scan/focus-region'
import { focusedHiddenReason } from '#src/browser/scan/perceivable'
import { settleFindings } from '#src/browser/scan/scanner'
import { settleForScan } from '#src/browser/settle'
import { HOVER_RULES, hoverEach } from '#src/browser/sweep/hover/sweep-hover'
import {
  armBudget,
  type Budget,
  CHROME,
  CONTROLS,
  type ComputedStyleOf,
  DESKTOP,
  type Discovery,
  type DomDocument,
  type DomElement,
  type DomRect,
  EMPTY_VISIT,
  finishPass,
  healthOf,
  isChromium,
  itemLabel,
  loadLocation,
  locationOfItem,
  merged,
  type PageStep,
  PROBE_ATTRIBUTE,
  passUnits,
  placeAt,
  preparePage,
  readDiscovery,
  type Shard,
  type ShardVisits,
  type SweepLocation,
  shardLocations,
  type Visit,
  visitAll,
} from '#src/browser/sweep/sweep-shared'
import { projectSettings } from '#src/project-settings'
import { CHANGE_RULE, changeVisit } from './sweep-change.js'
import {
  type FocusMeasurement,
  focusSamplesInPage,
  focusShapeInPage,
  obscuredVisit,
  shiftTabThrough,
  type WalkResult,
  type WalkStop,
  walkFocus,
} from './sweep-focus-walk.js'
import { FORCED_COLORS_RULE, type JudgedFocus, judgedFocus } from './sweep-forced-colors.js'
import { graphicContrastVisit } from './sweep-graphic-contrast.js'
import { type InteractionPlace, type InteractionPlan, interactionPlan, placeUnits } from './sweep-interaction-plan.js'
import { pasteVisit } from './sweep-paste.js'
import { pointerOnlyVisit, trackKeyboardReach } from './sweep-pointer-only.js'
import { SECTION_RULE, sectionLinksVisit } from './sweep-sections.js'
import { STALE_TITLE_RULE, viewTitleVisit } from './sweep-view-title.js'
import { KEYBOARD_WALK_RULE, walkGap, walkLimit } from './walk-policy.js'

// The contrast rules a hovered or focused control is probed with, at the level the project holds text to.
const CONTRAST_RULES: readonly string[] = contrastRules(projectSettings.accessibilityContrast)

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument
declare const getComputedStyle: ComputedStyleOf

const PROBE_SELECTOR: string = `[${PROBE_ATTRIBUTE}]`
/**
 * A finding on a driven element, naming the element by its name and box beside its label, judged against the
 * exemptions above it.
 * @param finding the finding.
 * @param facts the element and the exemptions above it.
 * @returns the visit carrying the finding, or the exemption that excused it.
 */
export const carried = (finding: BrowserFinding, facts: TargetFacts | undefined): Visit => {
  const named: BrowserFinding = facts === undefined ? finding : { ...finding, subjects: [subjectText(facts)] }
  const judged: CarriedJudgement = judgeCarried(named, facts?.exemptions ?? [])
  return {
    findings: judged.finding === undefined ? [] : [judged.finding],
    used: judged.used,
    declared: judged.declared,
    notes: [],
  }
}

// The page's own controls. Locators pierce shadow roots, which reach a framework's development overlay
// as well as a component's internals; a control the document cannot name is one no finding could
// point a reader to, so the sweep drives the document's own controls. A control the browser does not render -
// inside a closed `<details>`, or under `display: none` - cannot be operated, and Chromium still reports
// a box for some of them; a visually hidden skip link is rendered and is still driven.
const controlsToDrive = async (page: Page, shouldIncludeChrome: boolean): Promise<readonly Locator[]> => {
  const all: readonly Locator[] = await page.locator(CONTROLS).all()
  const kept: readonly boolean[] = await Promise.all(
    all.map(
      async (control: Locator): Promise<boolean> =>
        await control.evaluate(
          (element: DomElement, [chrome, keep]: readonly [string, boolean]): boolean =>
            element.getRootNode() === element.ownerDocument &&
            element.checkVisibility() &&
            element.closest('[inert]') === null &&
            (keep || element.closest(chrome) === null),
          [CHROME, shouldIncludeChrome] as const,
        ),
    ),
  )
  return all.filter((_control: Locator, index: number): boolean => kept[index] === true)
}

interface ScreenClip {
  readonly x: number
  readonly y: number
  readonly width: number
  readonly height: number
}

interface FocusState {
  readonly facts: TargetFacts | undefined
  readonly samples: readonly FocusSample[]
  readonly clip: ScreenClip | undefined
  /** How large the focused element's indicator must be. */
  readonly area: FocusArea
}

declare const scrollX: number
declare const scrollY: number

// The elements whose extent a focus position is compared within, and those whose order is their own.
const LANDMARKS: string = [
  'header',
  'nav',
  'main',
  'aside',
  'footer',
  'search',
  '[role="banner"]',
  '[role="navigation"]',
  '[role="main"]',
  '[role="complementary"]',
  '[role="contentinfo"]',
  '[role="region"]',
  '[role="search"]',
  'section[aria-label]',
  'section[aria-labelledby]',
  'form[aria-label]',
  'form[aria-labelledby]',
].join(', ')
const DIALOGS: string = 'dialog, [role="dialog"], [role="alertdialog"]'

// Where the focused element sits in the document, and the landmark it sits in, named by its path of
// child indices so two stops in one landmark name it alike.
const focusPositionInPage = ([landmarks, dialogs]: readonly [string, string]): FocusPosition | undefined => {
  const active: DomElement | null = document.activeElement
  if (active === null || active === document.body) {
    return undefined
  }
  const box: DomRect = active.getBoundingClientRect()
  const isPinned = (element: DomElement | null): boolean =>
    element !== null &&
    (['fixed', 'sticky'].includes(getComputedStyle(element).position) || isPinned(element.parentElement))
  const pathOf = (element: DomElement | null): string => {
    const parent: DomElement | null = element?.parentElement ?? null
    if (element === null || parent === null) {
      return ''
    }
    const index: number = Array.from(parent.querySelectorAll(':scope > *')).indexOf(element)
    return `${pathOf(parent)}/${String(index)}`
  }
  return {
    top: box.top + scrollY,
    bottom: box.bottom + scrollY,
    left: box.left + scrollX,
    right: box.right + scrollX,
    landmark: pathOf(active.closest(landmarks)),
    isUnplaced: active.closest(dialogs) !== null || isPinned(active) || box.width <= 1 || box.height <= 1,
    isRightToLeft: getComputedStyle(active).getPropertyValue('direction') === 'rtl',
  }
}

// How a focused element's indicator showed, as the focus rules report it.
const indicatorVisit = (place: FindingPlace, facts: TargetFacts, verdict: FocusVerdict): Visit => {
  if (verdict === 'unchanged') {
    return carried(
      findingAt(place, 'focus-visible', `${facts.label} shows no visible change when focused by keyboard`),
      facts,
    )
  }
  return verdict === 'faint'
    ? carried(
        findingAt(
          place,
          'focus-contrast',
          `${facts.label} changes when focused by keyboard, but too little of the change contrasts ` +
            `${String(FOCUS_CONTRAST_RATIO)}:1 with its unfocused rendering: the contrasting pixels must cover ` +
            `at least a ${String(PERIMETER_THICKNESS)}px thick perimeter of it`,
        ),
        facts,
      )
    : EMPTY_VISIT
}

const markFocusedInPage = (name: string): void => {
  document.activeElement?.setAttribute(name, '')
}

const unmarkInPage = ([selector, name]: readonly [string, string]): void => {
  document.querySelector(selector)?.removeAttribute(name)
}

/** Where the previous stop of a tab walk sat, and what it was. */
interface PreviousStop {
  readonly position: FocusPosition
  readonly label: string
}

const focusOrder = (
  place: FindingPlace,
  facts: TargetFacts,
  previous: PreviousStop | undefined,
  position: FocusPosition | undefined,
): Visit =>
  previous === undefined || position === undefined || !isFocusBackwards(previous.position, position)
    ? EMPTY_VISIT
    : carried(
        findingAt(
          place,
          'focus-order',
          `${facts.label} takes focus after ${previous.label}, but sits entirely above it in the same landmark`,
        ),
        facts,
      )

// Pixel comparisons keep geometry still; the normal-motion pass judges behavior without changing it.
const focusAppearance = async (
  page: Page,
  place: FindingPlace,
  facts: TargetFacts,
  state: Omit<FocusState, 'facts'>,
): Promise<Visit> => {
  await page.evaluate(markFocusedInPage, PROBE_ATTRIBUTE)
  const contrast: readonly BrowserFinding[] = await axeElementFindings(page, place, PROBE_SELECTOR, CONTRAST_RULES)
  await page.evaluate(unmarkInPage, [PROBE_SELECTOR, PROBE_ATTRIBUTE] as const)
  if (state.clip === undefined) {
    return { ...EMPTY_VISIT, findings: contrast }
  }
  const { verdict, forced }: JudgedFocus = await judgedFocus(page, place, { facts, area: state.area }, carried)
  return merged([indicatorVisit(place, facts, verdict), forced, { ...EMPTY_VISIT, findings: contrast }])
}

// The focused element's covers, screenshot region and the area its indicator must reach; nothing when none
// of it is in the viewport.
const focusState = async (page: Page): Promise<Omit<FocusState, 'facts'>> => {
  const measured: FocusMeasurement | undefined = await page.evaluate(focusShapeInPage)
  const shares: readonly (readonly [number, number])[] =
    measured === undefined ? [] : focusSampleShares(measured.box, measured)
  if (measured === undefined || shares.length === 0) {
    return { samples: [], clip: undefined, area: { perimeter: 0, extent: 0 } }
  }
  const geometry: FocusGeometry = focusGeometry(measured.box, measured, FOCUS_RING_WIDTH)
  return {
    samples: await page.evaluate(focusSamplesInPage, shares),
    clip: geometry.clip,
    area: { perimeter: perimeterArea(measured, measured), extent: geometry.extent },
  }
}

const focusStop = async (
  page: Page,
  place: FindingPlace,
  previous: PreviousStop | undefined,
): Promise<WalkStop<PreviousStop>> => {
  const facts: TargetFacts | undefined = await targetFacts(page, null)
  if (facts === undefined) {
    return { visit: EMPTY_VISIT, carry: undefined }
  }
  const hidden: string | undefined = await focusedHiddenReason(page)
  if (hidden !== undefined) {
    return {
      visit: carried(
        findingAt(place, 'focus-visible', `${facts.label} holds focus but is not perceivable: ${hidden}`),
        facts,
      ),
      carry: previous,
    }
  }
  const state: Omit<FocusState, 'facts'> = await focusState(page)
  const focusPlace: FindingPlace = {
    ...place,
    state: place.state === 'normal motion' ? 'focus, normal motion' : 'focus',
  }
  const position: FocusPosition | undefined = await page.evaluate(focusPositionInPage, [LANDMARKS, DIALOGS] as const)
  const order: Visit = focusOrder(focusPlace, facts, previous, position)
  const here: PreviousStop | undefined = position === undefined ? undefined : { position, label: facts.label }
  const obscured: Visit = obscuredVisit(focusPlace, facts, state.samples, carried)
  const appearance: Visit =
    place.state === 'normal motion' ? EMPTY_VISIT : await focusAppearance(page, focusPlace, facts, state)
  return { visit: merged([obscured, appearance, order]), carry: here }
}

// Tab through the page once from its start, judging every rule a focused element answers to.
const tabThrough = async (page: Page, place: FindingPlace, controls: number): Promise<WalkResult> =>
  await walkFocus(page, {
    key: 'Tab',
    limit: walkLimit(controls),
    stopAt: async (previous: PreviousStop | undefined): Promise<WalkStop<PreviousStop>> =>
      await focusStop(page, place, previous),
  })

// What a walk that did not cross the page is reported as, wherever the page was walked.
const gapVisit = (place: FindingPlace, { end }: WalkResult): Visit => {
  const gap: string | undefined = walkGap(end)
  return gap === undefined
    ? EMPTY_VISIT
    : { ...EMPTY_VISIT, findings: [findingAt({ ...place, state: 'keyboard' }, KEYBOARD_WALK_RULE, gap)] }
}

/**
 * Walk a page loaded with normal motion and settled with Tab from its start and with Shift+Tab from its end, judging
 * whether each element reached is perceivable and what covers it, as the interaction pass's normal-motion walks do.
 * @param page the page, loaded and settled with normal motion.
 * @param place where the page is loaded, in the state `normal motion`, which leaves the still pixel checks out.
 * @param controls how many controls discovery counted on the location, which the most stops of a walk follow.
 * @returns the findings of both walks.
 */
export const keyboardWalks = async (page: Page, place: FindingPlace, controls: number): Promise<Visit> => {
  const forward: WalkResult = await tabThrough(page, place, controls)
  const back: Visit = await shiftTabThrough(page, place, { isStill: false, controls }, carried)
  return merged([...forward.visits, gapVisit(place, forward), back])
}

// What a still page is judged by once its keyboard walk has ended. What the keyboard reached is known only
// then; the paste follows, since a field may act on it, and the controls carrying no text are shot last,
// with the page as the keyboard and the paste left it and its focus taken away.
const stillChecks = async (page: Page, place: FindingPlace, walk: WalkResult): Promise<readonly Visit[]> => {
  const pointerOnly: Visit =
    walk.end.kind === 'crossed' ? await pointerOnlyVisit(page, { ...place, state: 'keyboard' }, carried) : EMPTY_VISIT
  const pasted: Visit = await pasteVisit(page, place, carried)
  const graphics: Visit = await graphicContrastVisit(page, place, carried)
  return [pointerOnly, pasted, graphics]
}

// What may lead away from the page, so it is asked last, and once, since neither depends on the width of the window: a
// field that loads a page by itself, and a link that changes the view without loading one.
const leavingChecks = async (
  page: Page,
  item: InteractionPlace,
  place: FindingPlace,
  known: readonly string[],
): Promise<readonly Visit[]> => {
  if (item.motion !== 'reduce' || item.viewport.width !== DESKTOP.width) {
    return []
  }
  const changed: Visit = await changeVisit(page, place, carried)
  const viewed: Visit = item.location.isStory ? EMPTY_VISIT : await viewTitleVisit(page, place, known, carried)
  return [changed, viewed]
}

/** What a visit of the interaction pass takes from the pass it belongs to. */
interface InteractionScope {
  /** Whether the visit drives the page chrome too. */
  readonly drivesChrome: boolean
  /** The paths of the pages the sweep knows, the only ones a link is followed to. */
  readonly known: readonly string[]
}

const interactionVisit = async (page: Page, item: InteractionPlace, scope: InteractionScope): Promise<Visit> => {
  const place: FindingPlace = placeAt(
    page,
    item.location,
    item.viewport,
    item.motion === 'reduce' ? 'resting' : 'normal motion',
  )
  const loaded: readonly BrowserFinding[] = await loadLocation(page, item.location, item.viewport, {
    ...place,
    motion: item.motion,
  })
  const unsettled: readonly BrowserFinding[] = await settleFindings(page, place, item.motion === 'reduce')
  const controls: readonly Locator[] = item.motion === 'reduce' ? await controlsToDrive(page, scope.drivesChrome) : []
  // Pointer geometry is judged still. A normal-motion scroll transition may intentionally cover an earlier panel;
  // the independent keyboard walk must reveal focused controls even through those transitions.
  const hovered: readonly Visit[] =
    item.viewport.width === DESKTOP.width && item.motion === 'reduce'
      ? await hoverEach(page, controls, place, carried)
      : []
  // Loaded afresh for the keyboard, as for the pointer: a story renders only after its preview has started,
  // and a walk that began before it would find nothing to focus and end at its first stop.
  const reloaded: readonly BrowserFinding[] = await loadLocation(page, item.location, item.viewport, {
    ...place,
    motion: item.motion,
  })
  await settleForScan(page, item.motion === 'reduce')
  const isStill: boolean = item.motion === 'reduce'
  if (isStill) {
    await trackKeyboardReach(page)
  }
  const walk: WalkResult = await tabThrough(page, place, item.location.controls)
  const afterWalk: readonly Visit[] = isStill ? await stillChecks(page, place, walk) : []
  // Walked back last, so what the still checks read of the walk forward is left as that walk left it.
  const walkedBack: Visit = await shiftTabThrough(page, place, { isStill, controls: item.location.controls }, carried)
  const health: Visit = await healthOf(page, place)
  // Followed last of all: a link to a section scrolls the page, and one may lead away from it.
  const sections: Visit = isStill ? await sectionLinksVisit(page, place, carried) : EMPTY_VISIT
  const answered: readonly Visit[] = await leavingChecks(page, item, place, scope.known)
  return merged([
    { ...EMPTY_VISIT, findings: [...loaded, ...unsettled, ...reloaded] },
    ...hovered,
    ...walk.visits,
    gapVisit(place, walk),
    ...afterWalk,
    walkedBack,
    health,
    sections,
    ...answered,
  ])
}

/**
 * The interaction pass over one page alone, without the page chrome, which the sweep drives on a page it reached.
 * @param location the page.
 * @param known the paths of the pages the sweep knows, the only ones a link is followed to.
 * @returns the pass's visits of it, in order.
 */
export const interactionSteps = (location: SweepLocation, known: readonly string[]): readonly PageStep[] =>
  interactionPlan([location]).places.map(
    (item: InteractionPlace): PageStep => ({
      pass: 'interaction',
      units: placeUnits(item),
      visit: async (page: Page): Promise<Visit> => await interactionVisit(page, item, { drivesChrome: false, known }),
    }),
  )

const INTERACTION_RULES: readonly string[] = [
  'obscured',
  'focus-obscured',
  'focus-visible',
  'focus-contrast',
  FORCED_COLORS_RULE,
  'focus-order',
  SECTION_RULE,
  'pointer-only',
  KEYBOARD_WALK_RULE,
  'paste-blocked',
  'graphic-contrast',
  ...HOVER_RULES,
  CHANGE_RULE,
  STALE_TITLE_RULE,
]

/**
 * Drive every control of one shard of the locations into hover and keyboard focus, and judge contrast,
 * reach and focus visibility, what only a pointer can operate, whether sign-in fields accept a paste, and
 * whether controls that carry no text stand out from what lies beneath them.
 * @param page the test's page.
 * @param shard the part of the pass this test visits.
 */
export const expectInteractionStates = async (page: Page, shard: Shard): Promise<void> => {
  test.info().skip(!isChromium(page), 'the interaction pass runs in Chromium')
  const discovery: Discovery = readDiscovery(test.info())
  const { places, chromePlaces }: InteractionPlan = interactionPlan(discovery.locations)
  const known: readonly string[] = discovery.locations
    .filter((location: SweepLocation): boolean => !location.isStory)
    .map((location: SweepLocation): string => new URL(location.url).pathname)
  const budget: Budget = armBudget(page, 'interaction', shard, passUnits(places, placeUnits))
  await preparePage(page)
  const { visits, taken }: ShardVisits<InteractionPlace> = await visitAll(places, {
    budget,
    labelOf: itemLabel,
    unitsOf: placeUnits,
    visit: async (item: InteractionPlace, index: number): Promise<Visit> =>
      await interactionVisit(page, item, { drivesChrome: chromePlaces.has(index), known }),
  })
  finishPass(page, {
    budget,
    pass: 'interaction',
    visits,
    judgedRules: INTERACTION_RULES,
    locations: shardLocations(taken, locationOfItem),
  })
}
