// Whether the title follows a view that changes without loading a page (rule `title-stale`).
//
// A router that swaps the view leaves the title to the application, and one it forgets names the page before in the
// tab, in the history and in a bookmark, while a screen reader, which says the title of a page that loads, says nothing
// at all (WCAG 2.4.2). One link of each page is followed as a reader follows it. Where the address changes and no page
// loads, the title must no longer be the one before, unless loading that address gives the same.
import type { Page } from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { settleForScan } from '#src/browser/settle'
import { isMetInPage } from '#src/browser/sweep/sweep-poll'
import { type DomDocument, EMPTY_VISIT, type Visit } from '#src/browser/sweep/sweep-shared'
import { isStale } from './change-policy.js'
import type { CarryFinding } from './sweep-pointer-only.js'

/** The rule a title a view keeps from the one before is reported under. */
export const STALE_TITLE_RULE: string = 'title-stale'

declare const document: DomDocument

const LINK_ATTRIBUTE: string = 'data-airness-view-link'
const LINK: string = `[${LINK_ATTRIBUTE}]`
const SAME_DOCUMENT: string = '__airnessSameDocument'
const VIEW_WAIT_MS: number = 2000
const TITLE_WAIT_MS: number = 1000

/** The link to follow and the page it stands on. */
interface ViewLink {
  readonly path: string
  readonly title: string
}

// Mark one link to another page the sweep knows, a different one on each page, so that a site's pages between them
// follow links to many of its views. Only a known page is followed, since following a link may act.
const markLinkInPage = ([attribute, name, known]: readonly [string, string, readonly string[]]):
  | ViewLink
  | undefined => {
  const paths: ReadonlySet<string> = new Set<string>(known)
  const links: readonly HTMLAnchorElement[] = Array.from(
    document.querySelectorAll<HTMLAnchorElement>('a[href]'),
  ).filter(
    (link: HTMLAnchorElement): boolean =>
      link.origin === globalThis.location.origin &&
      link.pathname !== globalThis.location.pathname &&
      paths.has(link.pathname) &&
      link.target === '' &&
      !link.hasAttribute('download') &&
      link.checkVisibility(),
  )
  const seed: number = Array.from(globalThis.location.pathname).reduce(
    (sum: number, letter: string): number => sum + (letter.codePointAt(0) ?? 0),
    0,
  )
  const link: HTMLAnchorElement | undefined = links[seed % Math.max(links.length, 1)]
  if (link === undefined) {
    return undefined
  }
  link.setAttribute(attribute, '')
  Reflect.set(globalThis, name, true)
  return { path: link.pathname, title: globalThis.document.title }
}

const followInPage = (selector: string): void => {
  document.querySelector<HTMLElement>(selector)?.click()
}

/**
 * Follow one link of a page, and report a view that opens in place under the title of the page before.
 * @param page the page, held still; it stands elsewhere afterwards.
 * @param place where the page is loaded.
 * @param known the paths of the pages the sweep knows, the only ones a link is followed to.
 * @param carry how a finding is judged against the link's exemptions.
 * @returns the finding, if any.
 */
export const viewTitleVisit = async (
  page: Page,
  place: FindingPlace,
  known: readonly string[],
  carry: CarryFinding,
): Promise<Visit> => {
  const link: ViewLink | undefined = await page.evaluate(markLinkInPage, [
    LINK_ATTRIBUTE,
    SAME_DOCUMENT,
    known,
  ] as const)
  if (link === undefined) {
    return EMPTY_VISIT
  }
  const facts: TargetFacts | undefined = await targetFacts(page, LINK)
  await page.evaluate(followInPage, LINK)
  const isInPlace: boolean = await isMetInPage(
    page,
    `globalThis.${SAME_DOCUMENT} === true && location.pathname === ${JSON.stringify(link.path)}`,
    VIEW_WAIT_MS,
  )
  if (!isInPlace || (await isMetInPage(page, `document.title !== ${JSON.stringify(link.title)}`, TITLE_WAIT_MS))) {
    return EMPTY_VISIT
  }
  const after: string = await page.title()
  await page.reload()
  await settleForScan(page)
  const loaded: string = await page.title()
  return isStale({ before: link.title, after, loaded })
    ? carry(
        findingAt(
          { ...place, state: 'view change' },
          STALE_TITLE_RULE,
          `${facts?.label ?? 'a link'} opens ${link.path} in place under the title "${after}"; set document.title to ` +
            `"${loaded}", which that address has when it is loaded`,
        ),
        facts,
      )
    : EMPTY_VISIT
}
