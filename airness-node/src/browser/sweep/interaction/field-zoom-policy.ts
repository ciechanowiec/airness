// What the touch pass holds a field's text to (rule `field-zoom`): at least 16 CSS pixels on a phone.
//
// Safari on iOS zooms the page in when a field whose text is smaller takes focus, and does not zoom back out, so
// every tap into a form leaves the reader dragging the page back into view. The size is the one the page sets on a
// phone while the field has focus: a design may set a smaller one where a mouse points, as `@media (pointer: fine)` or a
// breakpoint does, may raise it only for Safari on iOS, as `@supports (-webkit-touch-callout: none)` does, and a field drawn smaller through a transform keeps the 16 pixels Safari reads. Fields that hold no typed or chosen
// text - a checkbox, a radio button, a slider, a colour, a file and every button - never zoom the page.

/** The rule a field that zooms the page is reported under. */
export const FIELD_ZOOM_RULE: string = 'field-zoom'

/** The smallest text, in CSS pixels, a focused field may set without Safari zooming the page. */
const SMALLEST_FIELD_TEXT: number = 16

/** The input types that hold no text a reader types or chooses. */
const TEXTLESS_TYPES: ReadonlySet<string> = new Set<string>([
  'button',
  'checkbox',
  'color',
  'file',
  'hidden',
  'image',
  'radio',
  'range',
  'reset',
  'submit',
])

/** What the page reports about one rendered field. */
export interface ZoomFacts {
  /** Its tag: `input`, `select` or `textarea`. */
  readonly tag: string
  /** The type of an input, empty for another field. */
  readonly type: string
  /** The computed size of its text, in CSS pixels. */
  readonly fontSize: number
}

/**
 * What is wrong with the size of a field's text, as the touch phone draws it.
 * @param facts what the page reports about the field.
 * @returns the defect, to follow the field's label, or undefined when it zooms nothing.
 */
export const fieldZoomDefect = (facts: ZoomFacts): string | undefined =>
  TEXTLESS_TYPES.has(facts.type) || facts.fontSize >= SMALLEST_FIELD_TEXT
    ? undefined
    : `sets its text at ${String(facts.fontSize)}px on a touch screen, so Safari on iOS zooms the page when it takes ` +
      `focus; set at least ${String(SMALLEST_FIELD_TEXT)}px there, as font-size: max(16px, 1rem) does`
