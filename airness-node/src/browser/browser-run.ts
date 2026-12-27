// How a browser verification run is made reproducible and bounded: the clock it runs at, the pinned
// browsers it connects to, the engines it measures in, and the time each pass may take.
import { type ContainerOwner, ownerLabelArguments } from './owned-containers.js'

/** The variable naming the instant the application's clock starts at, or absent for the real clock. */
export const CLOCK_ENVIRONMENT_VARIABLE: string = 'AIRNESS_CLOCK'

/**
 * The instant every verification run starts its clocks at.
 *
 * Far in the future on purpose. The browser's cookie store keeps real time, so a shifted server that
 * believed it was earlier than now would set absolute cookie expiries the browser already considers
 * past, and every sign-in would fail. Noon, so that a run lasting hours still sees one date.
 */
const DEFAULT_CLOCK_INSTANT: string = '2100-01-01T12:00:00.000Z'

/** The clock setting that leaves every clock real. */
export const REAL_CLOCK: string = 'real'

const ISO_INSTANT: RegExp = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d{1,3})?)?(?:Z|[+-]\d{2}:\d{2})$/u

/**
 * The clock a project declared: an ISO instant, `"real"`, or the default instant for anything else.
 * @param declared the raw `airness.clock` value.
 * @returns the ISO instant to start at, or `"real"`.
 */
export const clockOf = (declared: unknown): string => {
  if (declared === REAL_CLOCK) {
    return REAL_CLOCK
  }
  return typeof declared === 'string' && ISO_INSTANT.test(declared) && !Number.isNaN(Date.parse(declared))
    ? new Date(Date.parse(declared)).toISOString()
    : DEFAULT_CLOCK_INSTANT
}

/** The variable naming the pinned browser servers the suite connects to, separated by spaces. */
export const BROWSER_ENDPOINT_ENVIRONMENT_VARIABLE: string = 'AIRNESS_BROWSER_ENDPOINT'

/**
 * The browser server one process of the suite connects to. Playwright numbers its workers from zero below
 * the worker count, and a worker that replaces one that ended takes its number, so the workers spread
 * evenly across the servers for the whole run; the runner, which has no number, takes the first.
 * @param endpoints the value of `BROWSER_ENDPOINT_ENVIRONMENT_VARIABLE`.
 * @param parallelIndex the worker's number, from `TEST_PARALLEL_INDEX`, or undefined in the runner.
 * @returns the endpoint, or undefined when no server is named.
 */
export const endpointForWorker = (
  endpoints: string | undefined,
  parallelIndex: string | undefined,
): string | undefined => {
  const named: readonly string[] = (endpoints ?? '')
    .split(/\s+/u)
    .filter((endpoint: string): boolean => endpoint !== '')
  const index: number = Number(parallelIndex)
  return named[Number.isSafeInteger(index) && index >= 0 ? index % Math.max(1, named.length) : 0]
}

// The codename of the Ubuntu release the pinned Playwright image is built on. Its fonts and libraries
// decide what the browsers measure, so it follows the hosted runners the workflows use: raise it with the
// next Ubuntu LTS once that release's hosted runners are generally available, together with the digest
// of `airness.browserImage`.
const BROWSER_IMAGE_UBUNTU: string = 'resolute'

/**
 * The pinned Playwright image whose browsers a verification run measures in.
 * @param version the `@playwright/test` version Airness pins.
 * @returns the image reference.
 */
export const playwrightImageOf = (version: string): string =>
  `mcr.microsoft.com/playwright:v${version}-${BROWSER_IMAGE_UBUNTU}`

/** Whether the harness's immutable image pin belongs to the Playwright that will connect to it. */
export const isPinnedBrowserImage = (version: string, image: string): boolean =>
  image.startsWith(`${playwrightImageOf(version)}@sha256:`) && /@sha256:[a-f\d]{64}$/u.test(image)

/** The engines a verification run measures in. Outside verification only the first runs. */
/** WebKit's name as Playwright gives it. */
export const WEBKIT: string = 'webkit'

export const BROWSER_ENGINES: readonly string[] = ['chromium', 'firefox', WEBKIT]

/** The passes the sweep runs, in order. */
export type SweepPass =
  | 'discovery'
  | 'resting'
  | 'interaction'
  | 'disclosures'
  | 'text-stress'
  | 'width-sweep'
  | 'dark-scheme'
  | 'dialog-reflow'
  | 'rendering'
  | 'scrolling'
  | 'touch'
  | 'short-viewport'
  | 'engine'

