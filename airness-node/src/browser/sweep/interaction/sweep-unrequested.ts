// The sweep's check that a page does not change context on its own while it loads (rule `unrequested-change`).
// A watch is started as the page is loaded and stopped once it has been settled, and judged, with no input at
// all; every top-level navigation and every window the page opened in between is handed to
// `unrequested-change`, which decides. Discovery runs it on every crawled route while it settles and is read, where a page
// that moves is still named by the address it was linked by, since discovery records a page by where it
// settles; the resting pass runs it on every location at every viewport, which holds a page still for long
// enough to see a move a router makes late.
import type { Frame, Page } from '@playwright/test'
import { type BrowserFinding, type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { engineOf } from '#src/browser/scan/scanner'
import { settleForScan } from '#src/browser/settle'
import { withinLimit } from '#src/deadline'
import { type PageChanges, unrequestedChangeMessages } from './unrequested-change-policy.js'

/** The rule's name. */
const UNREQUESTED_CHANGE_RULE: string = 'unrequested-change'

/** How long closing a window the page opened may take before the watch gives up on it. */
const POPUP_CLOSE_MS: number = 5000

/** A watch over one page load, stopped once nothing more is done on the page without input. */
export interface ChangeWatch {
  /**
   * Stop watching, close any window the page opened, and hand over what was recorded.
   * @param loaded the address the page was loaded at, after any HTTP redirect.
   * @returns the navigations and windows the page made.
   */
  readonly stop: (loaded: string) => Promise<PageChanges>
}

/**
 * Start recording every top-level navigation of a page and every window it opens.
 * @param page the page, about to be loaded, or already loaded.
 * @param committed the addresses the page has committed to already, when it is watched once it has loaded.
 * @returns the watch.
 */
export const watchUnrequestedChange = (page: Page, committed: readonly string[] = []): ChangeWatch => {
  const navigations: string[] = [...committed]
  const popups: Page[] = []
  const onNavigated = (frame: Frame): void => {
    if (frame === page.mainFrame()) {
      // eslint-disable-next-line functional/immutable-data -- each address the page commits to is kept until the watch stops
      navigations.push(frame.url())
    }
  }
  const onPopup = (popup: Page): void => {
    // eslint-disable-next-line functional/immutable-data -- each window the page opens is kept until the watch stops
    popups.push(popup)
  }
  page.on('framenavigated', onNavigated)
  page.on('popup', onPopup)
  return {
    stop: async (loaded: string): Promise<PageChanges> => {
      page.off('framenavigated', onNavigated)
      page.off('popup', onPopup)
      const opened: readonly string[] = popups.map((popup: Page): string => popup.url())
      // A window left open would hold its own requests and timers for the rest of the pass.
      await Promise.all(
        popups.map(async (popup: Page): Promise<void> => {
          await withinLimit(popup.close(), POPUP_CLOSE_MS)
        }),
      )
      return { loaded, navigations: [...navigations], popups: opened }
    },
  }
}

/**
 * The findings of a watch: the first move to another page, and every window opened.
 * @param changes what the watch recorded.
 * @param place where the page was loaded, reported for the page as a whole, at every viewport alike.
 * @returns the findings.
 */
export const unrequestedChangeFindings = (changes: PageChanges, place: FindingPlace): readonly BrowserFinding[] =>
  unrequestedChangeMessages(changes).map(
    (message: string): BrowserFinding => findingAt({ ...place, viewport: undefined }, UNREQUESTED_CHANGE_RULE, message),
  )

/** One page the crawl has just loaded. */
export interface CrawledLoad {
  /** The route the crawl followed, which names the page in a finding. */
  readonly route: string
  /** The address the page was loaded at, after any HTTP redirect. */
  readonly loaded: string
}

/** A crawled page once it has settled and been read. */
export interface WatchedRead<State, Facts> {
  /** The crawl, with what the page changed on its own among its findings. */
  readonly state: State
  /** What was read from the page. */
  readonly facts: Facts
  /** Where the page stood as the watch stopped, which is the address to record it by. */
  readonly url: string
}

/**
 * Settle a page discovery has just loaded and read it, watching it all the while, and add what it changed on its
 * own to the crawl's findings. The address is taken as the watch stops, with nothing awaited in between: a page
 * that moved earlier is reported, and one that moves later is recorded where it was loaded, so the resting pass
 * visits it and sees the move. An address taken after the watch would let a page move between the two, unreported
 * and recorded as the page it moved to.
 * @param page the page, loaded at the route.
 * @param state the crawl so far.
 * @param load the route the crawl followed and the address it led to.
 * @param read reads the settled page.
 * @returns the crawl with the findings, what was read, and where the page stood.
 */
export const settledUnrequested = async <State extends { readonly findings: readonly BrowserFinding[] }, Facts>(
  page: Page,
  state: State,
  load: CrawledLoad,
  read: () => Promise<Facts>,
): Promise<WatchedRead<State, Facts>> => {
  const watch: ChangeWatch = watchUnrequestedChange(page, [load.loaded, page.url()])
  await settleForScan(page)
  const facts: Facts = await read()
  const url: string = page.url()
  const changed: readonly BrowserFinding[] = unrequestedChangeFindings(await watch.stop(load.loaded), {
    location: load.route,
    state: 'discovery',
    engine: engineOf(page),
    viewport: undefined,
  })
  return { state: { ...state, findings: [...state.findings, ...changed] }, facts, url }
}
