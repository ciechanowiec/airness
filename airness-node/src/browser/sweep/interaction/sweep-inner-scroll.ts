// The scrolling pass's check that an inner scroller answers a horizontal wheel gesture both ways (rule
// `scroll-blocked`). Every box that lets its content run wider than itself is brought into view, and a sideways wheel
// gesture is aimed at its middle towards each edge in turn; the verdict is in `inner-scroll-policy`. The page
// functions are self-contained: Playwright ships them to the page as text.
import type { Page } from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import {
  type ComputedStyleOf,
  type DomDocument,
  type DomElement,
  EMPTY_VISIT,
  merged,
  type Visit,
} from '#src/browser/sweep/sweep-shared'
import {
  gestureDelta,
  isSidewaysScroller,
  MAX_SCROLLERS,
  roomToward,
  SCROLL_BLOCKED_RULE,
  type ScrollerPosition,
  scrollBlockedMessage,
  type WheelDirection,
  type WheelReading,
  wheelOrder,
} from './inner-scroll-policy.js'
import type { CarryFinding } from './sweep-pointer-only.js'

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument
declare const getComputedStyle: ComputedStyleOf
declare const setTimeout: (callback: () => void, delayMs: number) => unknown

/** The attribute naming, for one reading, each box that may scroll sideways by its index. */
const SCROLLER_ATTRIBUTE: string = 'data-airness-scroller'

/** How long a gesture may take to move a scroller, and how long it must then hold still, in milliseconds. */
const MOVE_CEILING_MS: number = 1000
const MOVE_QUIET_MS: number = 120
const MOVE_POLL_MS: number = 16

/** What the page reports of a box that may scroll sideways. */
interface ScrollerFacts {
  readonly overflowX: string
  readonly scrollWidth: number
  readonly clientWidth: number
}

// Marks every rendered box whose overflow lets a reader scroll it sideways, outside inert and hidden content, with
// what decides whether its content runs wider than it.
const scrollersInPage = (attribute: string): readonly ScrollerFacts[] =>
  Array.from(document.querySelectorAll('*'))
    .filter((element: DomElement): boolean => {
      const overflow: string = getComputedStyle(element).overflowX
      return (
        (overflow === 'auto' || overflow === 'scroll') &&
        element.checkVisibility() &&
        element.closest('[inert], [aria-hidden="true"]') === null
      )
    })
    .map((element: DomElement, index: number): ScrollerFacts => {
      element.setAttribute(attribute, String(index))
      return {
        overflowX: getComputedStyle(element).overflowX,
        scrollWidth: element.scrollWidth,
        clientWidth: element.clientWidth,
      }
    })

/** Where a scroller stands once it is in view, and whether a gesture aimed at its middle reaches it. */
interface ScrollerAim {
  readonly position: ScrollerPosition
  readonly across: number
  readonly down: number
  readonly clientWidth: number
  readonly isReached: boolean
}

// Brings the scroller into view and reads where it stands and whether its middle is its own: a box laid over it
// would take the gesture.
const aimInPage = (selector: string): ScrollerAim | undefined => {
  const scroller: DomElement | null = document.querySelector(selector)
  if (scroller === null) {
    return undefined
  }
  scroller.scrollIntoView({ block: 'center', inline: 'nearest', behavior: 'instant' })
  const box: DOMRect = scroller.getBoundingClientRect()
  const middle: number = 2
  const across: number = box.left + box.width / middle
  const down: number = box.top + box.height / middle
  const hit: Element | null = document.elementFromPoint(across, down)
  return {
    position: {
      scrollLeft: scroller.scrollLeft,
      maximum: scroller.scrollWidth - scroller.clientWidth,
      isRightToLeft: getComputedStyle(scroller).direction === 'rtl',
    },
    across,
    down,
    clientWidth: scroller.clientWidth,
    isReached: hit !== null && scroller.contains(hit),
  }
}