// What one unit of each pass's work may cost, in milliseconds. A unit is what the pass multiplies:
// a route for discovery, a page at one viewport for the passes that load pages, a control at one
// viewport for the interaction and disclosure passes, a width for the sweep, a page crossed top to bottom
// and back for the scrolling pass, whose every gesture waits for the document to rest and which then loads the page
// again for the reduced-motion check, about ten seconds of still baselines and watches. A disclosure visit costs in
// proportion to the controls on the page: a story with eight of them took four seconds and one with 192
// over a minute, so a fixed cost per page left the heavy ones short of both their item's limit and the
// part's budget. The rendering pass loads a page, samples it still and across two scroll steps and reads its
// layers at each; the touch pass taps up to twenty elements on a page, each waiting up to two seconds for an
// answer and loading the page again after one. The short-viewport pass counts a page's two loads, a unit for each
// control its keyboard walks reach, and at its first viewport six more for the wheel crossing. The dialog reflow pass loads a page afresh for each of its
// disclosures, a control at one viewport like the disclosure pass's, and for each one that opens a dialog sweeps the
// widths with it open and loads the page twice more to stress its text, so a control there costs several page loads.
const ALLOWANCES_MS: Readonly<Record<SweepPass, number>> = {
  discovery: 30_000,
  resting: 12_000,
  interaction: 5000,
  disclosures: 1000,
  'text-stress': 15_000,
  'width-sweep': 2000,
  'dark-scheme': 10_000,
  'dialog-reflow': 8000,
  rendering: 15_000,
  scrolling: 40_000,
  touch: 45_000,
  'short-viewport': 5000,
  engine: 15_000,
}

// What a pass costs before its first unit: starting the browser and loading its plan.
const PASS_OVERHEAD_MS: number = 60_000

/** The rule a pass that ran out of time reports. */
export const PASS_BUDGET_RULE: string = 'pass-budget'

/** The rule an item reports when its visit did not finish within the item's limit. */
export const ITEM_LIMIT_RULE: string = 'item-limit'

// An item may take this many times its pass's allowance, and never less than the floor: generous enough
// for a slow agent, while a page that hangs - an axe run that never returns - holds its part for a
// minute and a half rather than for the part's whole budget. The floor leaves a story both of its waits, half
// a minute for its page to load and half a minute to render, and the time to read what held it up, so a load
// that does not finish says so itself before the item is given up.
const ITEM_ALLOWANCE_FACTOR: number = 4
const ITEM_LIMIT_FLOOR_MS: number = 90_000

/**
 * The time one item of a pass may take before the part gives up on it and moves on.
 * @param pass the pass.
 * @param units how many units of work the item carries.
 * @returns the limit in milliseconds.
 */
export const itemLimitMs = (pass: SweepPass, units: number): number =>
  Math.max(ITEM_LIMIT_FLOOR_MS, ITEM_ALLOWANCE_FACTOR * ALLOWANCES_MS[pass] * Math.max(1, units))

/**
 * The time a pass may take, derived from the work it discovered.
 * @param pass the pass.
 * @param units how many units of work it has.
 * @returns its budget in milliseconds.
 */
const passBudgetMs = (pass: SweepPass, units: number): number =>
  PASS_OVERHEAD_MS + ALLOWANCES_MS[pass] * Math.max(0, units)

// Every sweep test loads its pages fresh and judges each one alone, so which worker runs it, and what runs beside it,
// cannot change a verdict; the project's own specs are held to one worker separately, because they may share database
// state. The parts of a pass share one queue, so the sweep takes about as long as its work divided by the workers, and
// a machine with more to give should give it: a worker for every processor beyond the two left to the application, its
// database and the rest of the machine, and for every two gibibytes of memory - a browser at work holds about one and a
// third - and never more than twenty-four. Fourteen workers in a virtual machine of fourteen processors, each four on a
// server of their own, finished a sweep in two thirds of the time seven took, with the machine still half idle, and a
// machine of thirty-two processors finished one in nine tenths of the time with twenty-eight workers as with sixteen.
// The cap stops short of what that machine allows, so its browser servers and the application keep processors of their
// own. The memory is what the machine has free when the run starts, not what it has installed: the application, its
// containers and the build share the machine with the sweep, and six workers counted from the fifteen gibibytes a
// laptop had installed, when the six it had free held three, left the kernel to end browsers mid-pass. A machine with
// too little free for two workers runs one, which is slower and finishes.
const MIN_SWEEP_WORKERS: number = 1
const MAX_SWEEP_WORKERS: number = 24
// Every call a test makes to its browser, and every screenshot it takes, passes through the browser server
// it connects to, and one server is one Node process on one processor: eight workers held a single server
// at a whole processor while the machine around it stood seventy percent idle. A run therefore starts a
// server for every four workers and spreads its workers across them.
const WORKERS_PER_SERVER: number = 4
const RESERVED_PROCESSORS: number = 2
const BYTES_PER_GIBIBYTE: number = 1_073_741_824
const GIBIBYTES_PER_WORKER: number = 2

