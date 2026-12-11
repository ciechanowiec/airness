// How many SQL statements one page may run. A page that asks the database once more for every row it lists passes
// every other check on the few rows a sweep sees and slows to a crawl on the rows production holds, so the sweep
// fails a page that runs more statements than the budget, whatever it shows. The count comes from the application:
// the copy of a Spring Boot archive the e2e gate launches reports each page's statements in a response header, and
// an answer without the header, from any other application or for a static file, is not judged.

/** The response header the swept application reports a page's SQL statements in, as Playwright names headers. */
const STATEMENT_HEADER: string = 'airness-statements'

/** The rule a page over the budget is reported under. */
export const STATEMENT_RULE: string = 'statement-budget'

/** How many SQL statements one page may run. */
const STATEMENT_BUDGET: number = 40

/**
 * Why a page ran too many SQL statements, if it did.
 * @param headers the page's response headers, their names in lower case.
 * @param route the address the crawl asked for, which the problem names.
 * @returns one problem when the page ran more statements than the budget, and nothing otherwise.
 */
export const statementProblems = (headers: Readonly<Record<string, string>>, route: string): readonly string[] => {
  const statements: number = Number(headers[STATEMENT_HEADER] ?? Number.NaN)
  return Number.isSafeInteger(statements) && statements > STATEMENT_BUDGET
    ? [
        `${route} ran ${String(statements)} statements, more than ${String(STATEMENT_BUDGET)}; read what the page ` +
          'lists in a few queries, such as one that fetches the rows together with what each row shows, rather ' +
          'than one per row',
      ]
    : []
}
