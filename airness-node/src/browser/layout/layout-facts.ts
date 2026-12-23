// What the page reports of a field a reader fills and of a table cell that holds digits, for the rules that judge what
// a page asks for and how it sets its numbers.

/** What an `<input>` a reader can fill says it collects. */
export interface FieldFacts {
  /** Its type, `text` where it states none. */
  readonly type: string
  readonly name: string
  readonly id: string
  /** Its `autocomplete`, or `off` where only its form turns filling off, or empty. */
  readonly autocomplete: string
}

/** One short table cell that holds two digits or more. */
export interface DigitCell {
  /** The index of its table among the measured elements. */
  readonly table: number
  /** The column it opens in, from 1. */
  readonly column: number
  /** Its text, trimmed. */
  readonly text: string
  /** The widest each digit is drawn in it, as a share of its font size, by the digit. */
  readonly widths: Readonly<Record<string, number>>
}