const workersForProcessors = (processors: number): number => Math.max(0, processors - RESERVED_PROCESSORS)

const workersForMemory = (memoryBytes: number): number =>
  Math.floor(memoryBytes / (GIBIBYTES_PER_WORKER * BYTES_PER_GIBIBYTE))

/**
 * How many workers a browser run spreads the sweep over, and so how many parts each pass has.
 * @param processors the processors the machine offers.
 * @param memoryBytes the memory it can give the sweep.
 * @returns the workers, between one and twenty-four.
 */
export const sweepWorkersFor = (processors: number, memoryBytes: number): number => {
  const affordable: number = Math.min(workersForProcessors(processors), workersForMemory(memoryBytes))
  return Math.min(MAX_SWEEP_WORKERS, Math.max(MIN_SWEEP_WORKERS, affordable))
}

/** What a machine offers the sweep. */
export interface MachineCapacity {
  readonly processors: number
  /** The memory it can give: what is free on the machine the run starts on, all of it on the browsers' own. */
  readonly memoryBytes: number
}

/** What the machine the run starts on says about its memory. */
export interface MemoryReadings {
  /** The text of `/proc/meminfo`, or undefined where there is none to read. */
  readonly meminfo: string | undefined
  /** What the system calls free, which on Linux is what it could give without swapping. */
  readonly freeBytes: number
  /** What the process may still take, which a control group's limit lowers below what the machine has free. */
  readonly processBytes: number
}

const KIBIBYTE: number = 1024

/**
 * The memory the machine the run starts on can give the sweep: the `MemAvailable` Linux reports, which
 * counts the cache it would give back, or what the system calls free where it reports none, and no more
 * than a control group the run is held in allows.
 * @param readings what the machine says.
 * @returns the bytes.
 */
export const availableMemoryOf = (readings: MemoryReadings): number => {
  const kibibytes: string | undefined = /^MemAvailable:\s+(\d+)\s+kB$/mu.exec(readings.meminfo ?? '')?.[1]
  const machineBytes: number = kibibytes === undefined ? readings.freeBytes : Number(kibibytes) * KIBIBYTE
  return Math.min(machineBytes, readings.processBytes)
}

/**
 * How many browser servers a run starts for its workers.
 * @param workers the workers the sweep runs on.
 * @returns a server for every four workers, at least one.
 */
const browserServersFor = (workers: number): number => Math.max(1, Math.ceil(workers / WORKERS_PER_SERVER))

/** How many workers and browser servers a run gives the sweep, and the reason, which the run prints. */
export interface WorkerDecision {
  readonly workers: number
  readonly servers: number
  readonly reason: string
}

const gibibytes = (bytes: number): string => (bytes / BYTES_PER_GIBIBYTE).toFixed(1)

// What each count a machine allows comes from, as the printed reason names it.
const hostLimits = (host: MachineCapacity): readonly string[] => [
  `this machine's ${String(host.processors)} processors (${String(workersForProcessors(host.processors))})`,
  `the ${gibibytes(host.memoryBytes)} GiB of memory it has free (${String(workersForMemory(host.memoryBytes))})`,
]

const browserLimits = (browsers: MachineCapacity): readonly string[] => [
  `the browsers' machine's ${String(browsers.processors)} processors ` +
    `(${String(workersForProcessors(browsers.processors))})`,
  `its ${gibibytes(browsers.memoryBytes)} GiB (${String(workersForMemory(browsers.memoryBytes))})`,
]

// The heap of the suite's runner, of each worker it starts, and of the servers that inherit its options.
// Playwright Test keeps a record of every browser call a test makes until the test ends, and a part of a sweep
// pass is one test, so a worker's heap grows with the calls its part makes. The runner keeps a smaller record
// of each call for its reporters. A record holds about 2 KB, and 0.2 KB more for each frame of the stack the
// call came from, which the sweep keeps short by starting each item, control and stop on a stack of its own.
// A worker on an application of about 300 swept pages outgrew a heap of 4 GiB while its calls carried 50
// frames and a trace, and passed with 8 GiB. Node otherwise sizes a heap from the machine's memory, about
// 2 GiB on a machine of 15 GiB, and a machine with little memory free runs fewer parts, each larger. The
// ceiling takes no memory a process does not use, and it follows the options the build hands on, so it decides.
const SUITE_HEAP_MEBIBYTES: number = 8192

