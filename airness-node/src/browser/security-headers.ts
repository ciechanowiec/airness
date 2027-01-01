// The browser baseline shared by the security-header spec, the sweep's checks of individual HTML responses and a
// project's own specifications. Its disclosure part and the caching decisions of `caching-headers.ts`, which it
// includes, also judge every answer the image gate gets from the image.
//
// Two of its requirements bind the production server alone, because each would harm a developer's machine or be
// impossible there. A browser that receives Strict-Transport-Security over HTTPS remembers it for every port of
// that host, so a development server sending it on a developer's `https://localhost` would hold every other
// application on that machine to HTTPS for the length of max-age. And a development server answers over plain
// HTTP, where a session cookie a project marks Secure in production only is legitimately sent without it. The
// verification run serves the production build, or the declared `serve` script with NODE_ENV=production, so it
// is where both are judged.
import type { ServedBy } from './browser-server-policy.js'
import { cachingProblems, type Exchange } from './caching-headers.js'

// One policy, as its directives: each the directive's name, then the sources it names.
type ContentPolicy = readonly (readonly string[])[]

const ASCII: RegExp = /^\p{ASCII}*$/u

// A browser compares directive names, keywords, schemes and hosts without case, so the value is read in lower case.
// It splits a directive at ASCII white space alone and ignores one that holds a character outside ASCII, such as the
// no-break space of a policy pasted from a web page. A response may send several policies, which Playwright joins
// with a comma, or with a line feed in the `headers()` of a navigation in Chromium.
const policiesOf = (value: string): readonly ContentPolicy[] =>
  value
    .toLowerCase()
    .split(/[,\n]/u)
    .map(
      (policy: string): ContentPolicy =>
        policy
          .split(';')
          .filter((part: string): boolean => ASCII.test(part))
          .map((part: string): readonly string[] => part.trim().split(/[\t\f\r ]+/u)),
    )

// A browser reads the first of two directives of one name and ignores the second.
const sourcesOf = (policy: ContentPolicy, name: string): readonly string[] | undefined =>
  policy.find(([declared]: readonly string[]): boolean => declared === name)?.slice(1)

// The directive that governs script where no narrower one does, or undefined when the policy leaves script free.
const generalDirective = (policy: ContentPolicy): string | undefined =>
  ['script-src', 'default-src'].find((name: string): boolean => sourcesOf(policy, name) !== undefined)

// The schemes that admit a script whoever wrote it: those any server answers under, with `ws:` and `wss:`, under
// which WebKit loads a script over HTTP or HTTPS too, and `data:`, whose address carries the code itself. `blob:` is none of
// them, because only a script makes such an address.
const ANY_ORIGIN_SCHEMES: ReadonlySet<string> = new Set(['https:', 'http:', 'wss:', 'ws:', 'data:'])

// The host `*`, with or without a scheme, a port and a path. A wildcard below a named domain, as in
// `*.example.com`, still names whose scripts it admits.
const ANY_HOST: RegExp = /^(?:[a-z][a-z\d+.-]*:\/\/)?\*(?:[:/].*)?$/u

const isAnyOrigin = (source: string): boolean => ANY_ORIGIN_SCHEMES.has(source) || ANY_HOST.test(source)

// A browser ignores `'unsafe-inline'` beside a nonce or a hash, but a malformed one brings it back into force, so the
// keyword is refused there too. WebKit also reads it where the space after it is missing, so it is looked for inside
// each source.
const inlineProblems = (name: string, sources: readonly string[]): readonly string[] =>
  sources.some((source: string): boolean => source.includes("'unsafe-inline'"))
    ? [`${name} must not allow 'unsafe-inline'`]
    : []

// Under 'strict-dynamic' a browser ignores every scheme and host, which then serve only browsers that don't know it.
const originProblems = (name: string, sources: readonly string[]): readonly string[] =>
  sources.includes("'strict-dynamic'")
    ? []
    : sources
        .filter((source: string): boolean => isAnyOrigin(source))
        .map(
          (source: string): string =>
            `${name} must not allow ${source}, which admits a script from anywhere; name 'self' or exact origins, ` +
            'or admit scripts by nonce or hash',
        )

/** The ways one policy fails to hold script back, apart by kind. */
interface ScriptProblems {
  readonly inline: readonly string[]
  readonly origin: readonly string[]
}

