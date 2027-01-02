// Boots a project's image against the services its wrapper started, inside that wrapper: the image gate builds the
// image, and this runs it as a container on the networks image-networks.ts describes, hands it the services and its own
// origin, and asks it over HTTP until every probed path answers or the time a healthy start needs is over. The answers
// must not name the software behind them, and must declare caching no shared cache turns against a visitor, which is
// the first place the image itself, rather than a server a test starts, is asked. Once it answers, it is asked for what
// a visitor must never see, and then scanned for known mistakes.
//
// The services are handed over in the variables the plan names, whose addresses point at ports Docker published on
// the host's loopback. A container's loopback is its own, so each such address is rewritten to the service
// container and its port, which the network they share resolves, the same way on Docker Desktop, Colima and Linux. The
// container is named under the run's prefix, so the run's removal and its guard take it with the services however
// the run ends; this removes it itself once the verdict is in.

import { isIP } from 'node:net'
import { LOOPBACK } from '#src/browser/browser-origin'
import { cachingProblems } from '#src/browser/caching-headers'
import { disclosureProblems } from '#src/browser/security-headers'
import type { RunResult } from '#src/exec'
import { asRecord, isArray, parseJsonc } from '#src/json-shapes'
import { type BeyondPages, defectFindings, type Read, type Reading } from './image-defects.js'
import { type BootNetworks, joinNetworks, networksOf } from './image-networks.js'
import type { SentRequest } from './image-request.js'
import { type ScanRequest, type ScanVerdict, scanRunning } from './image-scan.js'
import {
  type PublishedPort,
  parseServicesDescription,
  SERVICES_DESCRIPTION_VARIABLE,
  type ServicesDescription,
} from './services-description.js'

/** What the image gate asks of one boot. */
export interface BootRequest {
  /** The image the gate built. */
  readonly image: string
  /** The one TCP port the image exposes. */
  readonly containerPort: number
  /** The origin the member declares, whose scheme and host the served origin keeps. */
  readonly serverUrl: string
  /** The variables the application reads its own origin from. */
  readonly serverUrlVariables: readonly string[]
  /** The paths asked, each of which must answer below 500. */
  readonly probes: readonly string[]
  /** What is asked once beside those paths, each of which must answer below 500 too. */
  readonly beyond: BeyondPages
  /** The scan of the application, undefined for a gate run outside `mvn verify`, which pins no scanner. */
  readonly scan: ScanRequest | undefined
}

const isTextList = (raw: unknown): raw is readonly string[] =>
  isArray(raw) && raw.every((entry: unknown): boolean => typeof entry === 'string')

const isBeyondPages = (raw: unknown): raw is BeyondPages => {
  const { undecodable, staticFile } = asRecord(raw)
  return typeof undecodable === 'string' && (staticFile === undefined || typeof staticFile === 'string')
}

const isPortNumber = (raw: unknown): raw is number => typeof raw === 'number' && Number.isSafeInteger(raw)

const isOrigin = (raw: unknown): raw is string => typeof raw === 'string' && URL.canParse(raw)

const isScanRequest = (raw: unknown): raw is ScanRequest => {
  const { scanner, exemptions } = asRecord(raw)
  return typeof scanner === 'string' && isTextList(exemptions)
}

const isOptionalScan = (raw: unknown): raw is ScanRequest | undefined => raw === undefined || isScanRequest(raw)

const isBootRequest = (raw: unknown): raw is BootRequest => {
  const { image, containerPort, serverUrl, serverUrlVariables, probes, beyond, scan } = asRecord(raw)
  return [
    typeof image === 'string',
    isPortNumber(containerPort),
    isOrigin(serverUrl),
    isTextList(serverUrlVariables),
    isTextList(probes),
    isBeyondPages(beyond),
    isOptionalScan(scan),
  ].every(Boolean)
}

/**
 * Read a request from the JSON the image gate passed.
 * @param text the JSON, undefined when none was passed.
 * @returns the request, or undefined when there is none or it is malformed.
 */
export const parseBootRequest = (text: string | undefined): BootRequest | undefined => {
  const record: Record<string, unknown> = asRecord(text === undefined ? undefined : parseJsonc(text).value)
  return isBootRequest(record) ? record : undefined
}

/** The answer to one request, with its headers named in lower case, or why none came. */
type ProbeOutcome =
  { readonly status: number; readonly headers: Readonly<Record<string, string>> } | { readonly problem: string }

/** The verdict of one boot. */
export interface BootVerdict {
  readonly ok: boolean
  readonly findings: readonly string[]
}

