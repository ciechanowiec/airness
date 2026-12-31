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
  /** How far a width may be off, as a share of the font size: two pixels where the engine rounds its edges, or 0. */
  readonly rounding: number
}

/** One colour as it is drawn: red, green, blue and alpha, each from 0 to 255. */
export type ColorBytes = readonly [number, number, number, number]

/** One field a reader types into, and what tells them what for. */
export interface EntryFacts {
  /** Its index among the measured elements. */
  readonly node: number
  /** Its `placeholder`, trimmed. */
  readonly placeholder: string
  /** Whether text a reader sees names it: a label, what `aria-labelledby` points at, or its own group's legend. */
  readonly isLabelled: boolean
  /** The placeholder as drawn and the ground beneath it, or undefined where none shows or the ground is a picture. */
  readonly colors: readonly [ColorBytes, ColorBytes] | undefined
}

/** One link and where it leads. */
export interface LinkFacts {
  /** Its index among the measured elements. */
  readonly node: number
  /** Its `href` as written, trimmed. */
  readonly address: string
  /** Whether it names a section of the page that the page does not hold. */
  readonly isMissing: boolean
}

/** What the rules on labels, placeholders, links and the colour scheme read. */
export interface DesignFacts {
  readonly entries: readonly EntryFacts[]
  readonly links: readonly LinkFacts[]
  /** The colour the page is drawn on, or undefined where a picture or the browser's own canvas is. */
  readonly ground: ColorBytes | undefined
  /** The `color-scheme` of `<html>` and of the page's meta element, in lower case. */
  readonly colorScheme: string
  /** The index of the lazily loaded image that is the largest thing the page painted, or -1. */
  readonly lazyLargest: number
}
