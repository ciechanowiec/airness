// The keyboard walks of the interaction pass, and how a focused element is measured and judged for what covers
// it. A walk presses one key through the page and judges each element it reaches: forward with Tab from the
// page's start, judging every focus rule, and back with Shift+Tab from its end, judging only what covers the
// element, which the walk forward cannot reach the way a reader coming back up the page does. The page functions
// are self-contained: Playwright ships them as text.
import type { Page } from '@playwright/test'
import type { AccessibilityLevel } from '#src/accessibility-levels'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import {
  type FocusObscuring,
  type FocusSample,
  focusSampleShares,
  obscuringContent,
} from '#src/browser/scan/browser-rules'
import type { PerimeterBox } from '#src/browser/scan/focus-perimeter'
import { isPerceivableWithin } from '#src/browser/scan/perceivable'
import { settleForScan } from '#src/browser/settle'
import { onFreshStack } from '#src/browser/sweep/fresh-stack'
import {
  type ComputedStyleOf,
  type DomDocument,
  type DomElement,
  type DomRect,
  type DomStyle,
  EMPTY_VISIT,
  merged,
  type Visit,
} from '#src/browser/sweep/sweep-shared'
import { projectSettings } from '#src/project-settings'
import type { CarryFinding } from './sweep-pointer-only.js'
import { type Landing, nextOf, type WalkEnd, walkLimit } from './walk-policy.js'

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument
declare const getComputedStyle: ComputedStyleOf
declare const scrollY: number

/** Where the focused element is, and its shape. */
export interface FocusMeasurement {
  readonly box: readonly [number, number, number, number]
  /** Its box fragments in the viewport, one per line for an inline element that wraps. */
  readonly fragments: readonly PerimeterBox[]
  /** Its computed corner radii, top-left, top-right, bottom-right and bottom-left. */
  readonly radii: readonly string[]
  readonly width: number
  readonly height: number
}

/**
 * Measures the focused element in the page: its box, its fragments and its corner radii, with the viewport's size.
 * @returns the measurement, or undefined when nothing but the body holds focus.
 */
export const focusShapeInPage = (): FocusMeasurement | undefined => {
  const active: DomElement | null = document.activeElement
  if (active === null || active === document.body) {
    return undefined
  }
  const box: DomRect = active.getBoundingClientRect()
  const style: DomStyle = getComputedStyle(active)
  return {
    box: [box.left, box.top, box.right, box.bottom],
    fragments: Array.from(
      active.getClientRects(),
      (fragment: DomRect): PerimeterBox => ({
        left: fragment.left,
        top: fragment.top,
        right: fragment.right,
        bottom: fragment.bottom,
      }),
    ),
    radii: [
      'border-top-left-radius',
      'border-top-right-radius',
      'border-bottom-right-radius',
      'border-bottom-left-radius',
    ].map((property: string): string => style.getPropertyValue(property)),
    width: document.documentElement.clientWidth,
    height: document.documentElement.clientHeight,
  }
}

/**
 * Whether content covers the focused element at each point. Fixed or sticky content that does not hold the element
 * covers it. So does ordinary content drawn over an element that itself lies on fixed or sticky content, as a later
 * panel scrolls over a pinned one, once that content paints something there: a transparent wrapper the browser
 * answers for a point still lets the element show. Each point is placed on the element's box as it is now, so an
 * element that has moved since it was measured is asked about where it is.
 * @param shares the points of the element, each as its share of the box's width and height from its top left corner.
 * @returns at each point, whether it is covered and by what.
 */
