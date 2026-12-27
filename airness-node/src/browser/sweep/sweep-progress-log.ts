// How the parts of a sweep pass record and report their progress. Each part writes a line to the
// engine's progress log per item it visits, sets aside or visits again, which is how the log, unlike any one part, knows the whole
// pass; and the lines that speak for the whole pass are printed once between the parts, by whichever
// claims them first, so the e2e gate can stream them into the run log while the suite runs.
import { appendFileSync, readFileSync } from 'node:fs'
import type { Shard, SweepPass } from '#src/browser/browser-run'
import {
  heartbeatSlot,
  type PassProgress,
  partFindingLines,
  passFinishLine,
  passProgressLine,
} from './sweep-progress.js'
import { isClaimedFirst, untakenCount } from './sweep-queue.js'

const MS_PER_SECOND: number = 1000

/** What a part of a pass needs to record and report its progress. */
export interface PassLog {
  readonly pass: SweepPass
  readonly shard: Shard
  readonly engine: string
  readonly progressFile: string
  readonly queue: string
  readonly claims: string
  readonly startedAt: number
}

/**
 * Record an item this part has visited, set aside or visited again. Seconds since the part started, because the runner's own clock
 * is the shifted one; the parts of every pass in one engine append to one log, a line at a time.
 * @param log the part.
 * @param item the item, with what became of it unless it was visited.
 */
export const recordProgress = (log: PassLog, item: string): void => {
  const seconds: string = ((performance.now() - log.startedAt) / MS_PER_SECOND).toFixed(1)
  const part: string = `${String(log.shard.index + 1)}/${String(log.shard.count)}`
  appendFileSync(log.progressFile, `${log.pass} part ${part} ${seconds}s ${item}\n`)
}

const doneCount = (log: PassLog): number => {
  const prefix: string = `${log.pass} part `
  return readFileSync(log.progressFile, 'utf8')
    .split('\n')
    .filter((line: string): boolean => line.startsWith(prefix)).length
}

/**
 * Whether this part ends the pass: the one part that finds every item visited, or set aside for a second visit.
 * @param log the part.
 * @param total how many items the pass has.
 * @returns true for that part, once.
 */
export const isPassEndedHere = (log: PassLog, total: number): boolean =>
  doneCount(log) >= total && isClaimedFirst(log.claims, 'finished')

/**
 * Print where the whole pass stands while it works, when this part is the first to reach the moment to say so,
 * about once a minute.
 * @param log the part.
 * @param total how many items the pass has.
 */
export const reportPass = (log: PassLog, total: number): void => {
  const done: number = doneCount(log)
  const slot: number = heartbeatSlot(performance.timeOrigin + performance.now())
  if (done >= total || !isClaimedFirst(log.claims, `beat-${String(slot)}`)) {
    return
  }
  const progress: PassProgress = {
    engine: log.engine,
    pass: log.pass,
    total,
    done,
    waiting: untakenCount(log.queue, total),
    elapsedMs: performance.now() - log.startedAt,
  }
  console.info(passProgressLine(progress))
}

/**
 * Print that the pass has ended, once its last item and every second visit is done.
 * @param log the part that ends it.
 * @param total how many items the pass had.
 */
export const reportPassEnd = (log: PassLog, total: number): void => {
  console.info(passFinishLine(log.engine, log.pass, total, performance.now() - log.startedAt))
}

/**
 * Print the findings a part ends with, as soon as it ends, rather than leave them to the suite's report.
 * @param log the part.
 * @param findings each finding, worded as the report words it.
 */
export const reportPartFindings = (log: PassLog, findings: readonly string[]): void => {
  for (const line of partFindingLines(log.engine, log.pass, log.shard, findings)) {
    console.info(line)
  }
}
