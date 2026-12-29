// The scan of a booted image with Nuclei, whose templates know the mistakes others made: a repository, a backup or an
// environment file served, a debug endpoint left open, an origin trusted that should not be, a default login, a
// product with a known hole. Every match fails the image. A template whose match says no more than that something
// exists, such as a login page or a technology, is not run at all, because no verdict follows from it, and Nuclei's own
// severity decides nothing: it rates an application that trusts every origin with credentials as information.
//
// The scanner shares the network of the application's container, so it asks the application at the host it declares,
// and by then the application is off every network that leads outside, so a template can reach nothing but it. Nuclei
// exits 0 whatever it finds and whether or not anything answered, so a scan counts only when the control template
// matched, before and after, and when few enough of its requests were lost.
import { type RunResult, tailOf } from '#src/exec'
import { asRecord, asText, parseJsonc } from '#src/json-shapes'
import { CONTROL_PATH, CONTROL_TEMPLATE, TEMPLATES_ROOT } from './image-scanner.js'

/** What the image gate asks of the scan of one booted image. */
export interface ScanRequest {
  /** The scanner image the gate built. */
  readonly scanner: string
  /** The matches the project declared harmless, each a template and a path, such as `git-config /docs/config`. */
  readonly exemptions: readonly string[]
}

// The groups of templates in which a match is a mistake.
const GROUPS: readonly string[] = ['cves', 'cnvd', 'vulnerabilities', 'exposures', 'misconfiguration', 'default-logins']

// Templates of those groups whose match is no mistake here.
const PASSED_OVER: readonly string[] = [
  // The security-header baseline decides which headers and which cookie attributes an application declares.
  'http-missing-security-headers',
  'missing-cookie-samesite-strict',
  'cookies-without-httponly',
  'cookies-without-secure',
  'weak-csp-detect',
  'weak-hsts-detect',
  'csp-script-src-wildcard',
  'csp-report-only-only',
  'xss-deprecated-header',
  'missing-sri',
  // Properties of the GraphQL server a framework brings, rather than of the project that uses it.
  'graphql-alias-batching',
  'graphql-field-suggestion',
  'graphql-directive-overloading',
  // Takes any page whose title starts with Dashboard and that links to a sign-out for one Jenkins opened to a default
  // password, an admin panel that only leads a visitor to its sign-in among them.
  'jenkins-weak-password',
]

const SCAN_TIMEOUT_SECONDS: number = 10

/** How fast a scan asks. */
interface Pace {
  readonly requestsPerSecond: number
  readonly concurrentTemplates: number
}

const FAST: Pace = { requestsPerSecond: 500, concurrentTemplates: 50 }

// The pace of the second scan an application gets when the first was too fast for it, or for a machine busy with
// other work.
const GENTLE: Pace = { requestsPerSecond: 100, concurrentTemplates: 10 }

/** The time one scan may take, beyond which it proves nothing: enough for an application that answers 11 a second. */
const DEADLINE_MINUTES: number = 30
const SECONDS_PER_MINUTE: number = 60
const STATISTICS_SECONDS: number = 15

/**
 * The share of its requests a scan may lose. A scan of an application that keeps up loses about three in a thousand,
 * to templates that ask other ports or malformed addresses; one that lost seven had missed a finding.
 */
const LOST_SHARE: number = 0.005

const PERCENT: number = 100

const scanArguments = (container: string, scanner: string, options: readonly string[]): readonly string[] => [
  'run',
  '--rm',
  `--name=${container}-scan`,
  `--network=container:${container}`,
  '--cap-drop=ALL',
  '--security-opt=no-new-privileges',
  '--entrypoint=timeout',
  scanner,
  String(DEADLINE_MINUTES * SECONDS_PER_MINUTE),
  'nuclei',
  ...options,
  '-templates',
  CONTROL_PATH,
  '-disable-update-check',
  // A template that waits for a call from outside needs a server of its vendor's.
  '-no-interactsh',
  // A host is otherwise passed over after 30 errors, and the rest of the templates with it.
  '-no-mhe',
  '-system-resolvers',
  // A redirect that leaves the application, such as one to a sign-in elsewhere, leads nowhere from here.
  '-follow-host-redirects',
  '-timeout',
  String(SCAN_TIMEOUT_SECONDS),
  '-no-color',
  '-silent',
  '-jsonl',
  '-omit-raw',
  '-omit-template',
  '-http-stats',
  '-stats',
  '-stats-json',
  '-stats-interval',
  String(STATISTICS_SECONDS),
]

