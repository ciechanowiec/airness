// What a booted application gives away that no scanner of known mistakes asks for: the source maps of its own scripts,
// which hand every visitor the sources the build minified, and the stack trace of a failure, which names the code and
// the libraries behind it. A failure is provoked with requests every application meets, malformed ones, and the
// status it is answered with is not judged: a framework answers some of them 500 of its own accord.

import type { SentRequest } from './image-request.js'

/** One answer of the application, or why none came. */
export type Reading =
  | { readonly status: number; readonly location: string | undefined; readonly body: string }
  | { readonly problem: string }

/** Asks the application one address, without following a redirect. */
export type Read = (url: string, request?: SentRequest) => Promise<Reading>

const FORM_TYPE: string = 'application/x-www-form-urlencoded'

const withBody = (method: string, type: string, body: string): SentRequest => ({
  method,
  headers: { 'content-type': type },
  body,
})

/** A request that cannot be served, by what is wrong with it. */
interface Malformed {
  readonly what: string
  readonly suffix: string
  readonly request: SentRequest | undefined
}

const MALFORMED: readonly Malformed[] = [
  { what: 'GET with an address that names nothing', suffix: '%25%25', request: undefined },
  {
    what: 'POST of a multipart body without a boundary',
    suffix: '',
    request: withBody('POST', 'multipart/form-data', 'x'),
  },
  { what: 'POST of a truncated JSON body', suffix: '', request: withBody('POST', 'application/json', '{') },
  { what: 'PUT of a form with a broken escape', suffix: '', request: withBody('PUT', FORM_TYPE, 'a=% x') },
]

// A frame of a stack trace as Java, Node.js or Python prints it, at the start of a line, where the line may be one
// inside a JSON string or an HTML page.
const LINE_START: string = String.raw`(?:^|\n|\\n|>)(?:[ \t]|\\t|&nbsp;)*`
const FRAMES: readonly RegExp[] = [
  new RegExp(String.raw`${LINE_START}at [\w.$/<>@]{1,300}\([\w$]{1,200}\.(?:java|kt|groovy|scala):\d{1,6}\)`, 'u'),
  new RegExp(String.raw`${LINE_START}at [^\n()]{0,300}\(?(?:file:|node:|/)[^\n():]{1,500}:\d{1,6}:\d{1,6}`, 'u'),
  new RegExp(
    String.raw`${LINE_START}File (?:"|\\"|&quot;|&#34;)[^\n"]{1,500}(?:"|\\"|&quot;|&#34;), line \d{1,6}`,
    'u',
  ),
]

// Whether a body shows a frame of a stack trace.
const containsStackTrace = (body: string): boolean => FRAMES.some((frame: RegExp): boolean => frame.test(body))

const traceFindings = async (read: Read, origin: string, path: string): Promise<readonly string[]> => {
  const findings: readonly (readonly string[])[] = await Promise.all(
    MALFORMED.map(async (malformed: Malformed): Promise<readonly string[]> => {
      const reading: Reading = await read(`${origin}${path}${malformed.suffix}`, malformed.request)
      if (!('body' in reading)) {
        return [`${path}: a ${malformed.what} got no answer: ${reading.problem}; answer it with a client error`]
      }
      return containsStackTrace(reading.body)
        ? [
            `${path}: a ${malformed.what} is answered ${String(reading.status)} with a stack trace; answer a failure ` +
              'with a message of its own, and leave the trace to the log',
          ]
        : []
    }),
  )
  return findings.flat()
}

const REDIRECTS: number = 5
const FIRST_REDIRECT: number = 300
const FIRST_CLIENT_ERROR: number = 400

// An address that was asked and did not answer, which says nothing about what it gives away.
interface Unanswered {
  readonly unanswered: string
}

const unanswered = (url: string, problem: string): Unanswered => ({
  unanswered: `${new URL(url).pathname} got no answer: ${problem}`,
})

// The address a reference leads to, undefined when it leaves the origin of the address it was read at.
const sameOrigin = (reference: string, base: string): string | undefined => {
  if (!URL.canParse(reference, base)) {
    return undefined
  }
  const resolved: URL = new URL(reference, base)
  return resolved.origin === new URL(base).origin ? resolved.href : undefined
}

interface Page {
  readonly url: string
  readonly body: string
}

