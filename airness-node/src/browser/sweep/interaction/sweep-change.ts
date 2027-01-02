// Whether a field loads a page as soon as it changes or takes focus (rule `change-navigates`).
//
// Somebody who chooses from a list with the arrow keys passes every option on the way, and a list that loads a page at
// each of them never lets them arrive (WCAG 3.2.1 and 3.2.2). A list that filters the page in place is fine, so only a
// document the window itself asks for counts. The browser is refused that page once it is named, and every request that
// could change data. A list of languages may apply at once, which is told by the language of the page it asks for.
import {
  type APIRequestContext,
  type APIResponse,
  type Page,
  type Request,
  type Route,
  request,
} from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { type DomDocument, EMPTY_VISIT, merged, type Visit } from '#src/browser/sweep/sweep-shared'
import { isUnasked, languageOf, type RequestedPage, redirectWithin } from './change-policy.js'
import type { CarryFinding } from './sweep-pointer-only.js'

/** The rule a field that loads a page by itself is reported under. */
export const CHANGE_RULE: string = 'change-navigates'

declare const document: DomDocument

const FIELD_ATTRIBUTE: string = 'data-airness-change'

// A page that submits on change does so for every field of a kind, so the first of them decide.
const MAX_FIELDS: number = 8

// Longer than a script commonly waits for a further change before it submits.
const CHANGE_WAIT_MS: number = 400

const markFieldsInPage = ([attribute, limit]: readonly [string, number]): number => {
  const fields: readonly HTMLElement[] = Array.from(
    document.querySelectorAll<HTMLElement>(
      'select:not([multiple]):enabled, input:is([type="radio" i], [type="checkbox" i]):enabled',
    ),
  )
    .filter((field: HTMLElement): boolean => field.checkVisibility() && field.closest('[inert]') === null)
    .slice(0, limit)
  for (const [index, field] of fields.entries()) {
    field.setAttribute(attribute, String(index))
  }
  return fields.length
}

// Focus a field and give it another value, as choosing one does.
const changeInPage = (selector: string): void => {
  const field: HTMLElement | null = document.querySelector<HTMLElement>(selector)
  field?.focus({ preventScroll: true })
  if (!(field instanceof HTMLSelectElement)) {
    field?.click()
    return
  }
  const other: number = Array.from(field.options).findIndex(
    (option: HTMLOptionElement): boolean => !(option.selected || option.disabled),
  )
  if (other === -1) {
    return
  }
  Reflect.set(field, 'selectedIndex', other)
  field.dispatchEvent(new Event('input', { bubbles: true }))
  field.dispatchEvent(new Event('change', { bubbles: true }))
}

/** The methods of a request that changes no data. */
export const SAFE_METHODS: ReadonlySet<string> = new Set<string>(['GET', 'HEAD', 'OPTIONS'])

const MAX_REDIRECTS: number = 5
const ANSWER_WAIT_MS: number = 5000

const languageAt = async (context: APIRequestContext, address: string, redirects: number): Promise<string> => {
  const answer: APIResponse<unknown> = await context.get(address, { maxRedirects: 0, timeout: ANSWER_WAIT_MS })
  const next: string | undefined = redirectWithin(address, answer.status(), answer.headers()['location'])
  if (next !== undefined && redirects > 0) {
    return await languageAt(context, next, redirects - 1)
  }
  return languageOf(await answer.text())
}

// The language of a document the window asked for. It is asked for beside the browser, whose guard against requests to
// other sites does not see it, so it stays on the page's own site through every redirect. It carries a copy of the
// session, so a cookie the answer sets, such as the language chosen, never reaches the pages the sweep has yet to visit.
// A document asked for by any other method than GET is not asked for again.
const requestedPage = async (page: Page, asked: Request): Promise<RequestedPage> => {
  const address: string = asked.url()
  if (asked.method() !== 'GET' || new URL(address).origin !== new URL(page.url()).origin) {
    return { address, language: '' }
  }
  const context: APIRequestContext = await request.newContext({ storageState: await page.context().storageState() })
  try {
    return { address, language: await languageAt(context, address, MAX_REDIRECTS) }
  } catch {
    return { address, language: '' }
  } finally {
    await context.dispose()
  }
}

const languageInPage = (): string => document.documentElement.getAttribute('lang') ?? ''

// The document the window asks for next, or nothing where it asks for none in time.
const askedPage = async (page: Page): Promise<Request | undefined> => {
  try {
    return await page.waitForRequest(
      (asked: Request): boolean => asked.isNavigationRequest() && asked.frame() === page.mainFrame(),
      { timeout: CHANGE_WAIT_MS },
    )
  } catch {
    return undefined
  }
}

const fieldVisit = async (page: Page, place: FindingPlace, selector: string, carry: CarryFinding): Promise<Visit> => {
  const facts: TargetFacts | undefined = await targetFacts(page, selector)
  const language: string = await page.evaluate(languageInPage)
  const asking: Promise<Request | undefined> = askedPage(page)
  await page.evaluate(changeInPage, selector)
  const asked: Request | undefined = await asking
  const requested: RequestedPage | undefined = asked === undefined ? undefined : await requestedPage(page, asked)
  if (requested === undefined || !isUnasked(requested, language)) {
    return EMPTY_VISIT
  }
  const { pathname, search }: URL = new URL(requested.address)
  return carry(
    findingAt(
      { ...place, state: 'field change' },
      CHANGE_RULE,
      `${facts?.label ?? 'a field'} loads ${pathname}${search} as soon as it changes; apply the choice with a button, or ` +
        'update the page in place',
    ),
    facts,
  )
}

/**
 * Change the lists, radio buttons and checkboxes of a page, and report each that loads a page by itself.
 * @param page the page, held still.
 * @param place where the page is loaded.
 * @param carry how a finding is judged against the field's exemptions.
 * @returns the findings.
 */
export const changeVisit = async (page: Page, place: FindingPlace, carry: CarryFinding): Promise<Visit> => {
  const count: number = await page.evaluate(markFieldsInPage, [FIELD_ATTRIBUTE, MAX_FIELDS] as const)
  if (count === 0) {
    return EMPTY_VISIT
  }
  const refuse = async (route: Route, asked: Request): Promise<void> => {
    const isPage: boolean = asked.isNavigationRequest() && asked.frame() === page.mainFrame()
    await (isPage || !SAFE_METHODS.has(asked.method()) ? route.abort('aborted') : route.fallback())
  }
  await page.route('**/*', refuse)
  const visits: readonly Visit[] = await Array.from(
    { length: count },
    (_field: unknown, index: number): number => index,
  )
    .map((index: number): string => `[${FIELD_ATTRIBUTE}="${String(index)}"]`)
    .reduce(
      async (earlier: Promise<readonly Visit[]>, selector: string): Promise<readonly Visit[]> => [
        ...(await earlier),
        await fieldVisit(page, place, selector, carry),
      ],
      Promise.resolve<readonly Visit[]>([]),
    )
  await page.unroute('**/*', refuse)
  return merged(visits)
}
