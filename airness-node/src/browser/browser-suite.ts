import { createHash } from 'node:crypto'
// Runtime orchestration is exercised by the browser contracts; the gate's preconditions and the
// scope, clock, ownership and result policies are measured by their unit suites.
import { appendFileSync, copyFileSync } from 'node:fs'
import path from 'node:path'
import { isProgressLine, workersLine } from '#src/browser/sweep/sweep-progress'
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

const runSuite = async (member: Member, origins: ServedOrigins, scopeFile?: string): Promise<GateResult> => {
  const browsers: PinnedBrowsers | GateResult = await startPinnedBrowsers(member, origins.ports)
  if (isStartFailure(browsers)) {
    return browsers
  }
  const config: string = path.join(harnessDirectory(), 'dist', 'browser', 'playwright.js')
  const decision: string = workersLine(browsers.workers.reason)
  logLine(decision)
  console.info(decision)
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
          [BROWSER_ENDPOINT_ENVIRONMENT_VARIABLE]: browsers.endpoint,
          [SWEEP_WORKERS_ENVIRONMENT_VARIABLE]: String(browsers.workers.workers),
          [SWEEP_SCOPE_ENVIRONMENT_VARIABLE]: scopeFile,
          [BROWSER_TUNNEL_ENVIRONMENT_VARIABLE]: browsers.isTunnelled ? '1' : undefined,
        },
      }),
    )
  } finally {
    browsers.stop()
  }
}
