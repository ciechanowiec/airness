// The fragments an htmx page requests in place of a whole page: rendered independently by the server, and so
// routes of the application, but reached by no link a crawl follows. A page names each with an `hx-get`
// attribute. Only a GET is ever requested, so asking for one changes nothing the application keeps. A part loaded on
// `load` and swapped with `outerHTML` has removed the element that named it by the time the page is read, so what htmx
// itself requested while the page loaded is read from the page's requests as well.

/** The elements that name a fragment, in both the spellings htmx reads. */
export const FRAGMENT_SELECTOR: string = '[hx-get], [data-hx-get]'

/** What one fragment request answered. A status of 0 means it did not answer at all. */
export interface FragmentAnswer {
  readonly url: string
  readonly status: number
  readonly contentType: string | undefined
}

/** The fragments that answered as fragments, and what failed on the server. */
export interface FragmentVerdict {
  /** The paths of the fragments that answered with HTML, which cover the route that renders them. */
  readonly credited: readonly string[]
  /** One sentence per fragment the server failed to render. */
  readonly problems: readonly string[]
}

/** One request a page made, as far as telling a fragment reads it. */
export interface PageRequest {
  readonly url: string
  readonly method: string
  /** The request's headers, their names in lower case. */
  readonly headers: Readonly<Record<string, string>>
  /** Whether another request was redirected to this one. */
  readonly isRedirected: boolean
  /** The status it was answered with, or undefined when it was not answered, as one the page left behind. */
  readonly status: number | undefined
  readonly contentType: string | undefined
}

const FIRST_SUCCESS: number = 200
const FIRST_REDIRECT: number = 300
const FIRST_SERVER_ERROR: number = 500

/**
 * The distinct fragment addresses a page names on its own origin.
 * @param values the `hx-get` values, as the page rendered them.
 * @param pageUrl the page's address, against which a relative value resolves.
 * @param origin the application's origin.
 * @returns the absolute addresses, query included, in the order first named.
 */
export const fragmentUrls = (values: readonly string[], pageUrl: string, origin: string): readonly string[] => [
  ...new Set<string>(
    values.flatMap((value: string): readonly string[] => {
      if (value.trim() === '') {
        return []
      }
      try {
        const url: URL = new URL(value, pageUrl)
        return url.origin === origin ? [url.href] : []
      } catch {
        return []
      }
    }),
  ),
]

const isSet = (request: PageRequest, header: string): boolean => request.headers[header]?.toLowerCase() === 'true'

const isOnOrigin = (url: string, origin: string): boolean => URL.canParse(url) && new URL(url).origin === origin

/**
 * What the fragments htmx itself requested on a page answered: each GET on the page's origin that carries the
 * `HX-Request` header htmx sets. A boosted link and a page restored from the history carry it too and ask for a whole
 * page, which only a scan of that page covers. A request the page left unanswered, as one a navigation aborted, says
 * nothing, and neither does one a redirect led to: the redirect is the answer of the fragment that was asked for.
 * @param requests the requests the page made.
 * @param origin the application's origin.
 * @returns the answer of each distinct fragment address, the first the page received.
 */
export const observedFragments = (requests: readonly PageRequest[], origin: string): readonly FragmentAnswer[] => {
  const answers: readonly FragmentAnswer[] = requests
    .filter(
      (request: PageRequest): boolean =>
        request.method === 'GET' &&
        isOnOrigin(request.url, origin) &&
        isSet(request, 'hx-request') &&
        !isSet(request, 'hx-boosted') &&
        !isSet(request, 'hx-history-restore-request') &&
        !request.isRedirected,
    )
    .flatMap(({ url, status, contentType }: PageRequest): readonly FragmentAnswer[] =>
      status === undefined ? [] : [{ url, status, contentType }],
    )
  return answers.filter(
    (answer: FragmentAnswer, index: number): boolean =>
      answers.findIndex((earlier: FragmentAnswer): boolean => earlier.url === answer.url) === index,
  )
}

const isRendered = (answer: FragmentAnswer): boolean =>
  answer.status >= FIRST_SUCCESS &&
  answer.status < FIRST_REDIRECT &&
  answer.contentType?.toLowerCase().includes('text/html') === true

const problemOf = (answer: FragmentAnswer): readonly string[] => {
  if (answer.status === 0) {
    return [`htmx fragment ${answer.url} did not answer`]
  }
  return answer.status >= FIRST_SERVER_ERROR ? [`htmx fragment ${answer.url} answered ${String(answer.status)}`] : []
}

/**
 * Judge the fragments a page requested. One that rendered HTML covers its route. A server error, or no answer,
 * is a defect. A redirect or a refusal, such as one asking for parameters only an interaction supplies, covers
 * nothing and is no defect: the route stays for the project's own specification to reach.
 * @param answers what each request answered.
 * @returns the credited paths and the problems.
 */
export const judgeFragments = (answers: readonly FragmentAnswer[]): FragmentVerdict => ({
  credited: [
    ...new Set<string>(
      answers
        .filter((answer: FragmentAnswer): boolean => isRendered(answer))
        .map((answer: FragmentAnswer): string => new URL(answer.url).pathname),
    ),
  ],
  problems: [...new Set<string>(answers.flatMap((answer: FragmentAnswer): readonly string[] => problemOf(answer)))],
})

const DOCUMENT_ELEMENT: RegExp = /<html[\s>]/iu

/**
 * Whether an answer is a fragment rather than a page: HTML that writes no `<html>` element, which every page writes
 * and no part an htmx page loads in place does. A part loaded on load and swapped with `outerHTML` has removed the
 * element naming it before the page is read, so the inventory route that renders it is told apart by its answer.
 * @param contentType the answer's content type.
 * @param body the answer's text.
 * @returns whether the answer is an HTML fragment.
 */
export const isFragmentDocument = (contentType: string | undefined, body: string): boolean =>
  contentType?.toLowerCase().includes('text/html') === true && !DOCUMENT_ELEMENT.test(body)
