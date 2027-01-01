// The lines a specification of a stack layer asks the run log to show. Everything else a specification prints stays in
// the gate's report, which a reader of a build that passed seldom opens.

/** The prefix of such a line. */
const RUN_LOG_MARKER: string = '[airness-e2e]'

/**
 * Mark a line, so the run log shows it as soon as the specification prints it.
 * @param text the line.
 * @returns the line to print.
 */
export const runLogLine = (text: string): string => `${RUN_LOG_MARKER} ${text}`

/**
 * Whether a line of the browser suite's output is marked for the run log.
 * @param line one line the suite wrote.
 * @returns true for a line `runLogLine` made.
 */
export const isRunLogLine = (line: string): boolean => line.includes(RUN_LOG_MARKER)
