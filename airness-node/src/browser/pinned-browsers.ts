// The pinned browsers a verification run measures in, and the application clock it runs at.
//
// The browsers run in the Playwright image of the version the project resolves, started here before the
// suite and removed after it. The image is never pulled during verification: a run that fetched it
// would depend on the network and on what the registry serves that day, so a missing image is a failure
// that names the command to fetch it beforehand.
import { randomBytes } from 'node:crypto'
import { readFileSync, realpathSync } from 'node:fs'
import { createRequire } from 'node:module'
import { createConnection, type Socket } from 'node:net'
import { availableParallelism, freemem, totalmem } from 'node:os'
import path from 'node:path'
import { type RunResult, run } from '#src/exec'
import { failed, type GateResult, passed } from '#src/gate-result'
import { asText, readKey } from '#src/json-shapes'
import { STOP_SIGNALS } from '#src/process-tree'
import { type Member as Context, harnessDirectory, readJson } from '#src/project'
import { freePorts } from './browser-origin.js'
import {
  availableMemoryOf,
  BROWSER_ENDPOINT_ENVIRONMENT_VARIABLE,
  BROWSER_TUNNEL_ENVIRONMENT_VARIABLE,
  dockerCapacityArguments,
  dockerCapacityOf,
  isPinnedBrowserImage,
  type MachineCapacity,
  pinnedBrowserEndpoint,
  pinnedBrowserServerArguments,
  sweepWorkersAcross,
  type WorkerDecision,
} from './browser-run.js'
import { claimOwnership, isOwnershipFailure, type OwnershipFailure, type RunOwner } from './run-ownership.js'

const START_TIMEOUT_MS: number = 60_000

const SECRET_BYTES: number = 16

// Long enough for the server to start on a machine whose host network works, short enough that a machine
// whose does not falls back to the tunnel without delaying the run much.
const HOST_NETWORK_PROBE_MS: number = 20_000

const POLL_MS: number = 250

const MILLISECONDS_PER_SECOND: number = 1000

/** The browsers a run connects to, and how to remove them afterwards. */
export interface PinnedBrowsers {
  /** The pinned image the servers run. */
  readonly image: string
  /** One endpoint for each browser server, which the workers share among them. */
  readonly endpoints: readonly string[]
  /** The containers of the servers, in the order of their endpoints. */
  readonly names: readonly string[]
  readonly stop: () => void
  /** Whether pages reach the application only through the client's tunnel. */
  readonly isTunnelled: boolean
  /** The workers the sweep may use, given both the host and the machine the browsers run on, and why. */
  readonly workers: WorkerDecision
}

/**
 * The variables that have a browser suite drive the pinned browsers.
 * @param browsers the browsers.
 * @returns the variables, one undefined where the run must not inherit it.
 */
export const pinnedBrowsersEnvironment = (browsers: PinnedBrowsers): Readonly<Record<string, string | undefined>> => ({
  [BROWSER_ENDPOINT_ENVIRONMENT_VARIABLE]: browsers.endpoints.join(' '),
  [BROWSER_TUNNEL_ENVIRONMENT_VARIABLE]: browsers.isTunnelled ? '1' : undefined,
})

const isListening = async (port: number): Promise<boolean> =>
  await new Promise<boolean>((resolve): void => {
    const socket: Socket = createConnection({ host: '127.0.0.1', port })
    socket.once('connect', (): void => {
      socket.destroy()
      resolve(true)
    })
    socket.once('error', (): void => {
      resolve(false)
    })
  })

const isListeningBy = async (port: number, deadline: number): Promise<boolean> => {
  if (await isListening(port)) {
    return true
  }
  if (performance.now() > deadline) {
    return false
  }
  await new Promise<void>((resolve): void => {
    setTimeout(resolve, POLL_MS)
  })
  return await isListeningBy(port, deadline)
}

interface ResolvedPlaywright {
  readonly directory: string
  readonly version: string
}

// The `playwright-core` the project's own `@playwright/test` loads, which is the version the image must
// carry browsers for.
const resolvePlaywrightCore = (context: Context): ResolvedPlaywright | undefined => {
  try {
    const fromProject: NodeJS.Require = createRequire(path.join(context.root, 'package.json'))
    const testManifest: string = fromProject.resolve('@playwright/test/package.json')
    const fromTest: NodeJS.Require = createRequire(testManifest)
    const playwrightManifest: string = fromTest.resolve('playwright/package.json')
    const coreManifest: string = createRequire(playwrightManifest).resolve('playwright-core/package.json')
    const manifest: unknown = createRequire(coreManifest)(coreManifest)
    const version: unknown =
      typeof manifest === 'object' && manifest !== null ? Reflect.get(manifest, 'version') : undefined
    return typeof version === 'string' ? { directory: realpathSync(path.dirname(coreManifest)), version } : undefined
  } catch {
    return undefined
  }
}