/** The `NODE_OPTIONS` the browser suite runs with, beside the clock's. */
export const SUITE_NODE_OPTIONS: string = `--no-deprecation --max-old-space-size=${String(SUITE_HEAP_MEBIBYTES)}`

/** The scheduling priority the suite's runner and workers take under verification, below the default of 0. */
export const SUITE_PRIORITY: number = 10

/** The variable carrying the workers a run decided on to the suite and each of its workers. */
export const SWEEP_WORKERS_ENVIRONMENT_VARIABLE: string = 'AIRNESS_SWEEP_WORKERS'

/** The `docker` arguments that report the processors and memory the browsers' machine has. */
export const dockerCapacityArguments: readonly string[] = ['info', '--format', '{{.NCPU}} {{.MemTotal}}']

/**
 * Read what `dockerCapacityArguments` reports.
 * @param output what `docker` wrote.
 * @returns the capacity, or undefined when the output is not two positive whole numbers.
 */
export const dockerCapacityOf = (output: string): MachineCapacity | undefined => {
  const [processors, memoryBytes]: readonly number[] = output.trim().split(/\s+/u).map(Number)
  return processors !== undefined && memoryBytes !== undefined && processors > 0 && memoryBytes > 0
    ? { processors, memoryBytes }
    : undefined
}

/**
 * The workers a run can give the sweep: the fewer of what the host affords, where the runner, the servers
 * and the test workers live, and what the browsers' machine affords. On Linux the two are one machine,
 * whose free memory the host's share already counts; Docker Desktop and Colima run the browsers in a
 * virtual machine smaller than the host, whose processors and memory bound the browsers.
 * @param host the machine the run starts on, with the memory it has free.
 * @param browsers the machine the browsers run on, when it is known.
 * @returns the workers, and the reason, which names what each machine allows.
 */
export const sweepWorkersAcross = (host: MachineCapacity, browsers: MachineCapacity | undefined): WorkerDecision => {
  const workers: number = Math.min(
    sweepWorkersFor(host.processors, host.memoryBytes),
    browsers === undefined ? MAX_SWEEP_WORKERS : sweepWorkersFor(browsers.processors, browsers.memoryBytes),
  )
  const servers: number = browserServersFor(workers)
  const limits: readonly string[] = [...hostLimits(host), ...(browsers === undefined ? [] : browserLimits(browsers))]
  return {
    workers,
    servers,
    reason:
      `sweep workers: ${String(workers)}, the fewest that ${limits.slice(0, -1).join(', ')} and ` +
      `${limits.at(-1) ?? ''} allow, at one worker for every processor beyond the first ` +
      `${String(RESERVED_PROCESSORS)} and every ${String(GIBIBYTES_PER_WORKER)} GiB, from ${String(MIN_SWEEP_WORKERS)} to ${String(MAX_SWEEP_WORKERS)}; ` +
      `browser servers: ${String(servers)}, one for every ${String(WORKERS_PER_SERVER)} workers`,
  }
}

/**
 * The workers a run decided on, as its environment carries them.
 * @param value the variable's value.
 * @returns the workers, or undefined when the value is not a worker count the sweep allows.
 */
export const declaredSweepWorkers = (value: string | undefined): number | undefined => {
  const workers: number = Number(value)
  return Number.isSafeInteger(workers) && workers >= MIN_SWEEP_WORKERS && workers <= MAX_SWEEP_WORKERS
    ? workers
    : undefined
}

/** One part of a sweep pass: its zero-based index among `count` parts. */
export interface Shard {
  readonly index: number
  readonly count: number
}

/** An item a shard visits, with its index in the whole pass. */
export interface ShardItem<Item> {
  readonly item: Item
  readonly index: number
}

/**
 * The time one part of a pass may take. The parts take the pass's items from one queue, so each does an
 * equal share of the work whatever items it happens to take.
 * @param pass the pass.
 * @param units how many units of work the whole pass has.
 * @param shard the part.
 * @returns its budget in milliseconds.
 */
export const partBudgetMs = (pass: SweepPass, units: number, shard: Shard): number =>
  passBudgetMs(pass, Math.ceil(units / shard.count))

// The pinned WebKit draws every page in software, so a heavy page holds a processor for seconds per frame,
// and as many such pages at once as the sweep has workers starve one another until one stops answering.
// Its engine pass runs in half as many parts, each with the budget of its larger share.
const SOFTWARE_DRAWN_ENGINE: string = WEBKIT
const SOFTWARE_DRAWN_SHARE: number = 2

