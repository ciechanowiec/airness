// What the touch pass holds a select to (rule `select-clipped`): the option it shows fits it on a phone.
//
// A field takes larger text on a touch screen, so that Safari on iOS does not zoom the page, and a select sized for the
// smaller text of a mouse then cuts the end off the option it shows. Nothing overflows and no box of the page clips
// anything, since the browser cuts the text inside its own control, so no other rule sees it. An ellipsis there still
// hides the word a reader needs to check what they chose. The width asked for is the one the browser itself gives the
// select when it holds that option alone, its padding and arrow included.
//
// An option wider than the page has room for fits at no width, so it is not judged: the remedy is its wording, not the
// field.

/** The rule a select that cuts the option it shows is reported under. */
export const SELECT_CLIPPED_RULE: string = 'select-clipped'

/** How far, in CSS pixels, a select may fall short of its text before it cuts it, which rounding alone can make it. */
const CUT_TOLERANCE: number = 1

/** What the page reports about one rendered select. */
export interface SelectFacts {
  /** The text of the option it shows. */
  readonly text: string
  /** Its width, in CSS pixels. */
  readonly width: number
  /** The width it takes to show that text whole, in CSS pixels. */
  readonly needed: number
  /** The width the page has for it where it stands, inside its margins, in CSS pixels. */
  readonly room: number
}

/**
 * What is wrong with the width of a select, as the touch phone draws it.
 * @param facts what the page reports about the select.
 * @returns the defect, to follow the select's label, or undefined when its text shows whole.
 */
export const selectTextDefect = (facts: SelectFacts): string | undefined =>
  facts.needed <= facts.width + CUT_TOLERANCE || facts.needed > facts.room
    ? undefined
    : `cuts off "${facts.text}", the option it shows, on a touch screen: it is ${String(Math.floor(facts.width))}px ` +
      `wide and takes ${String(Math.ceil(facts.needed))}px; give it that room there, as @media (pointer: coarse) can`
