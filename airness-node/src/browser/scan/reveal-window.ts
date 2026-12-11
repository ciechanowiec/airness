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
): Promise<boolean> => {
  const closes: number = performance.now() + timing.windowMs
  for (;;) {
    const remainingMs: number = Math.max(1, Math.ceil(closes - performance.now()))
    const seen: boolean | undefined = await withinLimit(isPerceivableNow(remainingMs), timing.ceilingMs)
    if (seen === true) {
      return true
    }
    if (seen === undefined || performance.now() >= closes) {
      return false
    }
    await sleep(timing.intervalMs)
  }
}