/**
 * How many parts an engine's engine pass runs in.
 * @param engine the engine.
 * @param parts the parts every other pass runs in.
 * @returns the parts, at least one.
 */
export const enginePassParts = (engine: string, parts: number): number =>
  engine === SOFTWARE_DRAWN_ENGINE ? Math.max(1, Math.floor(parts / SOFTWARE_DRAWN_SHARE)) : parts

/** How much sooner than other processes the kernel ends a browser when memory runs out, from 0 to 1000. */
const BROWSER_OOM_SCORE_ADJUSTMENT: number = 500

/** Where the container sees the host's Playwright, mounted read-only. */
const CONTAINER_PLAYWRIGHT: string = '/airness/playwright-core'

/** What starting the pinned browser server needs to know. */
export interface PinnedBrowserServer {
  readonly image: string
  readonly name: string
  readonly port: number
  readonly owner: ContainerOwner
  /** The host's resolved `playwright-core` directory, which the container runs. */
  readonly playwrightCore: string
  /**
   * Whether the container shares the host's network. It then reaches the application's loopback
   * origins directly; otherwise every request a page makes travels through the client's tunnel, which
   * costs several times the load itself.
   */
  readonly isHostNetwork: boolean
  /**
   * A random path the server answers on. The port is free when it is chosen and taken by the container
   * a moment later, so another local process could take it first and pose as the browser server; it
   * cannot complete the handshake on a path it was never told.
   */
  readonly secret: string
}

// Headless Firefox in the image finds no native OpenGL and draws no WebGL at all, while Chromium and
// WebKit draw it in software, so the Firefox pass judged a page without its WebGL effects - which almost
// no Firefox visitor sees - and reported the error a WebGL library logs without a context. Given EGL by
// the environment and WebGL forced on in the autoconfig file Playwright's Firefox reads, it draws WebGL
// through the image's Mesa as the other engines do. The preference is written inside the container
// before the server starts, so no client has to send it: a server that accepted client preferences would
// accept a client's choice of executable as well.
const FIREFOX_WEBGL: string =
  'for config in /ms-playwright/firefox-*/firefox/playwright.cfg; do ' +
  String.raw`printf "\npref(\"webgl.force-enabled\", true);\n" >> "$config"; done; ` +
  'exec node "$0" run-server "$@"'

/** The variable telling the suite its pinned browsers reach the application only through the tunnel. */
export const BROWSER_TUNNEL_ENVIRONMENT_VARIABLE: string = 'AIRNESS_BROWSER_TUNNEL'

/**
 * The `docker` arguments that start the pinned browser server.
 *
 * The container runs the host's own `playwright-core` against the image's browsers, so nothing is
 * fetched at test time and the protocol on both ends is one version. It listens on loopback only: on the
 * host's own when the container shares the host network, or on a port published to it.
 * @param server the server to start.
 * @returns the arguments after `docker`.
 */
export const pinnedBrowserServerArguments = (server: PinnedBrowserServer): readonly string[] => [
  'run',
  '--detach',
  '--rm',
  '--init',
  '--ipc=host',
  // When the machine runs out of memory, the kernel ends a browser rather than the application under test,
  // its database or what else the machine runs: a lost browser fails one part, any other loss the whole run.
  `--oom-score-adj=${String(BROWSER_OOM_SCORE_ADJUSTMENT)}`,
  `--name=${server.name}`,
  ...ownerLabelArguments(server.owner),
  server.isHostNetwork ? '--network=host' : `--publish=127.0.0.1:${String(server.port)}:${String(server.port)}`,
  `--volume=${server.playwrightCore}:${CONTAINER_PLAYWRIGHT}:ro`,
  // The EGL path Firefox needs for software WebGL; see FIREFOX_WEBGL.
  '--env=MOZ_WEBGL_FORCE_EGL=1',
  '--workdir=/tmp',
  server.image,
  // The port and the path travel as arguments of the script rather than inside it, so nothing a run
  // chooses is ever read as shell.
  'sh',
  '-c',
  FIREFOX_WEBGL,
  `${CONTAINER_PLAYWRIGHT}/cli.js`,
  `--port=${String(server.port)}`,
  server.isHostNetwork ? '--host=127.0.0.1' : '--host=0.0.0.0',
  `--path=/${server.secret}`,
]

/**
 * The endpoint the suite connects to.
 * @param port the published port.
 * @param secret the path the server answers on.
 * @returns the WebSocket URL.
 */
export const pinnedBrowserEndpoint = (port: number, secret: string): string =>
  `ws://127.0.0.1:${String(port)}/${secret}`