/** What a boot does to the machine, replaceable so its decisions can be measured without Docker. */
export interface BootRuntime {
  /** Run docker with these arguments, with the variables added to the environment it is started in. */
  readonly docker: (commandArguments: readonly string[], environment?: Readonly<Record<string, string>>) => RunResult
  /** Ask the application one of its addresses through the loopback port it is published on. */
  readonly probe: (url: string, port: number) => Promise<ProbeOutcome>
  /** Ask the same way and read the body, for what the application gives away in it. */
  readonly read: (url: string, port: number, request?: SentRequest) => Promise<Reading>
  /** A loopback port nothing listens on. */
  readonly freePort: () => Promise<number>
  readonly pause: (milliseconds: number) => Promise<void>
  readonly now: () => number
  /** The environment the wrapper started the boot with. */
  readonly environment: Readonly<Record<string, string | undefined>>
}

/**
 * How long an application may take from its container starting to answering every probe. A server answers within
 * seconds of starting, and a JVM that also migrates an empty database within a minute, so a container still
 * silent after two is not starting.
 */
const BOOT_TIMEOUT_MS: number = 120_000

const POLL_INTERVAL_MS: number = 1000
const MILLISECONDS_PER_SECOND: number = 1000
const LOG_LINES: string = '80'
const SERVER_ERROR: number = 500
// The names of the host's loopback a handed-over address may use, as one alternation.
const LOOPBACK_NAMES: string = String.raw`(?:127\.0\.0\.1|localhost|\[::1\])`
const STATE_FIELDS: number = 2

/**
 * A handed-over value with each address of a published port on the host's loopback replaced by the service
 * container and port behind it.
 * @param value the value, such as a connection string.
 * @param published the published ports of the run.
 * @returns the value the container is given.
 */
const containerAddressOf = (value: string, published: readonly PublishedPort[]): string =>
  published.reduce(
    (current: string, entry: PublishedPort): string =>
      current.replaceAll(
        new RegExp(String.raw`${LOOPBACK_NAMES}:${String(entry.port)}(?!\d)`, 'gu'),
        (): string => `${entry.host}:${String(entry.containerPort)}`,
      ),
    value,
  )

/**
 * The origin of the application: the declared one's scheme and host, on the port the application listens on inside its
 * container. Every request names it, the gate's own through the published port and the scan's from within the
 * container, so an application that checks its host or redirects to its own origin answers them alike.
 * @param serverUrl the declared origin.
 * @param port the port.
 * @returns the origin, without the port its scheme implies.
 */
const servedOriginOf = (serverUrl: string, port: number): string => {
  const { protocol, hostname }: URL = new URL(serverUrl)
  return new URL(`${protocol}//${hostname}:${String(port)}`).origin
}

// The application's own host leads to itself inside the container, where only `localhost` and addresses do already.
const hostArguments = (serverUrl: string): readonly string[] => {
  const { hostname }: URL = new URL(serverUrl)
  const isKnown: boolean = hostname === 'localhost' || isIP(hostname.replaceAll(/[[\]]/gu, '')) > 0
  return isKnown ? [] : [`--add-host=${hostname}:${LOOPBACK}`]
}

/**
 * The variables the container starts with: the services the wrapper handed over, rewritten to the service containers,
 * and the served origin in each variable the application reads its own origin from.
 * @param description what the wrapper started and handed over.
 * @param request the boot request.
 * @param origin the served origin.
 * @param environment the wrapper's environment, which holds the handed-over values.
 * @returns the variables.
 */
const containerEnvironment = (
  description: ServicesDescription,
  request: BootRequest,
  origin: string,
  environment: Readonly<Record<string, string | undefined>>,
): Readonly<Record<string, string>> => ({
  ...Object.fromEntries(
    description.variables.map((name: string): readonly [string, string] => [
      name,
      containerAddressOf(environment[name] ?? '', description.published),
    ]),
  ),
  ...Object.fromEntries(request.serverUrlVariables.map((name: string): readonly [string, string] => [name, origin])),
})

/**
 * How the container runs: as a hardened deployment runs it, with a root filesystem it cannot write, no capability
 * and no way to gain a privilege. Only `/tmp` and the volumes the image declares stay writable.
 */
const HARDENING: readonly string[] = [
  '--read-only',
  '--tmpfs=/tmp',
  '--cap-drop=ALL',
  '--security-opt=no-new-privileges',
]

/**
 * The `docker create` arguments of the image's container. The values travel in docker's own environment and only the
 * names on its command line, so no credential the wrapper made appears in a process listing.
 * @param request the boot request.
 * @param description the run the container joins.
 * @param port the loopback port the image's port is published on.
 * @param variables the variables the container starts with.
 * @returns the arguments.
 */