// Waits until the scroller has moved from where it stood and held still for the quiet period, or the ceiling
// passes, and answers where it stands. A timer rather than an animation frame, so a page that stops drawing cannot
// stall it.
const movedInPage = async ([selector, from, ceilingMs, quietMs, pollMs]: readonly [
  string,
  number,
  number,
  number,
  number,
]): Promise<number> => {
  const scroller: DomElement | null = document.querySelector(selector)
  const startedAt: number = performance.now()
  const watch = async (last: number, since: number): Promise<number> => {
    await new Promise<void>((resolve: () => void): void => {
      setTimeout(resolve, pollMs)
    })
    const now: number = performance.now()
    const current: number = scroller?.scrollLeft ?? from
    const hasSettled: boolean = current !== from && current === last && now - since >= quietMs
    if (hasSettled || now - startedAt >= ceilingMs) {
      return current
    }
    return await watch(current, current === last ? since : now)
  }
  return await watch(from, startedAt)
}

const restoreInPage = ([selector, left]: readonly [string, number]): void => {
  document.querySelector(selector)?.scrollTo({ left, behavior: 'instant' })
}

const unmarkInPage = (attribute: string): void => {
  const marked: readonly Element[] = Array.from(document.querySelectorAll(`[${CSS.escape(attribute)}]`))
  for (const element of marked) {
    element.removeAttribute(attribute)
  }
}

// One gesture towards one edge, from where the scroller stands, and what it did.
const gesture = async (
  page: Page,
  selector: string,
  aim: ScrollerAim,
  direction: WheelDirection,
): Promise<{ readonly reading: WheelReading; readonly position: ScrollerPosition }> => {
  await page.mouse.move(aim.across, aim.down)
  await page.mouse.wheel(gestureDelta(aim.clientWidth, direction), 0)
  const after: number = await page.evaluate(movedInPage, [
    selector,
    aim.position.scrollLeft,
    MOVE_CEILING_MS,
    MOVE_QUIET_MS,
    MOVE_POLL_MS,
  ] as const)
  return {
    reading: {
      direction,
      room: roomToward(aim.position, direction),
      moved: Math.abs(after - aim.position.scrollLeft),
    },
    position: { ...aim.position, scrollLeft: after },
  }
}

const scrollerVisit = async (page: Page, place: FindingPlace, index: number, carry: CarryFinding): Promise<Visit> => {
  const selector: string = `[${SCROLLER_ATTRIBUTE}="${String(index)}"]`
  const aim: ScrollerAim | undefined = await page.evaluate(aimInPage, selector)
  if (aim?.isReached !== true) {
    return EMPTY_VISIT
  }
  const [first, second]: readonly [WheelDirection, WheelDirection] = wheelOrder(aim.position)
  const there: Awaited<ReturnType<typeof gesture>> = await gesture(page, selector, aim, first)
  const back: Awaited<ReturnType<typeof gesture>> = await gesture(
    page,
    selector,
    { ...aim, position: there.position },
    second,
  )
  await page.evaluate(restoreInPage, [selector, aim.position.scrollLeft] as const)
  const facts: TargetFacts | undefined = await targetFacts(page, selector)
  const message: string | undefined = scrollBlockedMessage(facts?.label ?? 'a scroller', [there.reading, back.reading])
  return message === undefined ? EMPTY_VISIT : carry(findingAt(place, SCROLL_BLOCKED_RULE, message), facts)
}

/**
 * Drive every inner scroller of the page whose content runs wider than it with a horizontal wheel gesture towards
 * each edge, and judge whether both moved it. The page is left with no mark of the check, each scroller where it
 * stood, and the document scrolled to the last one driven.
 * @param page the page, loaded and settled.
 * @param place where findings are made.
 * @param carry how a finding on an element is judged against the exemptions above it.
 * @returns the visit carrying the findings.
 */
export const innerScrollVisit = async (page: Page, place: FindingPlace, carry: CarryFinding): Promise<Visit> => {
  const facts: readonly ScrollerFacts[] = await page.evaluate(scrollersInPage, SCROLLER_ATTRIBUTE)
  const driven: readonly number[] = facts
    .flatMap((scroller: ScrollerFacts, index: number): readonly number[] =>
      isSidewaysScroller(scroller.overflowX, scroller.scrollWidth, scroller.clientWidth) ? [index] : [],
    )
    .slice(0, MAX_SCROLLERS)
  try {
    const visits: readonly Visit[] = await driven.reduce(
      async (earlier: Promise<readonly Visit[]>, index: number): Promise<readonly Visit[]> => [
        ...(await earlier),
        await scrollerVisit(page, place, index, carry),
      ],
      Promise.resolve<readonly Visit[]>([]),
    )
    return merged(visits)
  } finally {
    await page.evaluate(unmarkInPage, SCROLLER_ATTRIBUTE)
  }
}
