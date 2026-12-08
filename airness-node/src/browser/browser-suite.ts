import { execFile } from 'node:child_process'
import { createHash } from 'node:crypto'
// Runtime orchestration is exercised by the browser contracts; the gate's preconditions and the
// scope, clock, ownership, capacity and result policies are measured by their unit suites.
import { appendFileSync, copyFileSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { capacityLine, isProgressLine, workersLine } from '#src/browser/sweep/sweep-progress'
import { isScopeFailure, sweepScopeFor, withScopeFile } from '#src/change/change-scope'
import { SWEEP_SCOPE_ENVIRONMENT_VARIABLE, type SweepScope, scopeHeadline } from '#src/change/change-scope-policy'
import type { GateContext, GateResult } from '#src/gate-result'
import { harnessDirectory, type Member, resolveTool } from '#src/project'
import { streamApp } from '#src/run/app-process'
import { originEnvironment, type ServedOrigins } from './browser-origin.js'
import {
  BROWSER_ENDPOINT_ENVIRONMENT_VARIABLE,
  BROWSER_TUNNEL_ENVIRONMENT_VARIABLE,
  SUITE_NODE_OPTIONS,
  SWEEP_WORKERS_ENVIRONMENT_VARIABLE,
} from './browser-run.js'
import { VERIFICATION_ENVIRONMENT_VARIABLE } from './browser-server-policy.js'
import { judgeRun } from './browser-verdict.js'
import {
  type CapacityPeaks,
  type CapacitySample,
  capacityReport,
  containerMemoryOf,
  dockerStatsArguments,
  dockerTopArguments,
  machineMemoryOf,
  NO_PEAKS,
  type ServerUse,
  serverSecondsOf,
  watchCapacity,
} from './capacity-report.js'
import { clockedEnvironment } from './clock-environment.js'
import { isStartFailure, type PinnedBrowsers, startPinnedBrowsers } from './pinned-browsers.js'

/**
 * Run the complete or delta sweep and retain its scope evidence beside the gate result.
 * @param member the browser application.
 * @param context where the gate keeps its evidence.
 * @param origins the addresses this run serves on.
 * @returns the verdict.
 */
export const runBrowserSweep = async (
  member: Member,
  context: GateContext,
  origins: ServedOrigins,
): Promise<GateResult> => {
  if (process.env['AIRNESS_VERIFICATION_MODE'] === 'full') {
    return await runSuite(member, origins)
  }
  const scope: SweepScope | GateResult = sweepScopeFor(member)
  if (isScopeFailure(scope)) {
    return scope
  }
  return await withScopeFile(scope, async (file: string): Promise<GateResult> => {
    const outcome: GateResult = await runSuite(member, origins, file)
    const name: string = `scope-${createHash('sha256').update(member.path).digest('hex')}.json`
    if (context.evidenceDirectory !== undefined) {
      copyFileSync(file, path.join(context.evidenceDirectory, name))
    }
    return {
      ...outcome,
      summary: `${outcome.summary}; delta sweep: ${scopeHeadline(scope)}`,
      ...(context.evidenceDirectory !== undefined && { evidence: [name] }),
    }
  })
}

// A line of the suite's output, kept in the gate's report.
const logLine = (line: string): void => {
  const log: string | undefined = process.env['AIRNESS_GATE_LOG']
  if (log !== undefined) {
    appendFileSync(log, `${line}\n`)
  }
}

const CAPACITY_READING_MS: number = 15_000

const meminfo = (): string | undefined => {
  try {
    return readFileSync('/proc/meminfo', 'utf8')
  } catch {
    return undefined
  }
}

// What a `docker` command wrote, or nothing when it failed: the report only describes the run, and the
// run's verdict never depends on it.
const dockerOutput = async (root: string, commandArguments: readonly string[]): Promise<string> =>
  await new Promise<string>((resolve): void => {
    execFile('docker', [...commandArguments], { cwd: root }, (error: Error | null, stdout: string): void => {
      resolve(error === null ? stdout : '')
    })
  })

// One reading of the browser servers and, on Linux, of the machine.
const readCapacity = async (root: string, names: readonly string[]): Promise<CapacitySample> => {
  const [memory, ...tops]: readonly string[] = await Promise.all([
    dockerOutput(root, dockerStatsArguments(names)),
    ...names.map(async (name: string): Promise<string> => await dockerOutput(root, dockerTopArguments(name))),
  ])
  const held: Readonly<Record<string, number>> = containerMemoryOf(memory ?? '')
  return {
    atMs: performance.now(),
    servers: Object.fromEntries(
      names.map((name: string, index: number): readonly [string, ServerUse] => [
        name,
        { cpuSeconds: serverSecondsOf(tops[index] ?? ''), memoryBytes: held[name] ?? 0 },
      ]),
    ),
    machine: process.platform === 'linux' ? machineMemoryOf(meminfo()) : undefined,
  }
}

const untilNextReading = async (signal: AbortSignal): Promise<void> => {
  await new Promise<void>((resolve): void => {
    const timer: NodeJS.Timeout = setTimeout(resolve, CAPACITY_READING_MS)
    signal.addEventListener(
      'abort',
      (): void => {
        clearTimeout(timer)
        resolve()
      },
      { once: true },
    )
  })
}

const runSuite = async (member: Member, origins: ServedOrigins, scopeFile?: string): Promise<GateResult> => {
  const browsers: PinnedBrowsers | GateResult = await startPinnedBrowsers(member, origins.ports)
  if (isStartFailure(browsers)) {
    return browsers
  }
  const config: string = path.join(harnessDirectory(), 'dist', 'browser', 'playwright.js')
  const decision: string = workersLine(browsers.workers.reason)
  logLine(decision)
  console.info(decision)
  const watching: AbortController = new AbortController()
  const capacity: Promise<CapacityPeaks> = watchCapacity(
    NO_PEAKS,
    watching.signal,
    async (): Promise<CapacitySample> => await readCapacity(member.root, browsers.names),
    untilNextReading,
  )
  try {
    return judgeRun(
      await streamApp(member, [resolveTool('@playwright/test', 'playwright'), 'test', '--config', config], {
        cwd: member.root,
        onLine: (line: string): void => {
          logLine(line)
          if (isProgressLine(line)) {
            console.info(line)
          }
        },
        env: {
          NODE_ENV: 'production',
          [VERIFICATION_ENVIRONMENT_VARIABLE]: '1',
          NEXT_TELEMETRY_DISABLED: '1',
          ...clockedEnvironment(member, SUITE_NODE_OPTIONS),
          ...originEnvironment(member.settings, origins),
          [BROWSER_ENDPOINT_ENVIRONMENT_VARIABLE]: browsers.endpoints.join(' '),
          [SWEEP_WORKERS_ENVIRONMENT_VARIABLE]: String(browsers.workers.workers),
          [SWEEP_SCOPE_ENVIRONMENT_VARIABLE]: scopeFile,
          [BROWSER_TUNNEL_ENVIRONMENT_VARIABLE]: browsers.isTunnelled ? '1' : undefined,
        },
      }),
    )
  } finally {
    watching.abort()
    const report: string | undefined = capacityReport(await capacity, browsers.names)
    if (report !== undefined) {
      logLine(capacityLine(report))
      console.info(capacityLine(report))
    }
    browsers.stop()
  }
}