const containerArguments = (
  request: BootRequest,
  description: ServicesDescription,
  port: number,
  variables: Readonly<Record<string, string>>,
): readonly string[] => [
  'create',
  `--name=${description.prefix}-image`,
  ...description.labels,
  `--network=${networksOf(description).published}`,
  ...HARDENING,
  ...hostArguments(request.serverUrl),
  `--publish=${LOOPBACK}:${String(port)}:${String(request.containerPort)}`,
  ...Object.keys(variables).map((name: string): string => `--env=${name}`),
  request.image,
]

const isAnswered = (outcome: ProbeOutcome): boolean => 'status' in outcome && outcome.status < SERVER_ERROR

const described = (path: string, outcome: ProbeOutcome): string =>
  'status' in outcome
    ? `GET ${path} answered ${String(outcome.status)}`
    : `GET ${path} got no answer: ${outcome.problem}`

const logsOf = (runtime: BootRuntime, name: string): readonly string[] => {
  const logs: RunResult = runtime.docker(['logs', '--tail', LOG_LINES, name])
  const lines: readonly string[] = logs.output
    .split('\n')
    .map((line: string): string => line.trimEnd())
    .filter((line: string): boolean => line.length > 0)
  return lines.length === 0
    ? ['the container wrote nothing to its log']
    : [`the last ${LOG_LINES} lines the container logged:`, ...lines.map((line: string): string => `| ${line}`)]
}

// Why the container is no longer running, or undefined while it runs.
const stopped = (runtime: BootRuntime, name: string): string | undefined => {
  const state: RunResult = runtime.docker(['inspect', '--format', '{{.State.Running}} {{.State.ExitCode}}', name])
  const [running = '', exitCode = '']: readonly string[] = state.stdout.trim().split(' ', STATE_FIELDS)
  if (state.code !== 0) {
    return `the container is gone: ${state.output.trim()}`
  }
  return running === 'true' ? undefined : `the container stopped with exit code ${exitCode}`
}

/** One boot under way. */
interface Booting {
  readonly name: string
  readonly port: number
  readonly origin: string
  readonly probes: readonly string[]
  readonly deadline: number
}

/** How a boot ended: its verdict, and whether the application answered, so there is one to ask further. */
interface BootEnd {
  readonly verdict: BootVerdict
  readonly hasAnswered: boolean
}

// What the container is allowed when it boots, named beside a boot that never answered, as the likeliest cause.
const HARDENED_BOOT: string =
  'the container ran with a read-only root filesystem, no capability and no privilege escalation; only /tmp ' +
  'and the volumes the image declares are writable, so declare each other path the application writes with VOLUME'

const unanswered = (findings: readonly string[]): BootEnd => ({
  verdict: { ok: false, findings: [...findings, HARDENED_BOOT] },
  hasAnswered: false,
})

const awaitAnswers = async (runtime: BootRuntime, booting: Booting): Promise<BootEnd> => {
  const gone: string | undefined = stopped(runtime, booting.name)
  if (gone !== undefined) {
    return unanswered([`${gone} before it answered`, ...logsOf(runtime, booting.name)])
  }
  const outcomes: readonly ProbeOutcome[] = await Promise.all(
    booting.probes.map(
      async (path: string): Promise<ProbeOutcome> => await runtime.probe(`${booting.origin}${path}`, booting.port),
    ),
  )
  if (outcomes.every((outcome: ProbeOutcome): boolean => isAnswered(outcome))) {
    const problems: readonly string[] = booting.probes.flatMap((path: string, index: number): readonly string[] => {
      const outcome: ProbeOutcome | undefined = outcomes[index]
      return outcome !== undefined && 'headers' in outcome
        ? [
            ...disclosureProblems(outcome.headers),
            ...cachingProblems({
              method: 'GET',
              status: outcome.status,
              requestHeaders: {},
              responseHeaders: outcome.headers,
            }),
          ].map((problem: string): string => `GET ${path}: ${problem}`)
        : []
    })
    return { verdict: { ok: problems.length === 0, findings: problems }, hasAnswered: true }
  }
  if (runtime.now() >= booting.deadline) {
    const silent: readonly string[] = booting.probes.flatMap((path: string, index: number): readonly string[] => {
      const outcome: ProbeOutcome = outcomes[index] ?? { problem: 'not asked' }
      return isAnswered(outcome) ? [] : [described(path, outcome)]
    })
    return unanswered([
      `the application did not answer below ${String(SERVER_ERROR)} within ${String(BOOT_TIMEOUT_MS / MILLISECONDS_PER_SECOND)} seconds of starting:`,
      ...silent,
      ...logsOf(runtime, booting.name),
    ])
  }
  await runtime.pause(POLL_INTERVAL_MS)
  return await awaitAnswers(runtime, booting)
}