const targetArguments = (targets: readonly string[]): readonly string[] =>
  targets.flatMap((target: string): readonly string[] => ['-target', target])

const fullScan = (targets: readonly string[], pace: Pace): readonly string[] => [
  ...targetArguments(targets),
  ...GROUPS.flatMap((group: string): readonly string[] => ['-templates', `${TEMPLATES_ROOT}/http/${group}`]),
  '-exclude-id',
  PASSED_OVER.join(','),
  '-rate-limit',
  String(pace.requestsPerSecond),
  '-concurrency',
  String(pace.concurrentTemplates),
]

/** One template that matched the application, and the path it matched at. */
interface Match {
  readonly template: string
  readonly name: string
  readonly path: string
  readonly address: string
}

const recordsOf = (printed: string): readonly Record<string, unknown>[] =>
  printed
    .split('\n')
    .map((line: string): string => line.trim())
    .filter((line: string): boolean => line.startsWith('{'))
    .map((line: string): Record<string, unknown> => asRecord(parseJsonc(line).value))

const pathOf = (address: string): string => (URL.canParse(address) ? new URL(address).pathname : address)

const readMatches = (printed: string): readonly Match[] =>
  recordsOf(printed).flatMap((record: Record<string, unknown>): readonly Match[] => {
    const template: string = asText(record['template-id'])
    const address: string = asText(record['matched-at'])
    return template.length === 0
      ? []
      : [{ template, name: asText(asRecord(record['info'])['name']), path: pathOf(address), address }]
  })

const isControl = (match: Match): boolean => match.template === CONTROL_TEMPLATE

const keyOf = (match: Match): string => `${match.template} ${match.path}`

// The answers a rate limit or an exhausted pool gives instead of the application's own, as Nuclei counts them by status
// at the end of a scan. It names the most frequent statuses alone, among them any that hid much.
const REFUSED: RegExp = /^ {2}(?:429|503): \d+$/gmu
const STATUSES: string = 'Top Status Codes'

// Nuclei prints its statistics as it works, each line whole, so the last one is the scan's.
const lostRequests = (output: string): string | undefined => {
  const last: Record<string, unknown> | undefined = recordsOf(output).findLast(
    (record: Record<string, unknown>): boolean => 'requests' in record && 'errors' in record,
  )
  const requests: number = Number(last?.['requests'] ?? 0)
  if (requests === 0 || !output.includes(STATUSES)) {
    return 'the scan did not report the requests it made and how they were answered'
  }
  const errors: number = Number(last?.['errors'])
  const refused: number = (output.match(REFUSED) ?? [])
    .map((line: string): number => Number(line.split(': ').at(-1)))
    .reduce((sum: number, count: number): number => sum + count, 0)
  return errors + refused > requests * LOST_SHARE
    ? `the scan lost ${String(errors)} of its ${String(requests)} requests, and ${String(refused)} more were answered ` +
        `429 or 503, although it was repeated at ${String(GENTLE.requestsPerSecond)} requests a second; together they ` +
        `may be ${String(LOST_SHARE * PERCENT)}%, because each hides what it would have found. Hand the image a higher ` +
        'rate limit through a variable of the test wrapper, or run the gate on a machine less busy'
    : undefined
}

