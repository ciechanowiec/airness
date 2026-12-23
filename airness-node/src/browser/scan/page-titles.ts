// Pages a reader cannot tell apart by their titles (rule `title-repeated`).
//
// The title names a page in a tab, in the history, in a bookmark and in a search result, and is the first thing a
// screen reader says of it (WCAG 2.4.2). Two pages under one title are two tabs a reader has to open to tell apart,
// most often the detail pages of one template that all say what they are and none which. One page at two addresses is
// one page: only pages that show different text are compared. The later parts of one numbered list are taken for one
// page, and so are the versions of a page in several languages, whose title may be a name.
import { type BrowserFinding, type FindingPlace, findingAt } from './browser-findings.js'

/** The rule a title two pages share is reported under. */
const TITLE_RULE: string = 'title-repeated'

/** One page the crawl settled on, and what tells it from another. */
export interface TitledPage {
  readonly route: string
  /** The title, with its whitespace collapsed. */
  readonly title: string
  /** The `lang` of the document, in lower case. */
  readonly language: string
  /** A digest of the text the page shows. */
  readonly text: string
}

// `/news/page/2`, `/news/p/2` and `/news/2`, the last only below a list of the same title.
const PART: RegExp = /\/(?:page|p)[/-]?\d+\/?$/iu

const listOf = (route: string): string => route.replace(PART, '').replace(/\/$/u, '')

const isSamePage = (first: TitledPage, second: TitledPage): boolean =>
  first.text === second.text || first.language !== second.language || listOf(first.route) === listOf(second.route)

/**
 * Every page that shows other text than an earlier one under the same title.
 * @param pages the pages, in the order the crawl reached them.
 * @param known the routes an earlier visit already compared with each other.
 * @param placeOf where a finding on a route is made.
 * @returns one finding per later page, naming the first page of its title.
 */
export const repeatedTitles = (
  pages: readonly TitledPage[],
  known: ReadonlySet<string>,
  placeOf: (route: string) => FindingPlace,
): readonly BrowserFinding[] =>
  pages.flatMap((page: TitledPage, index: number): readonly BrowserFinding[] => {
    const earlier: TitledPage | undefined = pages
      .slice(0, index)
      .filter((other: TitledPage): boolean => other.title === page.title)
      .find((other: TitledPage): boolean => !isSamePage(other, page))
    return earlier === undefined || page.title === '' || (known.has(page.route) && known.has(earlier.route))
      ? []
      : [
          findingAt(
            placeOf(page.route),
            TITLE_RULE,
            `shares the title "${page.title}" with ${earlier.route}; name in it what this page alone shows`,
          ),
        ]
  })
