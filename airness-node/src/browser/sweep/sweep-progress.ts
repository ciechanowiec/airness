// What a running browser suite says about its progress, and which of its lines the run log shows live.
//
// A full sweep keeps one gate busy for hours, and a gate's report arrives only when it ends. On CI that
// left a log that stopped mid-run with no sign of whether the sweep was moving, and when an agent died
// it gave no clue how far the sweep had got. The suite's own result lines, and the lines each pass of
// the sweep prints as it starts, works and finishes, are what the run log streams as they are written.
// Everything else the suite prints, server logs included, stays in the gate's report.
import type { Shard, SweepPass } from '#src/browser/browser-run'
import { isRunLogLine } from '#src/browser/run-log'

/** The prefix of every line the sweep prints about its own progress. */
const SWEEP_PROGRESS_MARKER: string = '[airness-sweep]'

/** How often a working part of the sweep says how far it has got. */
const HEARTBEAT_MS: number = 60_000

const MS_PER_SECOND: number = 1000
const SECONDS_PER_MINUTE: number = 60
const SECONDS_WIDTH: number = 2

// Playwright's list reporter: a result line per test, and the line that opens the run.
const TEST_RESULT: RegExp = /^\s*(?:[-x×✓✘]|ok)\s+\d+\s+\[/u
const RUN_OPENING: RegExp = /^\s*Running \d+ tests? using \d+ workers?/u

/**
 * Whether a line of the browser suite's output belongs in the live run log.
 * @param line one line the suite wrote.
 * @returns true for a test's result, the opening of the run, the sweep's own progress, and a line a layer marked.
 */
export const isProgressLine = (line: string): boolean =>
  line.includes(SWEEP_PROGRESS_MARKER) || TEST_RESULT.test(line) || RUN_OPENING.test(line) || isRunLogLine(line)

// The passes in the order a Chromium run takes them; Firefox and WebKit run the engine pass alone.
const CHROMIUM_PASSES: readonly SweepPass[] = [
  'discovery',
  'resting',
  'interaction',
  'disclosures',
  'text-stress',
  'width-sweep',
  'dark-scheme',
  'dialog-reflow',
  'rendering',
  'scrolling',
  'touch',
  'short-viewport',
]

const PERCENT: number = 100

/** Where a sweep pass stands, counted across all its parallel parts. */
export interface PassProgress {
  readonly engine: string
  readonly pass: SweepPass
  readonly total: number
  /** Items any part has finished. */
  readonly done: number
  /** Items no part has taken yet. */
  readonly waiting: number
  readonly elapsedMs: number
}

/**
 * The line a run prints before the suite starts, saying how many workers the sweep runs on and why.
 * @param reason the decision, as the run worded it.
 * @returns the line.
 */
export const workersLine = (reason: string): string => `${SWEEP_PROGRESS_MARKER} ${reason}`

/**
 * The line a run prints after the suite ends, saying what the machine gave the sweep.
 * @param report the readings, as the run worded them.
 * @returns the line.
 */
export const capacityLine = (report: string): string => `${SWEEP_PROGRESS_MARKER} ${report}`

/**
 * A line the sweep tells the reader of the run log while there is still time to act on it.
 * @param text what it says.
 * @returns the line.
 */
export const noticeLine = (text: string): string => `${SWEEP_PROGRESS_MARKER} ${text}`

/**
 * A stretch of time as the run log words it.
 * @param ms the time in milliseconds.
 * @returns whole seconds, or minutes and seconds.
 */
export const duration = (ms: number): string => {
  const seconds: number = Math.floor(ms / MS_PER_SECOND)
  const minutes: number = Math.floor(seconds / SECONDS_PER_MINUTE)
  return minutes === 0
    ? `${String(seconds)}s`
    : `${String(minutes)}m ${String(seconds % SECONDS_PER_MINUTE).padStart(SECONDS_WIDTH, '0')}s`
}

// Which of an engine's passes this is, so a reader knows how much of the engine's work is behind it.
const headingOf = (engine: string, pass: SweepPass): string => {
  const index: number = CHROMIUM_PASSES.indexOf(pass)
  const position: string =
    index === -1 ? 'pass 1 of 1' : `pass ${String(index + 1)} of ${String(CHROMIUM_PASSES.length)}`
  return `${SWEEP_PROGRESS_MARKER} ${engine} ${pass} (${position})`
}

/**
 * The line a pass prints when it starts.
 * @param engine the browser engine.
 * @param pass the pass.
 * @param total how many items the pass has.
 * @param parts how many parts share them.
 * @returns the line.
 */
export const passStartLine = (engine: string, pass: SweepPass, total: number, parts: number): string =>
  `${headingOf(engine, pass)}: started, ${String(total)} items across ${String(parts)} parallel parts`

/**
 * The line a pass prints while it works: what is done, what is under way, what waits, and how long the
 * rest should take at the pace so far.
 * @param progress where the pass stands.
 * @returns the line.
 */
export const passProgressLine = (progress: PassProgress): string => {
  const { done, total, waiting, elapsedMs }: PassProgress = progress
  const working: number = Math.max(0, total - waiting - done)
  const share: number = total === 0 ? PERCENT : Math.floor((done / total) * PERCENT)
  const left: string =
    done === 0 ? 'estimating what is left' : `about ${duration((elapsedMs / done) * (total - done))} left`
  return (
    `${headingOf(progress.engine, progress.pass)}: ${String(done)}/${String(total)} done (${String(share)}%), ` +
    `${String(working)} in progress, ${String(waiting)} waiting · ${duration(elapsedMs)} elapsed, ${left}`
  )
}

/**
 * The line a pass prints when its last item and every second visit is done.
 * @param engine the browser engine.
 * @param pass the pass.
 * @param total how many items it had.
 * @param elapsedMs how long it took.
 * @returns the line.
 */
export const passFinishLine = (engine: string, pass: SweepPass, total: number, elapsedMs: number): string =>
  `${headingOf(engine, pass)}: finished ${String(total)} items in ${duration(elapsedMs)}`

/**
 * The line a pass prints before it loads again what it set aside, while the rest of the sweep holds.
 * @param engine the browser engine.
 * @param pass the pass.
 * @param labels the items, as the pass names them.
 * @returns the line.
 */
export const loadedAgainLine = (engine: string, pass: SweepPass, labels: readonly string[]): string =>
  `${headingOf(engine, pass)}: loading again, with the rest of the sweep holding, ${String(labels.length)} ` +
  `${labels.length === 1 ? 'item' : 'items'} whose story did not finish: ${labels.join(', ')}`

/**
 * The lines a part prints when it ends with findings, so a reader learns what fails as soon as the part
 * is done rather than when the whole suite reports: a heading, then each finding as the report words it.
 * @param engine the browser engine.
 * @param pass the pass.
 * @param shard the part.
 * @param findings each finding, worded as the suite's report words it.
 * @returns the lines; none for a part without findings.
 */
export const partFindingLines = (
  engine: string,
  pass: SweepPass,
  shard: Shard,
  findings: readonly string[],
): readonly string[] =>
  findings.length === 0
    ? []
    : [
        `${headingOf(engine, pass)} part ${String(shard.index + 1)} of ${String(shard.count)}: ` +
          `${String(findings.length)} ${findings.length === 1 ? 'finding' : 'findings'}`,
        ...findings.map((finding: string): string => `${SWEEP_PROGRESS_MARKER}   ${finding}`),
      ]

// A failed part names its findings once, in its own failure, and no more of them than a reader takes in
// there: every one is printed as the part ends and kept in the sweep's report.json.
const LISTED_FINDINGS: number = 30
const FINDING_LENGTH: number = 500
const ELLIPSIS: string = '...'

const listed = (finding: string): string =>
  finding.length > FINDING_LENGTH ? `${finding.slice(0, FINDING_LENGTH - ELLIPSIS.length)}${ELLIPSIS}` : finding

/**
 * The message a part with findings fails with: how many it found, then the first of them, each cut to a
 * length a reader takes in, rather than a comparison that prints every finding at whatever length it has.
 * @param pass the pass.
 * @param shard the part.
 * @param findings each finding, worded as the suite's report words it.
 * @returns the message.
 */
export const partFailureMessage = (pass: SweepPass, shard: Shard, findings: readonly string[]): string => {
  const rest: number = findings.length - LISTED_FINDINGS
  return [
    `${pass} pass findings in part ${String(shard.index + 1)} of ${String(shard.count)}: ` +
      `${String(findings.length)} ${findings.length === 1 ? 'finding' : 'findings'}`,
    ...findings.slice(0, LISTED_FINDINGS).map((finding: string): string => `  ${listed(finding)}`),
    ...(rest > 0 ? [`  and ${String(rest)} more, printed as the part ended and kept in the sweep's report.json`] : []),
  ].join('\n')
}

/**
 * The interval a moment falls in, which the parts of a pass compete to report once.
 * @param epochMs the moment, by the real clock.
 * @returns the interval's number.
 */
export const heartbeatSlot = (epochMs: number): number => Math.floor(epochMs / HEARTBEAT_MS)
