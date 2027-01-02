// The turns of the part a Playwright worker runs, bound to the run's output directory and the worker's process.
import path from 'node:path'
import { setTimeout as sleep } from 'node:timers/promises'
import type { BrowserContext, Page, TestInfo } from '@playwright/test'
import { SWEEP_DIRECTORY } from '#src/browser/sweep/sweep-visitors'
import { isRunning } from '#src/run/services-guard'
import type { Turns } from './sweep-turns.js'

/** How often a part that holds looks whether it may go on. */
const PAUSE_MS: number = 250

/** How long a page may take to leave what it shows. */
const LEAVE_MS: number = 3000

/**
 * Take a page off what it shows, so neither its requests nor its scripts run on.
 * @param page the page.
 */
export const leavePage = async (page: Page): Promise<void> => {
  try {
    await page.goto('about:blank', { timeout: LEAVE_MS })
  } catch {
    // A page whose script never yields cannot be left. The next load leaves it, or it is closed with its part.
  }
}

/**
 * Take every page of the part off what it shows, once a visit was given up. The visit runs on until a call it makes to
 * its page fails, which leaving the page brings about, so it does not run beside another part's second load. A part has
 * its browser connection to itself, so these are its own pages alone, whatever context a pass opened them in.
 * @param page a page of the part.
 */
export const leaveEveryPage = async (page: Page): Promise<void> => {
  const contexts: readonly BrowserContext[] = page.context().browser()?.contexts() ?? [page.context()]
  await Promise.all(
    contexts
      .flatMap((context: BrowserContext): readonly Page[] => context.pages())
      .map(async (each: Page): Promise<void> => {
        await leavePage(each)
      }),
  )
}

/**
 * Give the running test more time than its budget, for time it spent holding, on a second load or on passes
 * it runs beside its own work. A test that runs
 * without a timeout keeps none.
 * @param info the running test.
 * @param ms the time.
 */
export const extendTimeout = (info: TestInfo, ms: number): void => {
  if (info.timeout > 0) {
    info.setTimeout(info.timeout + ms)
  }
}

/**
 * The turns of the part the running test is. Every visitor's and engine's parts share one directory, since a second
 * load has to run beside none of them. Time spent waiting is added to the test's, as it waits.
 * @param info the running test.
 * @returns the turns.
 */
export const sweepTurns = (info: TestInfo): Turns => ({
  directory: path.join(info.project.outputDir, SWEEP_DIRECTORY, 'parts'),
  pid: process.pid,
  isAlive: isRunning,
  pause: async (): Promise<void> => {
    extendTimeout(info, PAUSE_MS)
    await sleep(PAUSE_MS)
  },
})