const NO_SERVICES: string =
  'the test wrapper handed the image no description of its services; start them with withServices from ' +
  '@airness/node/services, which describes them when the image gate asks, or declare no testWrapper when the ' +
  'application needs none'

/** One boot with everything it was decided to run with. */
interface Plan {
  readonly request: BootRequest
  readonly description: ServicesDescription
  readonly name: string
  readonly port: number
  readonly origin: string
}

// Join the services to the boot's networks and start the container among them, or why that failed.
const startContainer = (runtime: BootRuntime, plan: Plan): string | undefined => {
  const { request, description, name, port, origin } = plan
  const unjoined: string | undefined = joinNetworks(runtime.docker, description)
  if (unjoined !== undefined) {
    return unjoined
  }
  const variables: Readonly<Record<string, string>> = containerEnvironment(
    description,
    request,
    origin,
    runtime.environment,
  )
  // The container joins the services before it starts, since an application may reach its database at once.
  for (const [step, environment] of [
    [containerArguments(request, description, port, variables), variables],
    [['network', 'connect', networksOf(description).inner, name], {}],
    [['start', name], {}],
  ] as const) {
    const result: RunResult = runtime.docker(step, environment)
    if (result.code !== 0) {
      return result.output.trim()
    }
  }
  return undefined
}

// Scan the application once it is off the network its port is published on, which leaves it its services alone.
const scanned = (runtime: BootRuntime, plan: Plan, scan: ScanRequest): readonly string[] => {
  const gone: string | undefined = stopped(runtime, plan.name)
  if (gone !== undefined) {
    return [`${gone} before its scan, at one of the requests above`, ...logsOf(runtime, plan.name)]
  }
  const { published }: BootNetworks = networksOf(plan.description)
  const left: RunResult = runtime.docker(['network', 'disconnect', published, plan.name])
  if (left.code !== 0) {
    return [`the application could not be cut off for its scan: ${left.output.trim()}`]
  }
  // A template asks addresses below the target it is given, so an application served under a path is one target there,
  // beside its origin.
  const base: string = new URL(plan.request.serverUrl).pathname
  const targets: ReadonlySet<string> = new Set([plan.origin, `${plan.origin}${base === '/' ? '' : base}`])
  const outcome: ScanVerdict = scanRunning(runtime.docker, plan.name, [...targets], scan)
  return outcome.hasStopped ? [...outcome.findings, ...logsOf(runtime, plan.name)] : outcome.findings
}

const judgedBoot = async (runtime: BootRuntime, plan: Plan): Promise<BootVerdict> => {
  const { request, name, port, origin } = plan
  const end: BootEnd = await awaitAnswers(runtime, {
    name,
    port,
    origin,
    probes: request.probes,
    deadline: runtime.now() + BOOT_TIMEOUT_MS,
  })
  if (!end.hasAnswered) {
    return end.verdict
  }
  const read: Read = async (url, asked) => await runtime.read(url, port, asked)
  const given: readonly string[] = [
    ...end.verdict.findings,
    ...(await defectFindings(read, origin, request.probes, request.beyond)),
  ]
  const findings: readonly string[] =
    request.scan === undefined ? given : [...given, ...scanned(runtime, plan, request.scan)]
  return { ok: findings.length === 0, findings }
}

/**
 * Start the image beside the wrapper's services, wait for it to answer every probe, ask it for what it must not give
 * away, scan it, and remove it.
 * @param request what the image gate asks.
 * @param runtime the machine, replaced only by tests.
 * @returns the verdict.
 */
export const bootImage = async (request: BootRequest, runtime: BootRuntime): Promise<BootVerdict> => {
  const description: ServicesDescription | undefined = parseServicesDescription(
    runtime.environment[SERVICES_DESCRIPTION_VARIABLE],
  )
  if (description === undefined) {
    return { ok: false, findings: [NO_SERVICES] }
  }
  const port: number = await runtime.freePort()
  const plan: Plan = {
    request,
    description,
    name: `${description.prefix}-image`,
    port,
    origin: servedOriginOf(request.serverUrl, request.containerPort),
  }
  try {
    const failure: string | undefined = startContainer(runtime, plan)
    return failure === undefined
      ? await judgedBoot(runtime, plan)
      : { ok: false, findings: [`the container could not be started: ${failure}`] }
  } finally {
    // A volume the image declares is created for the container alone, so it goes with the container.
    runtime.docker(['rm', '--force', '--volumes', plan.name])
  }
}