// This run, recorded on the server it starts, once what runs that are gone left has been removed.
const ownerAfterRemovingOrphans = (context: Context): RunOwner | GateResult => {
  const claim: RunOwner | OwnershipFailure = claimOwnership(context.root)
  return isOwnershipFailure(claim) ? failed(claim.problem, claim.details) : claim
}

const meminfo = (): string | undefined => {
  try {
    return readFileSync('/proc/meminfo', 'utf8')
  } catch {
    return undefined
  }
}

// What the host has free as the run starts. Linux says what it could give without swapping, and Node what a
// control group leaves the process. macOS calls free only the pages it has no use for, leaving out the
// cache it gives back on demand, so there the host counts what it has installed, and the virtual machine
// the browsers run in, which Docker measures, bounds the sweep.
const hostCapacity = (): MachineCapacity => ({
  processors: availableParallelism(),
  memoryBytes:
    process.platform === 'linux'
      ? availableMemoryOf({ meminfo: meminfo(), freeBytes: freemem(), processBytes: process.availableMemory() })
      : totalmem(),
})

// The machine Docker runs the browsers in, which Docker Desktop and Colima keep smaller than the host; on
// Linux it is the host itself. Unknown when Docker cannot say, and the host then decides alone.
const browserMachineCapacity = (context: Context): MachineCapacity | undefined => {
  const reported: RunResult = run('docker', [...dockerCapacityArguments], {
    cwd: context.root,
  })
  return reported.code === 0 ? dockerCapacityOf(reported.stdout) : undefined
}

const readyImage = (context: Context, version: string): GateResult | { readonly image: string } => {
  const manifest: unknown = readJson(path.join(harnessDirectory(), 'package.json'))
  const image: string = asText(readKey(readKey(manifest, 'airness'), 'browserImage'))
  if (!isPinnedBrowserImage(version, image)) {
    return failed('the harness browser image pin does not match the installed Playwright', [
      'install the @airness/node and @playwright/test versions the Maven parent requires',
    ])
  }
  const inspected: RunResult = run('docker', ['image', 'inspect', '--format={{.Id}}', image], { cwd: context.root })
  if (inspected.code !== 0) {
    return failed(`the pinned browser image ${image} is not available locally`, [
      `run \`docker pull ${image}\` before verification; the run never fetches it`,
      ...(inspected.output.length > 0 ? [inspected.output] : []),
    ])
  }
  return { image }
}

interface ReadyBrowsers {
  readonly image: string
  readonly playwright: ResolvedPlaywright
}

// The project's own Playwright and the pinned image that carries its browsers, or why either is missing.
const readyBrowsers = (context: Context): GateResult | ReadyBrowsers => {
  const playwright: ResolvedPlaywright | undefined = resolvePlaywrightCore(context)
  if (playwright === undefined) {
    return failed("playwright-core could not be resolved through the project's @playwright/test", [
      "install the project dependencies; the pinned browsers run the project's own Playwright",
    ])
  }
  const ready: GateResult | { readonly image: string } = readyImage(context, playwright.version)
  return 'image' in ready ? { image: ready.image, playwright } : ready
}

/**
 * Whether the pinned browsers could start, asked early in the build so that a missing image fails it before the
 * slower phases run rather than when the end-to-end suite starts.
 * @param context the member under test.
 * @returns a pass naming the image, or the failure the end-to-end suite would report.
 */
export const pinnedBrowsersReady = (context: Context): GateResult => {
  const ready: GateResult | ReadyBrowsers = readyBrowsers(context)
  return 'image' in ready ? passed(`the pinned browser image ${ready.image} is available locally`) : ready
}

/**
 * Start the pinned browser servers for one end-to-end run, as many as its workers need.
 * @param context the member under test.
 * @param avoid the ports this run already chose for its own servers.
 * @returns the endpoints and their stop, or the failure that prevented starting them.
 */