export const focusSamplesInPage = (shares: readonly (readonly [number, number])[]): readonly FocusSample[] => {
  const active: DomElement | null = document.activeElement
  if (active === null) {
    return []
  }
  const pinned = (element: DomElement | null): DomElement | null =>
    element === null || ['fixed', 'sticky'].includes(getComputedStyle(element).position)
      ? element
      : pinned(element.parentElement)
  const describe = (element: DomElement): string =>
    [element.tagName.toLowerCase(), ...(element.id.length > 0 ? [element.id] : [])].join('#')
  // The element under the lowest ancestor the hit shares with the focused one, on the hit's side: the panel that
  // lies over the focused element's own.
  const branchOf = (hit: DomElement): DomElement =>
    hit.parentElement === null || hit.parentElement.contains(active) ? hit : branchOf(hit.parentElement)
  // Whether an element draws anything of its own: a ground, a picture, replaced content or text.
  const hasPaint = (element: DomElement, style: DomStyle): boolean =>
    /^(?:img|video|canvas|svg|iframe|picture)$/iu.test(element.tagName) ||
    style.getPropertyValue('background-image') !== 'none' ||
    !/^(?:transparent|rgba\([^)]*,\s*0\))$/u.test(style.getPropertyValue('background-color')) ||
    Array.from(element.childNodes).some(
      (child: ChildNode): boolean => child.nodeType === Node.TEXT_NODE && (child.textContent ?? '').trim() !== '',
    )
  // Whether the hit and what holds it up to its branch all show, and one of them draws the point.
  const isPainted = (element: DomElement, branch: DomElement, hasDrawn: boolean): boolean => {
    const style: DomStyle = getComputedStyle(element)
    const isDrawn: boolean = hasDrawn || hasPaint(element, style)
    const parent: DomElement | null = element === branch ? null : element.parentElement
    const isShown: boolean = Number(style.getPropertyValue('opacity')) !== 0
    return isShown && (parent === null ? isDrawn : isPainted(parent, branch, isDrawn))
  }
  const holder: DomElement | null = pinned(active)
  const coverOf = (hit: DomElement): DomElement | null => {
    const fixed: DomElement | null = pinned(hit)
    if (fixed !== null) {
      return fixed.contains(active) ? null : fixed
    }
    const branch: DomElement = branchOf(hit)
    return holder !== null && !holder.contains(hit) && isPainted(hit, branch, false) ? branch : null
  }
  const box: DomRect = active.getBoundingClientRect()
  return shares.map(([shareX, shareY]: readonly [number, number]): FocusSample => {
    const hit: DomElement | null = document.elementFromPoint(box.x + shareX * box.width, box.y + shareY * box.height)
    const cover: DomElement | null = hit === null || active.contains(hit) || hit.contains(active) ? null : coverOf(hit)
    return {
      isCovered: cover !== null,
      coveredBy: cover === null ? '' : describe(cover),
    }
  })
}

/** One stop of a keyboard walk, and what the walk tells the stop after it. */
export interface WalkStop<Carry> {
  readonly visit: Visit
  readonly carry: Carry | undefined
}

// The level the project holds focus under pinned content to: a control hidden whole at AA, any part at AAA.
const FOCUS_OBSCURED_LEVEL: AccessibilityLevel = projectSettings.accessibilityFocusObscured

/**
 * Whether content hides any part of the focused element, as the focus rules report it.
 * @param place where the element is focused.
 * @param facts the element and the exemptions above it.
 * @param samples whether each of its points is covered.
 * @param carry how a finding is judged against the element's exemptions.
 * @returns the visit carrying the finding, or nothing when every point shows.
 */
export const obscuredVisit = (
  place: FindingPlace,
  facts: TargetFacts,
  samples: readonly FocusSample[],
  carry: CarryFinding,
): Visit => {
  const covering: FocusObscuring | undefined = obscuringContent(samples, FOCUS_OBSCURED_LEVEL)
  if (covering === undefined) {
    return EMPTY_VISIT
  }
  const share: string = covering.isEntire ? 'entirely' : 'partly'
  return carry(
    findingAt(place, 'focus-obscured', `${facts.label} is focused and ${share} hidden by ${covering.coveredBy}`),
    facts,
  )
}

/** Where a keyboard walk is: how many controls it judged, what the last told it, and the presses at one place. */
interface Walked<Carry> {
  readonly made: number
  readonly carry: Carry | undefined
  readonly inside: number
}

/** What a walk, or what is left of one, came to: the visit of each stop, and how it ended. */
export interface WalkResult {
  readonly visits: readonly Visit[]
  readonly end: WalkEnd
}

/** Where every keyboard walk starts: nothing visited, nothing told. */
const WALK_START: Walked<never> = { made: 0, carry: undefined, inside: 0 }

/** A keyboard walk: the key it presses, the most stops it takes, and how each stop it reaches is judged. */
export interface Walk<Carry> {
  readonly key: 'Tab' | 'Shift+Tab'
  readonly limit: number
  readonly stopAt: (carry: Carry | undefined) => Promise<WalkStop<Carry>>
}

/** What the page keeps of a walk: where focus is, each place it came to, and each control of the document it was in. */
interface WalkMemory {
  /** The control of the document that holds focus, and the element inside it that does. */
  held: readonly [Element, Element] | undefined
  /** The number of the place the last press left focus at, -1 before the first. */
  before: number
  readonly places: Element[]
  readonly controls: Element[]
}

/** Where the page keeps it. */
declare const window: { airnessWalk?: WalkMemory }

/* eslint-disable functional/immutable-data -- the page's own memory of the walk, which no value handed back and forth could hold, since it is made of elements */
const forgetWalkInPage = (): void => {
  window.airnessWalk = { held: undefined, before: -1, places: [], controls: [] }
}

