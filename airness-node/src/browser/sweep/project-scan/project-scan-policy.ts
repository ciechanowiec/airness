// Which pages a project's own specification scans are judged by every pass of the sweep as well, and what the run
// says of each.
//
// The sweep visits what it can reach: what a link, a sitemap or the route inventory names, for a visitor without a
// session and for the one the sign-in setup signs in. A page whose address holds a variable, or that opens for another
// account alone, is reached by a specification only, whose scan judges the page at rest. Nobody would then hover its
// controls, walk it with the keyboard, tap it or open its dialogs, while its route counts as covered. So the first
// scan of each page type the sweep never visited runs those passes too. A type the sweep did visit has had them.

import { PAGE_ERROR_RULE, PAGE_NOT_STABLE_RULE } from '#src/browser/browser-health'
import { type DeclaredRoute, normalisedRoute, resolvedRouteOf } from '#src/browser/routes/route-map'
import type { BrowserFinding } from '#src/browser/scan/browser-findings'
import { formTemplate } from '#src/browser/scan/refused-forms-policy'

/**
 * The type of a page: the declared route that serves it, or, where no inventory declares one, its address with what
 * differs from one record to the next left out.
 * @param declared the routes the project declares.
 * @param path the page's path.
 * @returns the type.
 */
export const pageTypeOf = (declared: readonly DeclaredRoute[], path: string): string =>
  resolvedRouteOf(declared, path)?.route ?? formTemplate(normalisedRoute(path))

/**
 * Whether the sweep visited a page of the same type.
 * @param declared the routes the project declares.
 * @param visited the paths every visitor's discovery handed to the passes.
 * @param path the page's path.
 * @returns whether the passes judge the type without the project's specification.
 */
export const isSweptType = (declared: readonly DeclaredRoute[], visited: readonly string[], path: string): boolean => {
  const type: string = pageTypeOf(declared, path)
  return visited.some((route: string): boolean => pageTypeOf(declared, route) === type)
}

/**
 * The type of a page as the run prints it. The address of a page only a specification reaches may hold a token, such as
 * an invitation's, and the log of a run is read by more people than the page. So a declared route is printed as it is
 * declared, and of any other address only the segments the sweep met in the addresses it visited itself.
 * @param declared the routes the project declares.
 * @param visited the paths every visitor's discovery handed to the passes.
 * @param path the page's path.
 * @returns the type, with `*` in place of every segment that may be secret.
 */
export const shownTypeOf = (declared: readonly DeclaredRoute[], visited: readonly string[], path: string): string => {
  const known: ReadonlySet<string> = new Set<string>(
    visited.flatMap((route: string): readonly string[] => formTemplate(route).split('/')),
  )
  return (
    resolvedRouteOf(declared, path)?.route ??
    pageTypeOf(declared, path)
      .split('/')
      .map((segment: string): string =>
        segment === '' || (known.has(segment) && !segment.includes('*')) ? segment : '*',
      )
      .join('/')
  )
}

/** How a page type that only a project's specification reached was judged. */
export interface PageTypeScan {
  readonly type: string
  /** The type as the run prints it, without what its address may keep secret. */
  readonly shown: string
  /** Why the passes did not run, when the page's address did not open the page again. */
  readonly unopened?: string
}

const scanLine = (scan: PageTypeScan): string =>
  scan.unopened === undefined
    ? `  project scan: ${scan.shown} by every pass`
    : `  project scan: ${scan.shown} at rest alone, because its page ${scan.unopened} when it was opened again`

/**
 * The coverage summary's lines for the page types only project specifications reached, each type once: by every pass
 * where one of its scans could be opened again.
 * @param scans what the specifications recorded.
 * @returns one line per page type, in alphabetical order.
 */
export const pageTypeLines = (scans: readonly PageTypeScan[]): readonly string[] =>
  [...new Set<string>(scans.map((scan: PageTypeScan): string => scan.type))]
    .toSorted((left: string, right: string): number => left.localeCompare(right, 'en'))
    .flatMap((type: string): readonly string[] => {
      const own: readonly PageTypeScan[] = scans.filter((scan: PageTypeScan): boolean => scan.type === type)
      const shown: PageTypeScan | undefined =
        own.find((scan: PageTypeScan): boolean => scan.unopened === undefined) ?? own[0]
      return shown === undefined ? [] : [scanLine(shown)]
    })

// What a page shows for want of an answer: an error its script raised, a region that stays busy, and a disclosure that
// opens only once its content arrived.
const UNANSWERED_RULES: ReadonlySet<string> = new Set<string>([
  PAGE_ERROR_RULE,
  PAGE_NOT_STABLE_RULE,
  'disclosure-keyboard',
])

/**
 * The findings a page answers for where a request it sent was held back: what follows from the missing answer is the
 * sweep's doing.
 * @param findings what a pass found.
 * @param hasHeldWrite whether a request of the page was held back during the pass.
 * @returns the findings, without those a missing answer explains where one was.
 */
export const answeredFor = (findings: readonly BrowserFinding[], hasHeldWrite: boolean): readonly BrowserFinding[] =>
  hasHeldWrite ? findings.filter((finding: BrowserFinding): boolean => !UNANSWERED_RULES.has(finding.rule)) : findings