// `script-src-elem` overrides the general directive for script elements and `script-src-attr` for event-handler
// attributes. The general one is judged beside them all the same, because it still governs workers, and every script
// in a browser that doesn't know the narrower two. No handler is loaded from an address, so the origins
// `script-src-attr` names admit nothing.
const policyProblems = (policy: ContentPolicy, general: string): ScriptProblems => {
  const loading: readonly string[] = [general, 'script-src-elem']
  return {
    inline: [...loading, 'script-src-attr'].flatMap((name: string): readonly string[] =>
      inlineProblems(name, sourcesOf(policy, name) ?? []),
    ),
    origin: loading.flatMap((name: string): readonly string[] => originProblems(name, sourcesOf(policy, name) ?? [])),
  }
}

// A browser runs a script only when every policy of the response admits it, so one policy that refuses a kind of
// script makes up for the others.
const sharedProblems = (problems: readonly (readonly string[])[]): readonly string[] =>
  problems.every((found: readonly string[]): boolean => found.length > 0) ? problems.flat() : []

const scriptProblems = (value: string): readonly string[] => {
  const judged: readonly ScriptProblems[] = policiesOf(value).flatMap(
    (policy: ContentPolicy): readonly ScriptProblems[] => {
      const general: string | undefined = generalDirective(policy)
      return general === undefined ? [] : [policyProblems(policy, general)]
    },
  )
  return [
    ...(value.length === 0 ? ['content-security-policy must be declared'] : []),
    ...(judged.length === 0 ? ['constrain script through script-src or default-src'] : []),
    ...sharedProblems(judged.map(({ inline }: ScriptProblems): readonly string[] => inline)),
    ...sharedProblems(judged.map(({ origin }: ScriptProblems): readonly string[] => origin)),
  ]
}

const declaresFraming = (value: string): boolean =>
  policiesOf(value).some((policy: ContentPolicy): boolean => sourcesOf(policy, 'frame-ancestors') !== undefined)

/**
 * The shortest Strict-Transport-Security lifetime the production server may declare, in seconds: one year.
 *
 * The policy protects only a visit that falls inside max-age of the previous one, so a short lifetime lapses
 * for the occasional visitor and hands their next first request back to plain HTTP, where it can be redirected
 * or read. One year is also the floor the browsers' preload list admits, the one route to protecting the very
 * first visit, and what OWASP recommends at least.
 */
const MINIMUM_TRANSPORT_SECURITY_SECONDS: number = 31_536_000

const TRANSPORT_SECURITY_HEADER: string = 'strict-transport-security'

const TRANSPORT_SECURITY_REPAIR: string =
  `send ${TRANSPORT_SECURITY_HEADER} from the production server with max-age=` +
  `${String(MINIMUM_TRANSPORT_SECURITY_SECONDS)} (one year) or more`

// RFC 6797 directives: `name[=value]` separated by semicolons, names compared without case, a value either a
// token or a quoted string. A directive that appears twice makes the whole header invalid, and a browser then
// ignores it, so two max-age directives are as good as none.
const maxAgesOf = (value: string): readonly string[] =>
  value.split(';').flatMap((part: string): readonly string[] => {
    const separator: number = part.indexOf('=')
    const name: string = (separator === -1 ? part : part.slice(0, separator)).trim().toLowerCase()
    return name === 'max-age' && separator !== -1
      ? [
          part
            .slice(separator + 1)
            .trim()
            .replaceAll('"', ''),
        ]
      : []
  })

const transportSecurityProblems = (value: string | undefined): readonly string[] => {
  if (value === undefined) {
    return [`${TRANSPORT_SECURITY_HEADER} must be declared; ${TRANSPORT_SECURITY_REPAIR}`]
  }
  const ages: readonly string[] = maxAgesOf(value)
  const age: string | undefined = ages.length === 1 ? ages[0] : undefined
  return age !== undefined && /^\d+$/u.test(age) && Number(age) >= MINIMUM_TRANSPORT_SECURITY_SECONDS
    ? []
    : [`${TRANSPORT_SECURITY_HEADER} is "${value}"; ${TRANSPORT_SECURITY_REPAIR}`]
}

