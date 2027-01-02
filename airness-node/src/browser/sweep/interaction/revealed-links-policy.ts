// The links a page shows only once a disclosure is open.
//
// Discovery reads every link the page holds, shown or not, but it opens nothing. A menu that puts its links into the
// page only when it opens therefore hides them from it, and a page linked from such a menu alone is never visited. The
// disclosure pass opens every disclosure anyway, so it notes what each one added, and the summary asks whether
// discovery knew those pages.
import { NOT_FOUND_LOCATION_PREFIX } from '#src/browser/routes/not-found-routes'
import { type DeclaredRoute, normalisedRoute, resolvedRouteOf } from '#src/browser/routes/route-map'
import { formTemplate } from '#src/browser/scan/refused-forms-policy'

/** A link that stood on a page only while a disclosure was open. */
export interface RevealedLink {
  /** The control that showed it, as findings name it. */
  readonly opener: string
  /** The page the control stands on. */
  readonly location: string
  /** The address on the application's origin. */
  readonly address: string
}

/**
 * The links that stood on a page only while a disclosure was open.
 * @param before the addresses the page linked to before the disclosure opened.
 * @param opened the addresses it links to while the disclosure is open.
 * @param at the control that opened it and the page the control stands on.
 * @returns one entry for each new address, none on a missing page, whose links may keep its made-up address.
 */
export const revealedLinks = (
  before: readonly string[],
  opened: readonly string[],
  at: Pick<RevealedLink, 'location' | 'opener'>,
): readonly RevealedLink[] => {
  if (at.location.startsWith(NOT_FOUND_LOCATION_PREFIX)) {
    return []
  }
  const known: ReadonlySet<string> = new Set<string>(before)
  return [...new Set<string>(opened)]
    .filter((address: string): boolean => !known.has(address))
    .map((address: string): RevealedLink => ({ ...at, address }))
}

/**
 * Whether a route is a page, as far as the project says: an address its inventory does not declare is a download or
 * another handler, which a menu may link as it likes.
 * @param declared the routes the project declares, none where it has no inventory.
 * @param route the route.
 * @returns whether it is, or may be, a page.
 */
export const isPageRoute = (declared: readonly DeclaredRoute[], route: string): boolean =>
  declared.length === 0 || resolvedRouteOf(declared, route) !== undefined

// Records a specification creates while the disclosure pass runs differ from the visited ones in their number alone.
const kindOf = (route: string): string => formTemplate(normalisedRoute(route))

/** A page no discovery found, and where a disclosure linked it. */
interface HiddenPage {
  readonly route: string
  readonly link: RevealedLink
}

/** The most pages one problem names. */
const NAMED_PAGES: number = 5

const problemOf = (pages: readonly HiddenPage[], opener: string): string => {
  const own: readonly HiddenPage[] = pages.filter((page: HiddenPage): boolean => page.link.opener === opener)
  const routes: readonly string[] = [...new Set<string>(own.map((page: HiddenPage): string => page.route))]
  const locations: readonly string[] = [...new Set<string>(own.map((page: HiddenPage): string => page.link.location))]
  const more: string = routes.length > NAMED_PAGES ? ` and ${String(routes.length - NAMED_PAGES)} more` : ''
  const elsewhere: string = locations.length > 1 ? ` and ${String(locations.length - 1)} more pages` : ''
  return (
    `${opener} on ${locations[0] ?? ''}${elsewhere} links to ${routes.slice(0, NAMED_PAGES).join(', ')}${more} only ` +
    'while it is open, so discovery never saw the link and no pass visited the page: keep the link in the HTML while ' +
    'it is closed, hidden for example by the hidden attribute, or list a public page in sitemap.xml'
  )
}

/**
 * The pages linked only from an open disclosure that nothing visited, each disclosure once however many pages hold it.
 * @param links the links the disclosures of every pass revealed.
 * @param routeOf the route of the page an address names, or undefined when the sweep leaves it out.
 * @param visited the routes a discovery found or a completed project scan covered.
 * @returns one problem for each disclosure, with its repair.
 */
export const revealedLinkProblems = (
  links: readonly RevealedLink[],
  routeOf: (address: string) => string | undefined,
  visited: readonly string[],
): readonly string[] => {
  const known: ReadonlySet<string> = new Set<string>(visited.map((route: string): string => kindOf(route)))
  const pages: readonly HiddenPage[] = links.flatMap((link: RevealedLink): readonly HiddenPage[] => {
    const route: string | undefined = routeOf(link.address)
    return route === undefined || known.has(kindOf(route)) ? [] : [{ route: normalisedRoute(route), link }]
  })
  const openers: readonly string[] = [...new Set<string>(pages.map((page: HiddenPage): string => page.link.opener))]
  return openers.map((opener: string): string => problemOf(pages, opener))
}
