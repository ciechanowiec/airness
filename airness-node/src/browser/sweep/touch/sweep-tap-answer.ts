// How the touch pass tells that a page answered a press: it counts the changes to the document and reads the state a
// press can change, in a page function, and watches the page reach beyond itself, until an answer shows or the
// wait runs out. The page functions are self-contained: Playwright ships them as text.
import type { Page, Request } from '@playwright/test'
import type { DomDocument } from '#src/browser/sweep/sweep-shared'
import { isTapAnswered, type TapResponse } from './tap-policy.js'

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument

/** The global the page keeps its count of changes to the document under while a tap is watched. */
const WATCH_KEY: string = '__airnessTapWatch'

/** How long a page has to answer a tap, in milliseconds: a request a script makes first, then renders. */
const ANSWER_MS: number = 2000

/** How often the page is read while a tap is awaited, in milliseconds. */
const POLL_MS: number = 100

/** The kinds of request by which a page answers: a navigation, or data a script asked for. */
const ANSWERING_REQUESTS: ReadonlySet<string> = new Set<string>([
  'document',
  'fetch',
  'xhr',
  'eventsource',
  'websocket',
])

/** What the page shows that a tap can change, besides its tree. */
export interface TapState {
  readonly address: string
  readonly history: number
  readonly form: string
  readonly layers: number
  readonly scroll: string
}

/** The page's state and how many changes its tree has seen since the watch began. */
export interface TapReading {
  readonly mutations: number
  readonly state: TapState
}

// Starts counting the changes to the document, the harness's own marks left out, and reads the state a tap
// can change. A watch left by the previous tap is stopped first.
const readTapInPage = ([key, isStart]: readonly [string, boolean]): TapReading => {
  const observerKey: string = `${key}Observer`
  if (isStart) {
    const previous: unknown = Reflect.get(globalThis, observerKey)
    if (previous instanceof MutationObserver) {
      previous.disconnect()
    }
    Reflect.set(globalThis, key, 0)
    const observer: MutationObserver = new MutationObserver((records: readonly MutationRecord[]): void => {
      const counted: number = records.filter(
        (record: MutationRecord): boolean =>
          !(record.type === 'attributes' && (record.attributeName ?? '').startsWith('data-airness')),
      ).length
      const earlier: unknown = Reflect.get(globalThis, key)
      Reflect.set(globalThis, key, (typeof earlier === 'number' ? earlier : 0) + counted)
    })
    observer.observe(document, { attributes: true, childList: true, characterData: true, subtree: true })
    Reflect.set(globalThis, observerKey, observer)
  }
  const openPopovers = (): number => {
    try {
      return document.querySelectorAll(':popover-open').length
    } catch {
      return 0
    }
  }
  const fields: readonly Element[] = Array.from(document.querySelectorAll('input, select, textarea'))
  const count: unknown = Reflect.get(globalThis, key)
  return {
    mutations: typeof count === 'number' ? count : 0,
    state: {
      address: location.href,
      history: history.length,
      form: fields
        .map((field: Element): string =>
          field instanceof HTMLInputElement
            ? `${field.value}:${String(field.checked)}`
            : String(Reflect.get(field, 'value')),
        )
        .join('|'),
      layers: openPopovers() + document.querySelectorAll('dialog[open]').length,
      scroll: `${String(scrollX)},${String(scrollY)}`,
    },
  }
}

const responseOf = (before: TapState, after: TapReading, hasReachedOut: boolean): TapResponse => ({
  mutations: after.mutations,
  hasMovedAddress: after.state.address !== before.address,
  hasMovedHistory: after.state.history !== before.history,
  hasChangedForm: after.state.form !== before.form,
  hasToggledLayer: after.state.layers !== before.layers,
  hasScrolled: after.state.scroll !== before.scroll,
  hasReachedOut,
})

// Resolves true as soon as one check does, and false once every check has resolved false.
const isAnyTrue = async (checks: readonly Promise<boolean>[]): Promise<boolean> => {
  try {
    return await Promise.any(
      checks.map(
        async (check: Promise<boolean>): Promise<boolean> =>
          (await check) ? true : await Promise.reject(new Error('this check saw no answer')),
      ),
    )
  } catch {
    return false
  }
}

// Whether an awaited event arrived before its wait ran out.
const isEventSeen = async (event: Promise<unknown>): Promise<boolean> => {
  try {
    await event
    return true
  } catch {
    return false
  }
}

// Whether the page opened a popup within the wait; one that opened is closed again.
const isPopupOpened = async (page: Page): Promise<boolean> => {
  try {
    const popup: Page = await page.waitForEvent('popup', { timeout: ANSWER_MS })
    await popup.close()
    return true
  } catch {
    return false
  }
}

// Whether the page reaches beyond itself within the wait: a navigation or a request for data, a popup, or a
// download.
export const hasOutwardAnswer = async (page: Page): Promise<boolean> =>
  await isAnyTrue([
    isEventSeen(
      page.waitForEvent('request', {
        predicate: (request: Request): boolean => ANSWERING_REQUESTS.has(request.resourceType()),
        timeout: ANSWER_MS,
      }),
    ),
    isPopupOpened(page),
    isEventSeen(page.waitForEvent('download', { timeout: ANSWER_MS })),
  ])

// Whether a promise has already resolved true, without waiting for it.
const hasResolvedTrue = async (pending: Promise<boolean>): Promise<boolean> =>
  await Promise.race([pending, Promise.resolve(false)])

// The page's state now; a page that navigated away cannot be read.
const readingOf = async (page: Page): Promise<TapReading | undefined> => {
  try {
    return await page.evaluate(readTapInPage, [WATCH_KEY, false] as const)
  } catch {
    return undefined
  }
}

// Reads the page until it shows an answer or the wait runs out. A page that navigated away cannot be read,
// and has answered.
export const isAnsweredWithin = async (
  page: Page,
  before: TapState,
  outward: Promise<boolean>,
  waited: number,
): Promise<boolean> => {
  const reading: TapReading | undefined = await readingOf(page)
  if (reading === undefined || isTapAnswered(responseOf(before, reading, await hasResolvedTrue(outward)))) {
    return true
  }
  if (waited >= ANSWER_MS) {
    return false
  }
  await new Promise<void>((resolve: () => void): void => {
    setTimeout(resolve, POLL_MS)
  })
  return await isAnsweredWithin(page, before, outward, waited + POLL_MS)
}

/**
 * Start watching the page for an answer to a tap, and read the state a tap can change.
 * @param page the page about to be pressed.
 * @returns the state before the press.
 */
export const startTapWatch = async (page: Page): Promise<TapReading> =>
  await page.evaluate(readTapInPage, [WATCH_KEY, true] as const)
