// How a keyboard walk through a page ends, and what a walk that did not cross the page leaves unjudged (rule
// `keyboard-walk`). The walk judges each element Tab reaches and then, of what it did not reach, what only a pointer can
// operate, so one that stopped on the way is silent about everything beyond. That silence is no pass: a reader with the
// keyboard is stopped there too, which WCAG 2.1.2 calls a keyboard trap, so the page fails for it.

/** The rule a page breaks whose keyboard walk does not cross it. */
export const KEYBOARD_WALK_RULE: string = 'keyboard-walk'

// The stops a walk takes beyond the controls discovery counted, which leaves out scrollable regions, frames and what a
// page loads as a reader moves on. A page that offers new controls for as long as focus moves on, as a list that loads
// more whenever its end is reached, never lets a reader past it.
const UNCOUNTED_STOPS: number = 1000

/**
 * The most stops one walk of a page takes.
 * @param controls how many controls discovery counted on the page.
 * @returns the limit.
 */
export const walkLimit = (controls: number): number => controls + UNCOUNTED_STOPS

/** How a walk ended. */
export type WalkEnd =
  /** Focus left the page past its last stop, or came back to the first one. */
  | { readonly kind: 'crossed' }
  /** Focus came back to a stop on the way, or stayed inside one however often the key was pressed. */
  | { readonly kind: 'returned' | 'held'; readonly at: string }
  /** The walk took the most stops it may. */
  | { readonly kind: 'limit'; readonly stops: number }

const CAUSES: Readonly<Record<'returned' | 'held', (at: string) => string>> = {
  returned: (at: string): string => `focus comes back to ${at}, a stop on the way, and never leaves the page`,
  held: (at: string): string => `focus stays inside ${at} and never leaves it`,
}

const causeOf = (end: Exclude<WalkEnd, { readonly kind: 'crossed' }>): string =>
  end.kind === 'limit'
    ? `the page still offers new stops after ${String(end.stops)}, the most one walk of it takes`
    : CAUSES[end.kind](end.at)

/**
 * What is wrong with a page whose walk ended before it crossed the page.
 * @param end how the walk ended.
 * @returns the message, or undefined for a walk that crossed the page.
 */
export const walkGap = (end: WalkEnd): string | undefined =>
  end.kind === 'crossed'
    ? undefined
    : `Tab does not cross the page: ${causeOf(end)}. So pointer-only is not judged on the page, nor focus-visible, ` +
      'focus-contrast, focus-obscured and focus-order past that stop; let Tab move on from every control'

// A date, time or similar field takes a Tab press for each of its parts while focus stays on the one element, so
// a press that leaves focus where the stop before left it moves within that control rather than coming back to
// it. The walk presses on without judging the control again, because judging takes focus off it and the next press
// would enter it at its first part once more. Judged once, the field is entered twice, so the fullest one, a date and
// time down to the millisecond in a locale of twelve hours, keeps focus for nine presses, and a player has a few parts
// more. Beyond this many, the control is taken to hold focus.
const MAX_PRESSES_INSIDE: number = 100

/** Where a press of the walk's key left focus, as the page tells it. */
export interface Landing {
  /** The number of the place focus is at, in the order the walk first came to each, undefined at a new one. */
  readonly place: number | undefined
  /** The number of the place the press before left focus at, -1 for the first press. */
  readonly before: number
  /** Whether a control the walk judged already holds the place, as a component holds each control inside it. */
  readonly isJudged: boolean
}

/**
 * What a walk does next.
 * @param landing where the last press left focus.
 * @param label the control that holds the place, as a finding names it.
 * @param inside how many presses left focus at that place.
 * @returns `judge` at a new control, `press` while focus moves on inside one, and otherwise how the walk ends.
 */
export const nextOf = (landing: Landing, label: string, inside: number): WalkEnd | 'judge' | 'press' => {
  const { place, before, isJudged }: Landing = landing
  if (place === undefined) {
    return isJudged ? 'press' : 'judge'
  }
  if (place === before) {
    return inside < MAX_PRESSES_INSIDE ? 'press' : { kind: 'held', at: label }
  }
  return place === 0 ? { kind: 'crossed' } : { kind: 'returned', at: label }
}