// Where focus is now, and whether it is in the page at all. The document names a component or a frame for every control
// inside it, so focus is followed into each open shadow root and each frame of the page's own origin.
const isFocusInPage = (): boolean => {
  const innermost = (element: Element): Element => {
    const inner: Element | null | undefined =
      element.shadowRoot?.activeElement ??
      (element instanceof HTMLIFrameElement ? element.contentDocument?.activeElement : undefined)
    return inner === null || inner === undefined ? element : innermost(inner)
  }
  const control: Element | null = document.activeElement
  const isInPage: boolean = control !== null && control !== document.body
  if (window.airnessWalk !== undefined) {
    window.airnessWalk.held = control !== null && isInPage ? [control, innermost(control)] : undefined
  }
  return isInPage
}

// The elements themselves are remembered rather than their positions, which a page that draws more content above a
// control, or takes a row of a long list away, gives to others. Only a control the page draws anew once focus leaves it
// is told by what it shows, since it is another element at every pass and the walk would never end.
const landingInPage = (): Landing | undefined => {
  const memory: WalkMemory | undefined = window.airnessWalk
  if (memory?.held === undefined) {
    return undefined
  }
  const { before, places, controls } = memory
  const [control, focused] = memory.held
  const isGone: boolean = places[before]?.isConnected === false
  const isDrawnAnew = (place: Element): boolean =>
    isGone && !place.isConnected && place.textContent === focused.textContent
  const known: number = places.findLastIndex((place: Element): boolean => place === focused || isDrawnAnew(place))
  const isJudged: boolean = controls.includes(control)
  if (known === -1) {
    places.push(focused)
  }
  if (!isJudged) {
    controls.push(control)
  }
  memory.before = known === -1 ? places.length - 1 : known
  return { place: known === -1 ? undefined : known, before, isJudged }
}
/* eslint-enable functional/immutable-data -- nothing else of the page is written */

// Where a press of the key left focus, and the control that holds it, or nothing once focus is out of the page.
const pressed = async (page: Page, key: string): Promise<readonly [Landing, TargetFacts] | undefined> => {
  await page.keyboard.press(key)
  const landing: Landing | undefined = (await page.evaluate(isFocusInPage))
    ? await page.evaluate(landingInPage)
    : undefined
  const facts: TargetFacts | undefined = landing === undefined ? undefined : await targetFacts(page, null)
  return landing === undefined || facts === undefined ? undefined : [landing, facts]
}

const walkOnward = async <Carry>(page: Page, walk: Walk<Carry>, walked: Walked<Carry>): Promise<WalkResult> => {
  if (walked.made >= walk.limit) {
    return { visits: [], end: { kind: 'limit', stops: walk.limit } }
  }
  // The rest of the walk, on a stack of its own, so the calls of each stop record its frames rather than a frame
  // for every stop before it.
  const walkOn = async (onward: Walked<Carry>): Promise<WalkResult> =>
    await onFreshStack(async (): Promise<WalkResult> => await walkOnward(page, walk, onward))
  const reached: readonly [Landing, TargetFacts] | undefined = await pressed(page, walk.key)
  if (reached === undefined) {
    return { visits: [], end: { kind: 'crossed' } }
  }
  const [landing, facts] = reached
  const next: ReturnType<typeof nextOf> = nextOf(landing, facts.label, walked.inside)
  if (next === 'press') {
    return await walkOn({ ...walked, inside: landing.place === undefined ? 0 : walked.inside + 1 })
  }
  if (next !== 'judge') {
    return { visits: [], end: next }
  }
  const judged: WalkStop<Carry> = await walk.stopAt(walked.carry)
  const rest: WalkResult = await walkOn({ made: walked.made + 1, carry: judged.carry, inside: 0 })
  return { ...rest, visits: [judged.visit, ...rest.visits] }
}

/**
 * Press the walk's key through the page once from where focus is: each stop is judged, and the walk ends when
 * focus leaves the document or comes back to an element already visited. Where focus went is read before anything is
 * judged, and a visited element is not judged again, so focus is left where the walk ended for the checks after it.
 * @param page the page.
 * @param walk the key and how each stop is judged.
 * @returns each stop's visit, and how the walk ended.
 */
export const walkFocus = async <Carry>(page: Page, walk: Walk<Carry>): Promise<WalkResult> => {
  await page.evaluate(forgetWalkInPage)
  return await walkOnward(page, walk, WALK_START)
}

/** The attribute of the mark the backward walk starts from, after everything else on the page. */
const WALK_END_ATTRIBUTE: string = 'data-airness-walk-end'

