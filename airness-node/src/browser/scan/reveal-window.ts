// How long a control has to become perceivable, kept apart from how long one look at it takes.
//
// The reveal window bounds the page: a control that is still hidden when it closes fails. A look waits for the
// browser's next rendered frame, though, and a host busy with other browsers can hold that frame back past the
// whole window while an animated page shows the control in plain view. Counting such a look as the control never
// showing reports the host's load as the page's defect. A look begun inside the window is therefore always let
// finish, up to a ceiling of its own, and only what it saw decides.
import { setTimeout as sleep } from 'node:timers/promises'
import { withinLimit } from '#src/deadline'

/** How long a control may take to become perceivable, in milliseconds. */
export const REVEAL_WINDOW_MS: number = 1500

/**
 * How long one look may take, in milliseconds. A page that renders no frame for this long is broken rather than
 * slow, so a look that outlasts it counts as the control not showing.
 */
const LOOK_CEILING_MS: number = 15_000

/** The pause between two looks, in milliseconds. */
const LOOK_INTERVAL_MS: number = 100

/** The bounds of a reveal, which a test shortens. */
export interface RevealTiming {
  /** How long the page has to show the control. */
  readonly windowMs: number
  /** How long one look may take. */
  readonly ceilingMs: number
  /** The pause between two looks. */
  readonly intervalMs: number
}

const DEFAULT_TIMING: RevealTiming = {
  windowMs: REVEAL_WINDOW_MS,
  ceilingMs: LOOK_CEILING_MS,
  intervalMs: LOOK_INTERVAL_MS,
}

/** The reason that stands when no look answered before the reveal window closed. */
const NOT_LOOKED_AT: string = 'the page rendered no frame in which to look at it'

/** What one look found: why the control is not perceivable, or undefined when it is. */
interface Answer {
  readonly reason: string | undefined
}

const answerOf = async (look: Promise<string | undefined>): Promise<Answer> => ({ reason: await look })

/**
 * Look at a control until it shows or the reveal window closes, keeping why the last look did not find it.
 * @param look one look, given what remains of the window, at least one millisecond, as the time it may spend
 * finding the control; it resolves why the control is not perceivable, or undefined when it is, and fails when the
 * control cannot be read.
 * @param timing the bounds of the reveal.
 * @returns undefined once a look finds the control perceivable; otherwise why the last look that answered did
 * not, or that the page rendered no frame to look in when none answered. A look's failure is passed on.
 */
export const hiddenWithin = async (
  look: (remainingMs: number) => Promise<string | undefined>,
  timing: RevealTiming = DEFAULT_TIMING,
): Promise<string | undefined> => {
  const closes: number = performance.now() + timing.windowMs
  const lookAgain = async (previous: string): Promise<string | undefined> => {
    const remainingMs: number = Math.max(1, Math.ceil(closes - performance.now()))
    const answer: Answer | undefined = await withinLimit(answerOf(look(remainingMs)), timing.ceilingMs)
    if (answer === undefined) {
      return previous
    }
    if (answer.reason === undefined || performance.now() >= closes) {
      return answer.reason
    }
    await sleep(timing.intervalMs)
    return await lookAgain(answer.reason)
  }
  return await lookAgain(NOT_LOOKED_AT)
}

/**
 * Look at a control until it shows or the reveal window closes.
 * @param isPerceivableNow one look, given what remains of the window, at least one millisecond, as the time it
 * may spend finding the control; it resolves whether the control is perceivable and fails when it cannot be read.
 * @param timing the bounds of the reveal.
 * @returns true once a look finds the control perceivable; false when the window closes first or a look outlasts
 * its ceiling. A look's failure is passed on.
 */
export const isRevealedWithin = async (
  isPerceivableNow: (remainingMs: number) => Promise<boolean>,
  timing: RevealTiming = DEFAULT_TIMING,
): Promise<boolean> =>
  (await hiddenWithin(
    async (remainingMs: number): Promise<string | undefined> =>
      (await isPerceivableNow(remainingMs)) ? undefined : 'hidden',
    timing,
  )) === undefined
