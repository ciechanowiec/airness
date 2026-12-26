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

/** Where a keyboard walk is: the elements it has visited, what the stop before told it, and the presses inside it. */
export interface Walked<Carry> {
  readonly seen: ReadonlySet<string>
  readonly carry: Carry | undefined
  readonly last: string | undefined
  readonly inside: number
}

/** Where every keyboard walk starts: nothing visited, nothing told. */
export const WALK_START: Walked<never> = { seen: new Set<string>(), carry: undefined, last: undefined, inside: 0 }

/** A keyboard walk: the key it presses, and how each stop it reaches is judged. */
export interface Walk<Carry> {
  readonly key: 'Tab' | 'Shift+Tab'
  readonly stopAt: (carry: Carry | undefined) => Promise<WalkStop<Carry>>
}

// A date, time or similar field takes a Tab press for each of its parts while focus stays on the one element, so
// a press that leaves focus where the stop before left it moves within that control rather than coming back to
// it. The walk presses on without judging the control again, because judging takes focus off it and the next press
// would enter it at its first part once more. Judged once, the field is entered twice, so the fullest one, a date and
// time down to the millisecond in a locale of twelve hours, keeps focus for nine presses. Beyond this many, the
// control is taken to hold focus.
const MAX_PRESSES_INSIDE: number = 10

/**
 * Press the walk's key through the page once from where focus is: each stop is judged, and the walk ends when
 * focus leaves the document or comes back to an element already visited. Where focus went is read before anything is
 * judged, and a visited element is not judged again, so focus is left where the walk ended for the checks after it.
 * @param page the page.
 * @param walk the key and how each stop is judged.
 * @param remaining how many more stops the walk may judge.
 * @param walked where the walk is.
 * @returns each stop's visit.
 */
export const walkFocus = async <Carry>(
  page: Page,
  walk: Walk<Carry>,
  remaining: number,
  walked: Walked<Carry>,
): Promise<readonly Visit[]> => {
  if (remaining <= 0) {
    return []
  }
  // The rest of the walk, on a stack of its own, so the calls of each stop record its frames rather than a frame
  // for every stop before it.
  const walkOn = async (left: number, onward: Walked<Carry>): Promise<readonly Visit[]> =>
    await onFreshStack(async (): Promise<readonly Visit[]> => await walkFocus(page, walk, left, onward))
  await page.keyboard.press(walk.key)
  const reached: TargetFacts | undefined = await targetFacts(page, null)
  const key: string | undefined = reached?.key
  if (key !== undefined && key === walked.last && walked.inside < MAX_PRESSES_INSIDE) {
    return await walkOn(remaining, { ...walked, inside: walked.inside + 1 })
  }
  if (key === undefined || walked.seen.has(key)) {
    return []
  }
  const stop: WalkStop<Carry> = await walk.stopAt(walked.carry)
  return [
    stop.visit,
    ...(await walkOn(remaining - 1, {
      seen: new Set<string>([...walked.seen, key]),
      carry: stop.carry,
      last: key,
      inside: 0,
    })),
  ]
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

/** How far the backward walk may go, and whether the page is held still, as the walk forward settled it. */
export interface BackwardWalk {
  readonly cap: number
  readonly isStill: boolean
}

/**
 * Shift+Tab through the page once from its end, judging what covers each element reached. A control on a pinned
 * panel that a later panel has scrolled over lies in the viewport, so the browser takes it for being in view and
 * does not scroll to it; only a walk back reaches it from below, where the later panel covers it.
 * @param page the page, loaded and settled.
 * @param place where the page is loaded.
 * @param walk how far the walk may go.
 * @param walk.cap how many stops the walk may judge.
 * @param walk.isStill whether the page is held still, as the walk forward settled it.
 * @param carry how a finding is judged against the element's exemptions.
 * @returns the findings of the walk.
 */
export const shiftTabThrough = async (
  page: Page,
  place: FindingPlace,
  { cap, isStill }: BackwardWalk,
  carry: CarryFinding,
): Promise<Visit> => {
  await page.evaluate(focusEndInPage, WALK_END_ATTRIBUTE)
  await settleForScan(page, isStill)
  try {
    return merged(
      await walkFocus(
        page,
        { key: 'Shift+Tab', stopAt: async (): Promise<WalkStop<never>> => await backwardStop(page, place, carry) },
        cap,
        WALK_START,
      ),
    )
  } finally {
    await page.evaluate(removeEndInPage, WALK_END_ATTRIBUTE)
  }
}
