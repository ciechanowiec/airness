// How large one page's HTML document may be. A server-rendered page grows without anything failing: a list
// rendered unpaginated, or, in Next.js, a large object a server component hands a client component, which is
// written into the page's HTML in full. The page still renders, and loads slowly on a phone. Airness budgets the
// client JavaScript, so the sweep budgets the document that carries the rest: the HTML of every page discovery
// reaches, measured uncompressed, as the browser has to parse it.

/** The rule a page over the budget is reported under. */
export const DOCUMENT_RULE: string = 'document-size'

const BYTES_PER_KIB: number = 1024

/**
 * Why a page's HTML document is too large, if it is.
 * @param bytes the uncompressed size of the document.
 * @param budget the largest document the project allows, in bytes.
 * @param route the address the crawl asked for, which the problem names.
 * @returns one problem when the document is larger than the budget, and nothing otherwise.
 */
export const documentProblems = (bytes: number, budget: number, route: string): readonly string[] =>
  bytes > budget
    ? [
        `${route} sends ${String(Math.ceil(bytes / BYTES_PER_KIB))} KiB of HTML, more than ` +
          `${String(Math.floor(budget / BYTES_PER_KIB))} KiB; paginate what the page lists, and hand a client ` +
          'component only the fields it shows rather than a whole server object',
      ]
    : []
