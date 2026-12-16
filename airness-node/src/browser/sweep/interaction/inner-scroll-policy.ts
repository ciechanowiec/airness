// What the scrolling pass holds an inner scroller to (rule `scroll-blocked`): a box that lets its content run wider
// than itself, with `overflow-x` set to `auto` or `scroll`, scrolls that content sideways when a reader asks it to,
// towards its end and back towards its start. The browser side finds each such box, aims a horizontal wheel gesture
// at it in each direction and reads how far its `scrollLeft` moved; everything that decides a verdict is here.
//
// WHY BOTH DIRECTIONS. A box that declares itself scrollable and then answers one direction only is a script taking
// the gesture: a wheel handler that calls `preventDefault()` for one sign of `deltaX`, as a carousel that turns
// backward gestures into its own navigation does, or a guard written for one direction of a trackpad. The reader who
// scrolled a wide table to its end cannot bring its first columns back. The measurement needs no knowledge of the
// design: the box says it scrolls, and the browser reports whether it did.
//
// WHY THE ORDER. A box at its start has nowhere to go backwards, so the gesture towards its end goes first and leaves
// it room to come back. A gesture is judged only in a direction the box had room to scroll before it.

/** The rule's name. */
export const SCROLL_BLOCKED_RULE: string = 'scroll-blocked'

/** How far, in CSS pixels, a scroller must have room to move, and must move, before a gesture counts as answered. */
const MOVEMENT_TOLERANCE_PX: number = 1

/** The most scrollers of one page the pass drives; each costs two gestures and their waits. */
export const MAX_SCROLLERS: number = 10

/** The largest sideways gesture, in CSS pixels: a notch or two of a horizontal wheel or a trackpad swipe. */
const MAX_GESTURE_PX: number = 200

/** The share of the scroller's width a gesture asks for, so a narrow scroller is not asked past its end at once. */
const GESTURE_SHARE: number = 0.5

/** Which way a gesture asks the content to move, as `deltaX` signs it: towards the right edge or the left. */
export type WheelDirection = 'right' | 'left'

/** Where a scroller stands before it is driven, as the page reports it. */
export interface ScrollerPosition {
  /** Its `scrollLeft`, which is zero at the start and negative in right-to-left content. */
  readonly scrollLeft: number
  /** How far it scrolls: `scrollWidth - clientWidth`. */
  readonly maximum: number
  /** Whether its content runs right to left, which puts its start at the right edge. */
  readonly isRightToLeft: boolean
}

/** One gesture and what it did. */
export interface WheelReading {
  readonly direction: WheelDirection
  /** How far the scroller could move that way before the gesture. */
  readonly room: number
  /** How far its `scrollLeft` moved after the gesture, in either sign. */
  readonly moved: number
}

const opposite = (direction: WheelDirection): WheelDirection => (direction === 'right' ? 'left' : 'right')

/**
 * The directions to drive a scroller in, in order: towards its end first unless it already rests at its end.
 * @param position where the scroller stands.
 * @returns both directions, the first one it has room to move in first.
 */
export const wheelOrder = (position: ScrollerPosition): readonly [WheelDirection, WheelDirection] => {
  const towardEnd: WheelDirection = position.isRightToLeft ? 'left' : 'right'
  const progress: number = Math.abs(position.scrollLeft)
  return progress >= position.maximum - MOVEMENT_TOLERANCE_PX
    ? [opposite(towardEnd), towardEnd]
    : [towardEnd, opposite(towardEnd)]
}

/**
 * How far a scroller can move one way from where it stands.
 * @param position where the scroller stands.
 * @param direction the way it is asked to move.
 * @returns the room, in CSS pixels.
 */
export const roomToward = (position: ScrollerPosition, direction: WheelDirection): number => {
  const progress: number = Math.abs(position.scrollLeft)
  const isTowardEnd: boolean = (direction === 'right') !== position.isRightToLeft
  return isTowardEnd ? Math.max(0, position.maximum - progress) : progress
}

/**
 * The horizontal delta of a gesture.
 * @param clientWidth the scroller's width.
 * @param direction the way it asks the content to move.
 * @returns the `deltaX` to send, positive towards the right.
 */
export const gestureDelta = (clientWidth: number, direction: WheelDirection): number => {
  const size: number = Math.max(1, Math.round(Math.min(MAX_GESTURE_PX, clientWidth * GESTURE_SHARE)))
  return direction === 'right' ? size : -size
}

/**
 * Whether a box is an inner scroller the rule drives: its content is wider than it, and it lets a reader scroll it.
 * @param overflowX its computed `overflow-x`.
 * @param scrollWidth its content's width.
 * @param clientWidth its own width.
 * @returns true when it scrolls sideways.
 */
export const isSidewaysScroller = (overflowX: string, scrollWidth: number, clientWidth: number): boolean =>
  (overflowX === 'auto' || overflowX === 'scroll') && scrollWidth - clientWidth > MOVEMENT_TOLERANCE_PX

const isBlocked = (reading: WheelReading): boolean =>
  reading.room > MOVEMENT_TOLERANCE_PX && reading.moved <= MOVEMENT_TOLERANCE_PX

/**
 * What is wrong with a scroller the gestures left in place (rule `scroll-blocked`).
 * @param label the scroller, as the layout measurement labels it.
 * @param readings each gesture and what it did.
 * @returns the message, or undefined when every gesture with room to move moved it.
 */
export const scrollBlockedMessage = (label: string, readings: readonly WheelReading[]): string | undefined => {
  const blocked: readonly WheelDirection[] = readings
    .filter((reading: WheelReading): boolean => isBlocked(reading))
    .map((reading: WheelReading): WheelDirection => reading.direction)
  if (blocked.length === 0) {
    return undefined
  }
  const ways: string = blocked.map((direction: WheelDirection): string => `to the ${direction}`).join(' and ')
  return (
    `${label} lets its content run wider than itself, but a horizontal wheel gesture ${ways} did not scroll it; ` +
    'let the browser scroll it, and never cancel a wheel event the box could answer'
  )
}
