// Every request a page made since its main frame last navigated. Playwright keeps the latest hundred of a page for
// `requests()`, so a page that loads more loses the first of them, and with them each failed script, each answer that
// breaks the caching rules and each fragment among them. So the requests are collected as they are made.
import type { Page, Request } from '@playwright/test'

/** What a collector asks of a page, which tests answer without a browser. */
export type RequestingPage = Pick<Page, 'mainFrame' | 'on' | 'requests'>

const COLLECTED: WeakMap<RequestingPage, Request[]> = new WeakMap<RequestingPage, Request[]>()

const isNavigation = (page: RequestingPage, request: Request): boolean =>
  request.isNavigationRequest() && request.frame() === page.mainFrame()

// The latest navigation opens the list, so a page that visits one address after another never holds more than one load.
const sinceNavigation = (page: RequestingPage, requests: readonly Request[]): readonly Request[] =>
  requests.slice(
    Math.max(
      0,
      requests.findLastIndex((request: Request): boolean => isNavigation(page, request)),
    ),
  )

const collectedFrom = (page: RequestingPage, earlier: readonly Request[]): readonly Request[] => {
  const collected: Request[] = [...earlier]
  COLLECTED.set(page, collected)
  page.on('request', (request: Request): void => {
    /* eslint-disable functional/immutable-data -- the list is what the page's event handler keeps, since only the events of a page hold every request it makes */
    if (isNavigation(page, request)) {
      collected.length = 0
    }
    collected.push(request)
    /* eslint-enable functional/immutable-data -- read only through the functions of this module */
  })
  return collected
}

/**
 * Collect the requests of a page from now on. Asked before the page's first navigation, nothing is missed.
 * @param page the page.
 */
export const collectRequests = (page: RequestingPage): void => {
  if (!COLLECTED.has(page)) {
    collectedFrom(page, [])
  }
}

/**
 * The requests a page made since its main frame last navigated, that navigation first.
 * @param page the page. Where its requests were not collected from the start, what Playwright still holds of them opens
 * the list.
 * @returns the requests, in the order they were made.
 */
export const requestsSinceNavigation = async (page: RequestingPage): Promise<readonly Request[]> => {
  // Asked in either case: the answer comes after every event the browser sent before it.
  const recent: readonly Request[] = await page.requests()
  return [...(COLLECTED.get(page) ?? collectedFrom(page, sinceNavigation(page, recent)))]
}

/**
 * The requests a page made beside its document since its main frame last navigated.
 * @param page the page.
 * @returns the requests, without the navigation.
 */
export const requestsBesideDocument = async (page: RequestingPage): Promise<readonly Request[]> => {
  const requests: readonly Request[] = await requestsSinceNavigation(page)
  return requests.filter((request: Request): boolean => !isNavigation(page, request))
}
