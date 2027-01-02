// What the browser reported while a page stood at one place: its uncaught errors, its console errors and the
// requests that failed since its last navigation. The scanner collects it at every place it judges; the rules that
// turn each event into a finding are browser-health.ts.
import type { ConsoleMessage, Page, Request } from '@playwright/test'
import { NOT_FOUND_LOCATION_PREFIX } from '#src/browser/routes/not-found-routes'
import { type BrowserFinding, distinctFindings, type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import {
  type ConsoleEntry,
  consolePageError,
  FAILED_REQUEST_RULE,
  isAllowedRequest,
  isFailedStatus,
  PAGE_ERROR_RULE,
  pageOwnEntries,
  reportedText,
} from './browser-health.js'
import { requestsSinceNavigation } from './page-requests.js'

// A request cancelled because the page moved on is not a failure of the page.
const CANCELLED: RegExp = /ERR_ABORTED|NS_BINDING_ABORTED|cancelled/iu

const NOT_FOUND_STATUS: number = 404

const isExpectedNotFound = (place: FindingPlace, request: Request, status: number | undefined): boolean =>
  status === NOT_FOUND_STATUS &&
  request.isNavigationRequest() &&
  request.frame().parentFrame() === null &&
  place.location === `${NOT_FOUND_LOCATION_PREFIX}${new URL(request.url()).pathname}`

const requestFinding = (place: FindingPlace, request: Request, origins: readonly string[]): BrowserFinding[] => {
  const url: string = request.url()
  if (!isAllowedRequest(url, origins)) {
    return [findingAt(place, FAILED_REQUEST_RULE, `${request.method()} ${url} was blocked by the network guard`)]
  }
  const failure: { readonly errorText: string } | null = request.failure()
  if (failure !== null) {
    return CANCELLED.test(failure.errorText)
      ? []
      : [findingAt(place, FAILED_REQUEST_RULE, `${request.method()} ${url} failed: ${failure.errorText}`)]
  }
  const status: number | undefined = request.existingResponse()?.status()
  if (isExpectedNotFound(place, request, status)) {
    return []
  }
  return status !== undefined && isFailedStatus(status)
    ? [findingAt(place, FAILED_REQUEST_RULE, `${request.method()} ${url} answered ${String(status)}`)]
    : []
}

/**
 * The page errors, console errors and failed requests since the page's last navigation, after which the
 * stored console and error logs are cleared so the next place starts empty.
 * @param page the page.
 * @param place where it is.
 * @param origins the origins the network guard allows.
 * @returns the findings.
 */
export const healthFindings = async (
  page: Page,
  place: FindingPlace,
  origins: readonly string[],
): Promise<readonly BrowserFinding[]> => {
  const errors: readonly Error[] = await page.pageErrors()
  const logged: readonly ConsoleMessage[] = await page.consoleMessages()
  const messages: readonly ConsoleEntry[] = pageOwnEntries(
    logged
      .filter(
        (message: ConsoleMessage): boolean =>
          !(
            place.location.startsWith(NOT_FOUND_LOCATION_PREFIX) &&
            message.location().url === page.url() &&
            /^Failed to load resource: the server responded with a status of 404\b/u.test(message.text())
          ),
      )
      .map((message: ConsoleMessage): ConsoleEntry => ({ type: message.type(), text: message.text() })),
    place.engine,
  )
  const requests: readonly Request[] = await requestsSinceNavigation(page)
  await page.clearPageErrors()
  await page.clearConsoleMessages()
  return distinctFindings([
    ...errors.map(
      (error: Error): BrowserFinding => findingAt(place, PAGE_ERROR_RULE, `uncaught ${reportedText(String(error))}`),
    ),
    ...messages.flatMap((entry: ConsoleEntry): readonly BrowserFinding[] => {
      const message: string | undefined = consolePageError(entry)
      return message === undefined ? [] : [findingAt(place, PAGE_ERROR_RULE, reportedText(message))]
    }),
    ...requests.flatMap((request: Request): readonly BrowserFinding[] => requestFinding(place, request, origins)),
  ])
}
