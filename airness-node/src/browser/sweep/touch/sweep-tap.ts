// The sweep's touch pass (rules `tap-ignored`, `field-zoom` and `select-clipped`): on a touch phone, the size of the
// text in every field and the room of every select are read, and every element that presents as something to
// operate is tapped, and the page is watched for any answer. One route per template and one story per
// component are visited, still, at the phone's viewport, in a context that emulates touch, so a page that
// asks whether the device can hover or which pointer pressed is answered as a phone answers. An element the
// tap answered is tapped on a page loaded afresh for the next, so no answer leaves its state behind. An element
// the tap left unanswered is clicked with a mouse on the same page in a second browser context at the same
// width that does not emulate touch, and only one the click answers is reported. Every verdict is decided in
// `tap-policy`; the page functions are self-contained: Playwright ships them as text.
import { type Browser, type BrowserContext, type Page, test } from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { classifyHitTarget, type HitTargetProbe } from '#src/browser/scan/a11y-hit-target'
import { type BrowserFinding, type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { PHONE } from '#src/browser/scan/browser-viewports'
import { settleFindings } from '#src/browser/scan/scanner'
import { settleForScan } from '#src/browser/settle'
import { probeOf } from '#src/browser/sweep/interaction/sweep-hit-target'
import { carried } from '#src/browser/sweep/interaction/sweep-interaction'
import { revealInWindowInPage } from '#src/browser/sweep/interaction/sweep-pointer-only'
import {
  armBudget,
  type Budget,
  type ComputedStyleOf,
  type Discovery,
  type DomDocument,
  EMPTY_VISIT,
  finishPass,
  healthOf,
  isChromium,
  loadLocation,
  merged,
  type PageStep,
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
import { type FieldReading, readFieldZoom } from './sweep-field-zoom.js'
import { readSelectText } from './sweep-select-text.js'
import { hasOutwardAnswer, isAnsweredWithin, startTapWatch, type TapReading } from './sweep-tap-answer.js'
import { type TapFacts, TOUCH_RULES, tapIgnoredMessage, tapSignal } from './tap-policy.js'

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument
declare const getComputedStyle: ComputedStyleOf

/** The attribute naming, for one reading, each element a tap may be aimed at, by its index. */
const CANDIDATE_ATTRIBUTE: string = 'data-airness-tap'

// A page full of clickable tiles reports its first few; each tap may cost a fresh load, and the rest add
// nothing an agent repairing the first would not find.
const MAX_TAPPED: number = 20

/** How long a loaded page may keep the network busy before it is pressed regardless, in milliseconds. */
const IDLE_MS: number = 3000

/** An element a tap may be aimed at: its index among all the document's elements, and what it shows. */
interface TapCandidate {
  readonly element: number
  readonly facts: TapFacts
}

// Every element a tap may be aimed at, marked with its index among all the document's elements, which names
// it alike in every context the page is loaded in, with what decides whether it is. The test for presenting is
// repeated here only to keep the reading small; the policy decides.
const tapFactsInPage = (attribute: string): readonly TapCandidate[] => {
  const earlier: readonly Element[] = Array.from(document.querySelectorAll(`[${CSS.escape(attribute)}]`))
  for (const marked of earlier) {
    marked.removeAttribute(attribute)
  }
  // The buttons a form answers by itself: a submit, reset or image button inside a form or naming one.
  const formButtons: string =
    ':is(button:not([type]), button[type="submit" i], button[type="reset" i], input[type="submit" i], ' +
    'input[type="reset" i], input[type="image" i]):is(form *, [form])'
  const read = (element: Element): TapFacts => {
    const type: unknown = Reflect.get(element, 'type')
    return {
      tag: element.tagName.toLowerCase(),
      type: typeof type === 'string' ? type.toLowerCase() : '',
      role: (element.getAttribute('role') ?? '').trim().split(/\s+/u, 1)[0] ?? '',
      hasOnclick: element.hasAttribute('onclick'),
      cursor: getComputedStyle(element).cursor,
      parentCursor: getComputedStyle(element.parentElement ?? element).cursor,
      hasHref: element.matches('a[href], area[href]'),
      isFormButton: element.matches(formButtons),
      isLabelOfControl: element instanceof HTMLLabelElement && element.control !== null,
      isEditable: element instanceof HTMLElement && element.isContentEditable,
      isDisabled: element.matches(':disabled, [aria-disabled="true"], [aria-disabled="true"] *'),
      isInert: element.closest('[inert]') !== null,
      isRendered: element.checkVisibility({ visibilityProperty: true, opacityProperty: true }),
      isRoot: element.matches(':root, body'),
    }
  }
  const presenting: readonly (readonly [Element, TapCandidate])[] = Array.from(
    document.querySelectorAll('*'),
    (element: Element, index: number): readonly [Element, TapCandidate] => [
      element,
      { element: index, facts: read(element) },
    ],
  ).filter(
    ([, { facts }]: readonly [Element, TapCandidate]): boolean =>
      facts.tag === 'button' ||
      facts.tag === 'input' ||
      facts.role !== '' ||
      facts.hasOnclick ||
      (facts.cursor === 'pointer' && facts.parentCursor !== 'pointer'),
  )
  return presenting.map(([element, candidate]: readonly [Element, TapCandidate]): TapCandidate => {
    element.setAttribute(attribute, String(candidate.element))
    return candidate
  })
}

// Marks one element by its index among all the document's elements, as the touch page marked it.
const markElementInPage = ([attribute, index]: readonly [string, number]): void => {
  document.querySelectorAll('*')[index]?.setAttribute(attribute, String(index))
}

/** Where a tap on a marked element lands: the centre of its first fragment that answers there. */
interface TapPoint {
  readonly x: number
  readonly y: number
}

const tapPointInPage = (selector: string): TapPoint | undefined => {
  const element: Element | null = document.querySelector(selector)
  if (element === null) {
    return undefined
  }
  const halves: number = 2
  const fragments: readonly DOMRect[] = Array.from(element.getClientRects())
  return (fragments.length > 1 ? fragments : [element.getBoundingClientRect()])
    .map((box: DOMRect): TapPoint => ({ x: box.left + box.width / halves, y: box.top + box.height / halves }))
    .find((point: TapPoint): boolean => {
      const answer: Element | null = document.elementFromPoint(point.x, point.y)
      return answer !== null && element.contains(answer)
    })
}

/** How an element took a press: out of a pointer's reach, answered, or ignored. */
type PressOutcome = 'unreachable' | 'answered' | 'ignored'

/** One way of pressing a point of the page: a finger's tap, or a mouse's click. */
type Press = (page: Page, point: TapPoint) => Promise<void>

const tap: Press = async (page: Page, point: TapPoint): Promise<void> => {
  await page.touchscreen.tap(point.x, point.y)
}

const click: Press = async (page: Page, point: TapPoint): Promise<void> => {
  await page.mouse.click(point.x, point.y)
}

// Presses a marked element where a pointer reaches it, and watches the page for an answer.
const pressAt = async (page: Page, selector: string, press: Press): Promise<PressOutcome> => {
  await page.evaluate(revealInWindowInPage, selector)
  const probe: HitTargetProbe | undefined = await probeOf(page, selector)
  const point: TapPoint | undefined =
    probe !== undefined && classifyHitTarget(probe).verdict === 'hoverable'
      ? await page.evaluate(tapPointInPage, selector)
      : undefined
  if (point === undefined) {
    return 'unreachable'
  }
  const before: TapReading = await startTapWatch(page)
  const outward: Promise<boolean> = hasOutwardAnswer(page)
  await press(page, point)
  return (await isAnsweredWithin(page, before.state, outward, 0)) ? 'answered' : 'ignored'
}

/** The elements of a page a tap is aimed at, by their index among all its elements, and why. */
interface TapTarget {
  readonly element: number
  readonly signal: string
}

const selectorOf = (target: TapTarget): string => `[${CANDIDATE_ATTRIBUTE}="${String(target.element)}"]`

const targetsIn = async (page: Page): Promise<readonly TapTarget[]> => {
  const candidates: readonly TapCandidate[] = await page.evaluate(tapFactsInPage, CANDIDATE_ATTRIBUTE)
  return candidates
    .flatMap((candidate: TapCandidate): readonly TapTarget[] => {
      const signal: string | undefined = tapSignal(candidate.facts)
      return signal === undefined ? [] : [{ element: candidate.element, signal }]
    })
    .slice(0, MAX_TAPPED)
}

/** The touch phone's page, and the page in a context without touch that a mouse clicks in. */
interface TouchPages {
  readonly touch: Page
  readonly mouse: Page
}

// Waits until the page has stopped asking the network for anything, so the scripts that answer a press have
// loaded and run: a framework attaches its handlers to markup already settled, which changes nothing a settle
// sees. A page that keeps a connection busy is pressed once the wait runs out.
const scriptsRun = async (page: Page): Promise<void> => {
  try {
    await page.waitForLoadState('networkidle', { timeout: IDLE_MS })
  } catch {
    // A page that never falls quiet, such as one that polls, is pressed as it stands.
  }
}

// Loads the location afresh on a page, settled and still. A page renders the same elements in the same order
// on every load, so an element's index names the same element.
const freshLoad = async (
  page: Page,
  location: SweepLocation,
  place: FindingPlace,
): Promise<readonly BrowserFinding[]> => {
  const loaded: readonly BrowserFinding[] = await loadLocation(page, location, PHONE, place)
  await settleForScan(page)
  await scriptsRun(page)
  return loaded
}

// Whether a mouse click answers an element a tap left unanswered, on the location loaded afresh where the
// device can hover.
const isClickAnswered = async (
  pages: TouchPages,
  location: SweepLocation,
  place: FindingPlace,
  target: TapTarget,
): Promise<boolean> => {
  await freshLoad(pages.mouse, location, place)
  await pages.mouse.evaluate(markElementInPage, [CANDIDATE_ATTRIBUTE, target.element] as const)
  return (await pressAt(pages.mouse, selectorOf(target), click)) === 'answered'
}

/** One element tapped: the finding if a mouse answers it and a tap does not, and whether the page needs a fresh load. */
interface Tapped {
  readonly visit: Visit
  readonly isAnswered: boolean
}

const tapTarget = async (
  pages: TouchPages,
  location: SweepLocation,
  place: FindingPlace,
  target: TapTarget,
): Promise<Tapped> => {
  const selector: string = selectorOf(target)
  const outcome: PressOutcome = await pressAt(pages.touch, selector, tap)
  if (outcome !== 'ignored' || !(await isClickAnswered(pages, location, place, target))) {
    return { visit: EMPTY_VISIT, isAnswered: outcome === 'answered' }
  }
  // Confirmed on a page loaded afresh and quiet, so a tap that came before the page's scripts ran is not
  // taken for one the page ignores.
  await freshLoad(pages.touch, location, place)
  await pages.touch.evaluate(tapFactsInPage, CANDIDATE_ATTRIBUTE)
  const confirmed: PressOutcome = await pressAt(pages.touch, selector, tap)
  if (confirmed !== 'ignored') {
    return { visit: EMPTY_VISIT, isAnswered: confirmed === 'answered' }
  }
  const facts: TargetFacts | undefined = await targetFacts(pages.touch, selector)
  return {
    visit: carried(
      findingAt(place, 'tap-ignored', tapIgnoredMessage(facts?.label ?? 'an element', target.signal)),
      facts,
    ),
    isAnswered: false,
  }
}

/** The taps of one page so far, and whether the last one left the page needing a fresh load. */
interface Taps {
  readonly visits: readonly Visit[]
  readonly isDirty: boolean
}

const touchVisit = async (pages: TouchPages, location: SweepLocation): Promise<Visit> => {
  const place: FindingPlace = placeAt(pages.touch, location, PHONE, 'touch')
  const loaded: readonly BrowserFinding[] = await loadLocation(pages.touch, location, PHONE, place)
  const unsettled: readonly BrowserFinding[] = await settleFindings(pages.touch, place)
  await scriptsRun(pages.touch)
  const fields: FieldReading = await readFieldZoom(pages.touch, place)
  const selects: Visit = fields.hasFields ? await readSelectText(pages.touch, place) : EMPTY_VISIT
  const targets: readonly TapTarget[] = await targetsIn(pages.touch)
  const taps: Taps = await targets.reduce(
    async (earlier: Promise<Taps>, target: TapTarget): Promise<Taps> => {
      const done: Taps = await earlier
      const reloaded: readonly BrowserFinding[] = done.isDirty ? await freshLoad(pages.touch, location, place) : []
      if (done.isDirty) {
        await pages.touch.evaluate(tapFactsInPage, CANDIDATE_ATTRIBUTE)
      }
      const tapped: Tapped = await tapTarget(pages, location, place, target)
      return {
        visits: [...done.visits, { ...EMPTY_VISIT, findings: reloaded }, tapped.visit],
        isDirty: tapped.isAnswered,
      }
    },
    Promise.resolve<Taps>({ visits: [], isDirty: fields.hasFields }),
  )
  return merged([
    { ...EMPTY_VISIT, findings: [...loaded, ...unsettled] },
    fields.visit,
    selects,
    ...taps.visits,
    await healthOf(pages.touch, place),
  ])
}

/** Whether each spelling of a pointer media feature matches on a device, by the spelling, lower case. */
type PointerAnswers = Readonly<Record<string, boolean>>

// A phone: a coarse pointer that can't hover.
const PHONE_POINTER: PointerAnswers = {
  hover: false,
  'hover:hover': false,
  'hover:none': true,
  pointer: true,
  'pointer:fine': false,
  'pointer:coarse': true,
  'pointer:none': false,
}

// A desktop: a fine pointer that can hover.
const MOUSE_POINTER: PointerAnswers = {
  hover: true,
  'hover:hover': true,
  'hover:none': false,
  pointer: true,
  'pointer:fine': true,
  'pointer:coarse': false,
  'pointer:none': false,
}

/**
 * Answers a script that asks whether the device can hover, or how fine its pointer is, as the device a context
 * stands for. Headless Chromium reads these from the input devices of the machine it runs on, which differ
 * between machines, so a handler gated on them would answer one machine's mouse and not another's. Each such
 * feature of a query becomes one that always or never matches, and the rest of the query stands.
 * @param answers whether each spelling matches on the device the context stands for.
 */
const pointerMediaInPage = (answers: PointerAnswers): void => {
  const original: (query: string) => MediaQueryList = globalThis.matchMedia.bind(globalThis)
  const pin = (feature: string, name: string, value: string | undefined): string => {
    const spelling: string = value === undefined ? name : `${name}:${value}`
    const answer: boolean | undefined = answers[spelling.toLowerCase()]
    if (answer === undefined) {
      return feature
    }
    return answer ? '(min-width: 0px)' : '(max-width: 0px)'
  }
  const pinned = (query: string): MediaQueryList =>
    original(
      query.replaceAll(
        /\(\s*(?:any-)?(hover|pointer)\s*(?::\s*([a-z]+)\s*)?\)/giu,
        (feature: string, name: string, value: string | undefined): string => pin(feature, name, value),
      ),
    )
  // eslint-disable-next-line functional/immutable-data -- the page's matchMedia is replaced before its scripts run, so it answers as the device the context stands for
  Object.defineProperty(globalThis, 'matchMedia', { value: pinned, configurable: true, writable: true })
}

// A page in a context of its own, at the phone's width, without touch: a mouse that can hover clicks in it.
// It carries the touch context's session, so a signed-in visit stays signed in.
const openMousePage = async (page: Page, prepare: (mouse: Page) => Promise<void>): Promise<Page> => {
  const browser: Browser | null = page.context().browser()
  if (browser === null) {
    throw new Error('the touch pass needs the browser of its page to open a context that clicks with a mouse')
  }
  const context: BrowserContext = await browser.newContext({
    viewport: PHONE,
    storageState: await page.context().storageState(),
  })
  await context.addInitScript(pointerMediaInPage, MOUSE_POINTER)
  const mouse: Page = await context.newPage()
  await prepare(mouse)
  return mouse
}

/**
 * The touch pass over one page alone, which needs a context that emulates a touch phone.
 * @param location the page.
 * @param prepare what readies the page a mouse clicks in, before anything loads in it.
 * @returns the pass's visit of it.
 */
export const touchSteps = (location: SweepLocation, prepare: (mouse: Page) => Promise<void>): readonly PageStep[] => [
  {
    pass: 'touch',
    units: 1,
    visit: async (page: Page): Promise<Visit> => {
      await page.addInitScript(pointerMediaInPage, PHONE_POINTER)
      const mouse: Page = await openMousePage(page, prepare)
      try {
        return await touchVisit({ touch: page, mouse }, location)
      } finally {
        await mouse.context().close()
      }
    },
  },
]

/**
 * Tap, on a touch phone, every element of one shard of one route per template and one story per component
 * that presents as something to operate, and judge whether the page answers a tap wherever it answers a mouse.
 * @param page the test's page, in a context that emulates a touch phone.
 * @param shard the part of the pass this test visits.
 */
export const expectTouchResponses = async (page: Page, shard: Shard): Promise<void> => {
  test.info().skip(!isChromium(page), 'the touch pass runs in Chromium')
  const discovery: Discovery = readDiscovery(test.info())
  const locations: readonly SweepLocation[] = sampledLocations(discovery)
  const budget: Budget = armBudget(page, 'touch', shard, locations.length)
  await page.addInitScript(pointerMediaInPage, PHONE_POINTER)
  await preparePage(page)
  const mouse: Page = await openMousePage(page, preparePage)
  try {
    const { visits, taken }: ShardVisits<SweepLocation> = await visitAll(locations, {
      budget,
      labelOf: (location: SweepLocation): string => location.location,
      visit: async (location: SweepLocation): Promise<Visit> => await touchVisit({ touch: page, mouse }, location),
    })
    finishPass(page, {
      budget,
      pass: 'touch',
      visits,
      judgedRules: TOUCH_RULES,
      locations: shardLocations(taken, (location: SweepLocation): SweepLocation => location),
    })
  } finally {
    await mouse.context().close()
  }
}
