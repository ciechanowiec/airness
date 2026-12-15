// Why a control is not perceivable: the conditions one look at it finds, and the words a finding names the first
// one it fails in. Kept apart from the browser, so it is judged as plain logic.

/** What one look found of an element: each condition its perceivability rests on. */
export interface Appearance {
  /** Whether the element is still part of the page. */
  readonly isConnected: boolean
  /** Whether focus rests in a document the element embeds, such as a frame's, rather than on the element itself. */
  readonly isFocusEmbedded: boolean
  /** Whether the element renders at all, neither hidden nor in a subtree that does not render. */
  readonly isRendered: boolean
  /** Whether an inert ancestor takes it out of reach. */
  readonly isInert: boolean
  /** Its opacity multiplied through its ancestors'. */
  readonly opacity: number
  /** Whether any of it is painted in the viewport, after clipping, transforms and scrolling. */
  readonly isPainted: boolean
  /** Whether it, or an element inside it, still holds the page's focus. */
  readonly hasFocus: boolean
}

/** The reason given when the page's focus rests on no element at all at the time of the look. */
export const FOCUS_ON_NOTHING: string = 'focus rests on no element, so there is nothing to look at'

/**
 * Why an element is not perceivable, or nothing when it is.
 * @param appearance what a look found of the element.
 * @returns the first condition it fails, in the words of a finding, or undefined when it is perceivable.
 */
export const hiddenReason = (appearance: Appearance): string | undefined => {
  if (!appearance.isConnected) {
    return 'it was taken out of the page'
  }
  if (appearance.isFocusEmbedded) {
    return 'focus rests in the document it embeds, which a look at this page cannot see'
  }
  const lostFocus: string = appearance.hasFocus ? '' : ', and focus has left it'
  if (!appearance.isRendered) {
    return `it does not render${lostFocus}`
  }
  if (appearance.isInert) {
    return `an inert ancestor holds it${lostFocus}`
  }
  if (appearance.opacity <= 0) {
    return `it is fully transparent${lostFocus}`
  }
  if (!appearance.isPainted) {
    return `none of it is painted in the viewport${lostFocus}`
  }
  return undefined
}