// The page a path leads to on the application's own origin, undefined when it leads elsewhere or nowhere.
const pageAt = async (read: Read, url: string, left: number = REDIRECTS): Promise<Page | Unanswered | undefined> => {
  const reading: Reading = await read(url)
  if (!('body' in reading)) {
    return unanswered(url, reading.problem)
  }
  const { status, location, body } = reading
  if (location === undefined || status < FIRST_REDIRECT || status >= FIRST_CLIENT_ERROR) {
    return { url, body }
  }
  const next: string | undefined = sameOrigin(location, url)
  return left === 0 || next === undefined ? undefined : await pageAt(read, next, left - 1)
}

const SCRIPT: RegExp = /<script\b[^>]*\ssrc=["']?([^\s"'>]+)/giu
const MAP_REFERENCE: RegExp = /[#@]\s*sourceMappingURL=([^\s'"*]+)/gu
const MAP_SHAPE: RegExp = /^\s*\{[\s\S]*"(?:mappings|sections)"\s*:/u
const INLINE_MAP: RegExp = /^data:[^,]*;base64,(.*)$/u

/** Where a script's source map is served, its own address for one it holds inline, or undefined when none is. */
type MapAddress = string | Unanswered | undefined

const servedMap = async (read: Read, map: string): Promise<MapAddress> => {
  const reading: Reading = await read(map)
  if (!('body' in reading)) {
    return unanswered(map, reading.problem)
  }
  return MAP_SHAPE.test(reading.body) ? map : undefined
}

const sourceMapOf = async (read: Read, script: string): Promise<MapAddress> => {
  const reading: Reading = await read(script)
  if (!('body' in reading)) {
    return unanswered(script, reading.problem)
  }
  const reference: string | undefined = [...reading.body.matchAll(MAP_REFERENCE)].at(-1)?.[1]
  if (reference === undefined) {
    return undefined
  }
  const inline: string | undefined = INLINE_MAP.exec(reference)?.[1]
  if (inline !== undefined) {
    return MAP_SHAPE.test(Buffer.from(inline, 'base64').toString('utf8')) ? script : undefined
  }
  const map: string | undefined = sameOrigin(reference, script)
  return map === undefined ? undefined : await servedMap(read, map)
}

const scriptsOf = (page: Page): readonly string[] => [
  ...new Set<string>(
    [...page.body.matchAll(SCRIPT)].flatMap(([, source = '']: RegExpExecArray): readonly string[] => {
      const script: string | undefined = sameOrigin(source.replaceAll('&amp;', '&'), page.url)
      return script === undefined ? [] : [script]
    }),
  ),
]

const sourceMapFindings = async (read: Read, origin: string, path: string): Promise<readonly string[]> => {
  const page: Page | Unanswered | undefined = await pageAt(read, `${origin}${path}`)
  if (page === undefined || 'unanswered' in page) {
    return page === undefined ? [] : [`${path}: ${page.unanswered}`]
  }
  const maps: readonly MapAddress[] = await Promise.all(
    scriptsOf(page).map(async (script: string): Promise<MapAddress> => await sourceMapOf(read, script)),
  )
  const silent: readonly string[] = maps.flatMap((map): readonly string[] =>
    typeof map === 'object' ? [`${path}: ${map.unanswered}`] : [],
  )
  const [first, ...others]: readonly string[] = maps.filter((map): map is string => typeof map === 'string')
  return first === undefined
    ? silent
    : [
        ...silent,
        `${path}: ${String(others.length + 1)} script(s) of the page serve their source map, such as ` +
          `${new URL(first).pathname}, which hands every visitor the sources; build without public source maps, as ` +
          'Next.js does while productionBrowserSourceMaps is off',
      ]
}

/**
 * What the application gives away at each path.
 * @param read asks the application one address.
 * @param origin the origin it is served on.
 * @param paths the paths.
 * @returns the findings.
 */
export const leakFindings = async (
  read: Read,
  origin: string,
  paths: readonly string[],
): Promise<readonly string[]> => {
  const findings: readonly (readonly string[])[] = await Promise.all(
    paths.flatMap((path: string): readonly Promise<readonly string[]>[] => [
      sourceMapFindings(read, origin, path),
      traceFindings(read, origin, path),
    ]),
  )
  return findings.flat()
}