// Puts focus where a reader who has reached the end of the page leaves it: on a mark after everything else,
// which takes no room and no Tab stop of its own, so the next Shift+Tab moves to the page's last control. The
// browser scrolls the mark into view as it takes focus, as it scrolls the end into view for a reader there.
const focusEndInPage = (attribute: string): void => {
  const mark: HTMLSpanElement = document.createElement('span')
  mark.setAttribute(attribute, '')
  mark.setAttribute('tabindex', '-1')
  for (const [name, value] of [
    ['display', 'block'],
    ['height', '0'],
    ['overflow', 'hidden'],
    ['outline', 'none'],
  ] as const) {
    mark.style.setProperty(name, value)
  }
  document.body.append(mark)
  mark.focus()
}

const removeEndInPage = (attribute: string): void => {
  document.querySelector(`[${CSS.escape(attribute)}]`)?.remove()
}

// How long the page's scroll must hold still after a press before the focused element is judged, how long the
// wait may last, and how often the scroll is read, in milliseconds.
const SCROLL_QUIET_MS: number = 120
const SCROLL_CEILING_MS: number = 1500
const SCROLL_POLL_MS: number = 16

// Waits until the document's scroll has held still for the quiet period, or the ceiling passes, so a page that
// scrolls the focused element into view itself, smoothly, is judged once it got there. A timer rather than an
// animation frame, so a page that stops drawing cannot stall it.
const scrollRestInPage = async ([quietMs, ceilingMs, pollMs]: readonly [number, number, number]): Promise<void> => {
  const startedAt: number = performance.now()
  const watch = async (last: number, since: number): Promise<void> => {
    await new Promise<void>((resolve: () => void): void => {
      setTimeout(resolve, pollMs)
    })
    const now: number = performance.now()
    const current: number = scrollY
    const hasMoved: boolean = current !== last
    if ((!hasMoved && now - since >= quietMs) || now - startedAt >= ceilingMs) {
      return
    }
    await watch(current, hasMoved ? now : since)
  }
  await watch(scrollY, startedAt)
}

/**
 * Wait until the page has stopped scrolling, or for as long as a page may take to.
 * @param page the page.
 */
export const scrollRest = async (page: Page): Promise<void> => {
  await page.evaluate(scrollRestInPage, [SCROLL_QUIET_MS, SCROLL_CEILING_MS, SCROLL_POLL_MS] as const)
}

// One stop of the backward walk, judged only for what covers it. Whether focus shows, how it contrasts and the
// order it moves in are judged on the walk forward; the order rule reads Tab order, which this walk reverses. An
// element that is not perceivable is reported by the walk forward and not judged for what covers it.
const backwardStop = async (page: Page, place: FindingPlace, carry: CarryFinding): Promise<WalkStop<never>> => {
  await scrollRest(page)
  const facts: TargetFacts | undefined = await targetFacts(page, null)
  if (facts === undefined || !(await isPerceivableWithin(page.locator(':focus')))) {
    return { visit: EMPTY_VISIT, carry: undefined }
  }
  const measured: FocusMeasurement | undefined = await page.evaluate(focusShapeInPage)
  const shares: readonly (readonly [number, number])[] =
    measured === undefined ? [] : focusSampleShares(measured.box, measured)
  const samples: readonly FocusSample[] = shares.length === 0 ? [] : await page.evaluate(focusSamplesInPage, shares)
  const backwardPlace: FindingPlace = {
    ...place,
    state: place.state === 'normal motion' ? 'focus by Shift+Tab, normal motion' : 'focus by Shift+Tab',
  }
  return { visit: obscuredVisit(backwardPlace, facts, samples, carry), carry: undefined }
}

/** How a backward walk goes. */
interface BackwardWalk {
  readonly isStill: boolean
  readonly controls: number
}

/**
 * Shift+Tab through the page once from its end, judging what covers each element reached. A control on a pinned
 * panel that a later panel has scrolled over lies in the viewport, so the browser takes it for being in view and
 * does not scroll to it; only a walk back reaches it from below, where the later panel covers it.
 * @param page the page, loaded and settled.
 * @param place where the page is loaded.
 * @param walk how the walk goes.
 * @param walk.isStill whether the page is held still, as the walk forward settled it.
 * @param walk.controls how many controls discovery counted on the page, which the most stops of the walk follow.
 * @param carry how a finding is judged against the element's exemptions.
 * @returns the findings of the walk.
 */
export const shiftTabThrough = async (
  page: Page,
  place: FindingPlace,
  { isStill, controls }: BackwardWalk,
  carry: CarryFinding,
): Promise<Visit> => {
  await page.evaluate(focusEndInPage, WALK_END_ATTRIBUTE)
  await settleForScan(page, isStill)
  try {
    const walked: WalkResult = await walkFocus(page, {
      key: 'Shift+Tab',
      limit: walkLimit(controls),
      stopAt: async (): Promise<WalkStop<never>> => await backwardStop(page, place, carry),
    })
    return merged(walked.visits)
  } finally {
    await page.evaluate(removeEndInPage, WALK_END_ATTRIBUTE)
  }
}