// Playwright joins the Set-Cookie lines of one response with a line feed, the one header it does not join with
// a comma, because a cookie's Expires date carries a comma of its own.
const cookieLines = (value: string | undefined): readonly string[] =>
  (value ?? '')
    .split('\n')
    .map((line: string): string => line.trim())
    .filter((line: string): boolean => line.length > 0)

// RFC 6265 attributes follow the name-value pair, each `name[=value]`, the name compared without case. A browser
// ignores a value written after Secure, so `Secure=yes` is as secure as `Secure`.
const isSecureCookie = (line: string): boolean =>
  line
    .split(';')
    .slice(1)
    .some((attribute: string): boolean => attribute.split('=', 1).join('').trim().toLowerCase() === 'secure')

const cookieName = (line: string): string => {
  const pair: string = line.split(';', 1).join('')
  const separator: number = pair.indexOf('=')
  return (separator === -1 ? pair : pair.slice(0, separator)).trim()
}

const cookieProblems = (value: string | undefined): readonly string[] =>
  cookieLines(value)
    .filter((line: string): boolean => !isSecureCookie(line))
    .map(
      (line: string): string =>
        `cookie "${cookieName(line)}" is set without Secure, so a browser sends it over plain HTTP too; mark ` +
        'every cookie the production server sets Secure',
    )

// A product version a Server header names, as in `nginx/1.25.3`, `Apache-Coyote/1.1` or `Jetty(12.0.5)`: RFC 9110
// writes it after a slash, and some servers put it in parentheses instead.
const VERSIONED_PRODUCT: RegExp = /[/(]\s*v?\d/u

/**
 * Judge the headers that tell a client which software, and which release of it, answered. They help nobody but
 * someone matching the response against published vulnerabilities, and every server can be told to leave them
 * out, so any server is held to this, a development server included.
 * @param headers the response headers, named in lower case.
 * @returns one problem per disclosing header, or nothing.
 */
export const disclosureProblems = (headers: Readonly<Record<string, string>>): readonly string[] => {
  const poweredBy: string | undefined = headers['x-powered-by']
  const server: string | undefined = headers['server']
  return [
    ...(poweredBy === undefined
      ? []
      : [
          `x-powered-by is "${poweredBy}"; send no x-powered-by, as Next.js does under poweredByHeader: false ` +
            "in next.config and Express after app.disable('x-powered-by')",
        ]),
    ...(server !== undefined && VERSIONED_PRODUCT.test(server)
      ? [`server is "${server}"; send a server header without its version, or none`]
      : []),
  ]
}

const productionProblems = (headers: Readonly<Record<string, string>>): readonly string[] => [
  ...transportSecurityProblems(headers[TRANSPORT_SECURITY_HEADER]),
  ...cookieProblems(headers['set-cookie']),
]

/** The request an answer was given to, which its caching decisions are judged against. */
export type AnsweredRequest = Omit<Exchange, 'responseHeaders'>

/**
 * Judge the established baseline; this does not attempt complete CSP validation.
 * @param headers the response headers, named in lower case, with every Set-Cookie line of the response under
 *   `set-cookie` joined by line feeds, as Playwright's `APIResponse.headers()` and `Response.allHeaders()` give
 *   them.
 * @param servedBy which server answered: the production server a verification run starts is held to HTTPS
 *   through Strict-Transport-Security and Secure cookies as well, a development server is not.
 * @param request the request the response answered, whose method, status and headers decide what caching the
 *   response owes.
 * @returns one problem per missing or defective decision, or nothing.
 */
export const securityHeaderProblems = (
  headers: Readonly<Record<string, string>>,
  servedBy: ServedBy,
  request: AnsweredRequest,
): readonly string[] => {
  const policy: string = headers['content-security-policy'] ?? ''
  return [
    ...(headers['x-content-type-options'] === 'nosniff' ? [] : ['x-content-type-options must be nosniff']),
    ...(headers['referrer-policy'] === undefined ? ['referrer-policy must be declared'] : []),
    ...(headers['x-frame-options'] === undefined && !declaresFraming(policy)
      ? ['declare a framing decision through x-frame-options or frame-ancestors']
      : []),
    ...scriptProblems(policy),
    ...disclosureProblems(headers),
    ...cachingProblems({ ...request, responseHeaders: headers }),
    ...(servedBy === 'production' ? productionProblems(headers) : []),
  ]
}