const brokenScan = (result: RunResult): readonly string[] => [
  `the scan of the running application did not complete within ${String(DEADLINE_MINUTES)} minutes, or failed (exit ` +
    `code ${String(result.code)}):`,
  // A line of JSON is a match, which can quote a secret the application served, or a statistic.
  ...tailOf(
    result.output
      .split('\n')
      .filter((line: string): boolean => !line.trimStart().startsWith('{'))
      .join('\n'),
  ),
]

// An address can carry a request of hundreds of characters, of which the start says what was sent.
const ADDRESS_LENGTH: number = 160

const shortened = (address: string): string =>
  address.length > ADDRESS_LENGTH ? `${address.slice(0, ADDRESS_LENGTH)}...` : address

const matchFinding = (match: Match): string =>
  `${match.template} matched ${shortened(match.address)}: ${match.name}; repair what it names, or, where the match is no ` +
  `mistake, declare it with its reason as { "pattern": "${keyOf(match)}" } under airness.scanExemptions`

const judged = (matches: readonly Match[], exemptions: readonly string[]): readonly string[] => {
  const matched: ReadonlySet<string> = new Set(matches.map((match: Match): string => keyOf(match)))
  // A template can match one address with several requests, and each template is reported there once.
  const reported: ReadonlyMap<string, Match> = new Map(
    matches
      .filter((match: Match): boolean => !(isControl(match) || exemptions.includes(keyOf(match))))
      .map((match: Match): readonly [string, Match] => [keyOf(match), match]),
  )
  return [
    ...[...reported.values()].map((match: Match): string => matchFinding(match)),
    ...exemptions
      .filter((exemption: string): boolean => !matched.has(exemption))
      .map(
        (exemption: string): string =>
          `airness.scanExemptions entry "${exemption}" excuses nothing: that template matched nothing at that path; ` +
          'delete it',
      ),
  ]
}

const SILENT: string =
  'the application answered on its published port but not the scan, which asks it on the loopback of its container; let ' +
  'it listen on every address, such as with ENV HOSTNAME=0.0.0.0 for the standalone server of Next.js'

const STOPPED: string =
  'the application no longer answered once the scan was over, so a request of the scan stopped it; its log follows'

/** The outcome of a scan. */
export interface ScanVerdict {
  readonly findings: readonly string[]
  /** Whether the application stopped answering during the scan, which its log explains. */
  readonly hasStopped: boolean
}

const verdict = (findings: readonly string[], hasStopped: boolean = false): ScanVerdict => ({ findings, hasStopped })

const hasControl = (result: RunResult): boolean =>
  readMatches(result.stdout).some((match: Match): boolean => isControl(match))

/**
 * Scan a booted application, which nothing outside its own networks reaches any more.
 * @param docker runs docker with the arguments.
 * @param container the application's container.
 * @param targets the addresses the application is served at inside its container.
 * @param request the scanner image and the matches the project declared harmless.
 * @returns the findings: every match that is not exempted, every exemption that excused nothing, or why the scan
 *   does not count.
 */
export const scanRunning = (
  docker: (commandArguments: readonly string[]) => RunResult,
  container: string,
  targets: readonly string[],
  request: ScanRequest,
): ScanVerdict => {
  const scanAt = (pace: Pace): RunResult => docker(scanArguments(container, request.scanner, fullScan(targets, pace)))
  const fast: RunResult = scanAt(FAST)
  const isTooFast: boolean = fast.code === 0 && hasControl(fast) && lostRequests(fast.output) !== undefined
  const scan: RunResult = isTooFast ? scanAt(GENTLE) : fast
  if (scan.code !== 0) {
    return verdict(brokenScan(scan))
  }
  if (!hasControl(scan)) {
    return verdict([SILENT])
  }
  const after: RunResult = docker(scanArguments(container, request.scanner, targetArguments(targets)))
  if (!hasControl(after)) {
    return verdict([STOPPED], true)
  }
  // What a scan matched stands, however much of it was lost.
  const lost: string | undefined = lostRequests(scan.output)
  return verdict([...(lost === undefined ? [] : [lost]), ...judged(readMatches(scan.stdout), request.exemptions)])
}