export const startPinnedBrowsers = async (
  context: Context,
  avoid: readonly number[] = [],
): Promise<PinnedBrowsers | GateResult> => {
  const ready: GateResult | ReadyBrowsers = readyBrowsers(context)
  if (!('image' in ready)) {
    return ready
  }
  const { image, playwright } = ready
  const owner: RunOwner | GateResult = ownerAfterRemovingOrphans(context)
  if (!('pid' in owner)) {
    return owner
  }
  const workers: WorkerDecision = sweepWorkersAcross(hostCapacity(), browserMachineCapacity(context))
  const [firstPort = 0, ...otherPorts]: readonly number[] = await freePorts(workers.servers, avoid)
  const plan = (port: number, isHostNetwork: boolean): ServerPlan => ({
    image,
    playwrightCore: playwright.directory,
    isHostNetwork,
    owner,
    port,
  })
  const first: FirstServer | GateResult = await startFirstServer(context, plan, firstPort)
  if (!('server' in first)) {
    return first
  }
  const others: readonly (StartedServer | GateResult)[] = await Promise.all(
    otherPorts.map(
      async (port: number): Promise<StartedServer | GateResult> =>
        await startServer(context, plan(port, first.isHostNetwork), START_TIMEOUT_MS),
    ),
  )
  const pool: PinnedBrowsers = poolOf(
    image,
    [
      first.server,
      ...others.filter((other: StartedServer | GateResult): other is StartedServer => 'endpoint' in other),
    ],
    first.isHostNetwork,
    workers,
  )
  const failure: GateResult | undefined = others.find(isServerFailure)
  if (failure !== undefined) {
    pool.stop()
    return failure
  }
  return pool
}

/** The first server of a run, and whether it shares the host's network, which the others then do as well. */
interface FirstServer {
  readonly server: StartedServer
  readonly isHostNetwork: boolean
}

// A Linux Docker engine shares the host's network, so the container reaches the application without a
// tunnel. Docker Desktop's VM does not share the host's loopback, which shows as a server the host
// cannot reach on its own loopback, and the run then publishes a port and tunnels instead.
const startFirstServer = async (
  context: Context,
  plan: (port: number, isHostNetwork: boolean) => ServerPlan,
  port: number,
): Promise<FirstServer | GateResult> => {
  if (process.platform === 'linux') {
    const shared: StartedServer | GateResult = await startServer(context, plan(port, true), HOST_NETWORK_PROBE_MS)
    if ('endpoint' in shared) {
      return { server: shared, isHostNetwork: true }
    }
  }
  const published: StartedServer | GateResult = await startServer(context, plan(port, false), START_TIMEOUT_MS)
  return 'endpoint' in published ? { server: published, isHostNetwork: false } : published
}

const poolOf = (
  image: string,
  servers: readonly StartedServer[],
  isHostNetwork: boolean,
  workers: WorkerDecision,
): PinnedBrowsers => ({
  image,
  endpoints: servers.map((server: StartedServer): string => server.endpoint),
  names: servers.map((server: StartedServer): string => server.name),
  stop: (): void => {
    for (const server of servers) {
      server.stop()
    }
  },
  isTunnelled: !isHostNetwork,
  workers,
})

interface ServerPlan {
  readonly image: string
  readonly playwrightCore: string
  readonly isHostNetwork: boolean
  readonly owner: RunOwner
  /** The free port this run chose for the server, apart from every port of its own. */
  readonly port: number
}

/** One browser server of a run. */
interface StartedServer {
  readonly endpoint: string
  readonly name: string
  readonly stop: () => void
}

const isServerFailure = (started: StartedServer | GateResult): started is GateResult => !('endpoint' in started)

const startServer = async (
  context: Context,
  plan: ServerPlan,
  timeoutMs: number,
): Promise<StartedServer | GateResult> => {
  const { port } = plan
  const name: string = `airness-browsers-${String(port)}`
  const secret: string = randomBytes(SECRET_BYTES).toString('hex')
  const started: RunResult = run('docker', pinnedBrowserServerArguments({ ...plan, name, secret }), {
    cwd: context.root,
  })
  if (started.code !== 0) {
    return failed('the pinned browser server did not start', [started.output])
  }
  const hooks: readonly {
    readonly signal: NodeJS.Signals
    readonly handle: () => void
  }[] = STOP_SIGNALS.map((signal: NodeJS.Signals) => ({
    signal,
    handle: (): void => {
      stop()
      process.kill(process.pid, signal)
    },
  }))
  const stop = (): void => {
    for (const hook of hooks) {
      process.removeListener(hook.signal, hook.handle)
    }
    run('docker', ['rm', '--force', name], { cwd: context.root })
  }
  for (const hook of hooks) {
    process.once(hook.signal, hook.handle)
  }
  if (!(await isListeningBy(port, performance.now() + timeoutMs))) {
    const logs: RunResult = run('docker', ['logs', name], {
      cwd: context.root,
    })
    stop()
    return failed(`the pinned browser server did not listen within ${String(timeoutMs / MILLISECONDS_PER_SECOND)}s`, [
      logs.output,
    ])
  }
  return { endpoint: pinnedBrowserEndpoint(port, secret), name, stop }
}

/** Whether a start answered a failure rather than browsers. */
export const isStartFailure = (started: PinnedBrowsers | GateResult): started is GateResult => !('endpoints' in started)
