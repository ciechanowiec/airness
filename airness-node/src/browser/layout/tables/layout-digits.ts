// Digits that do not line up down a column of numbers (rule `digits-misaligned`).
//
// Most typefaces draw a 1 narrower than an 8 unless they are asked for figures of one width, so the hundreds of one
// row stand above the tens of the next and the eye cannot compare amounts by their length. The rule measures what the
// browser drew rather than which property was set: a typeface whose digits share one width passes without
// `font-variant-numeric: tabular-nums`, and one that lacks such figures fails with it. Each digit counts with the
// widest it is drawn in the column, because a typeface such as Arial, whose digits share one width, still sets two
// ones closer together than any other pair.
//
// The figures of one width that some typefaces hold widen the comma, the point and the space as well, which tears an
// amount apart, so the finding names both remedies: the figures for the whole table, or for its digits alone.
//
// WebKit answers where a digit stands in whole pixels, its left edge rounded down and its right edge up, so one digit
// measures 9 pixels here and 10 there. A difference of up to two pixels therefore tells nothing there.
//
// A column is judged when at least three of its cells hold a number of two digits or more and nothing but a sign, a
// currency, a unit or separators around it, so a column of names with a number in them, of dates that spell the month
// or of single digits is not. Digits are compared as shares of their font size, so a total set larger than its rows
// compares with them.

import type { DigitCell } from '#src/browser/layout/layout-facts'
import type { LayoutNode, LayoutSnapshot } from '#src/browser/layout/layout-snapshot'
import { isRendered } from '#src/browser/layout/media-rules'
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'

/** The rule digits that do not line up are reported under. */
export const DIGITS_RULE: string = 'digits-misaligned'

/** How far two digits may differ, as a share of the font size: more than rounding, less than any drawn difference. */
const WIDTH_TOLERANCE: number = 0.02

/** The fewest numbers that make a column to compare. */
const FEWEST_CELLS: number = 3

/** A text node, as far as its digits are measured. */
interface DigitText {
  readonly nodeType: number
  readonly textContent: string | null
  readonly childNodes: ArrayLike<DigitText>
}

/** A range over one text node. */
interface DigitRange {
  readonly setStart: (node: DigitText, offset: number) => void
  readonly setEnd: (node: DigitText, offset: number) => void
  readonly getBoundingClientRect: () => { readonly width: number }
}

/** An element, as far as a table is read. */
export interface DigitElement extends DigitText {
  readonly tagName: string
  readonly children: ArrayLike<DigitElement>
  readonly closest: (selectors: string) => DigitElement | null
  readonly getAttribute: (name: string) => string | null
}

// The browser globals the page function reads, declared for the reason `settle.ts` records.
declare const document: { readonly createRange: () => DigitRange }
declare const getComputedStyle: (element: DigitElement) => { readonly getPropertyValue: (property: string) => string }

/**
 * The short cells of a page's tables that hold two digits or more, with the width each digit is drawn at. Handed to
 * the page with the rest of the layout tools, by its source, so it reads nothing outside its own parameter and the
 * browser globals.
 * @param elements the measured elements, in document order.
 * @returns one entry per cell, a digit that is not drawn left out.
 */
export const digitCellsOf = (elements: readonly DigitElement[]): readonly DigitCell[] => {
  const textNode: number = 3
  const longestNumber: number = 24
  const range: DigitRange = document.createRange()
  const textsIn = (node: DigitText): readonly DigitText[] =>
    node.nodeType === textNode
      ? [node]
      : Array.from(node.childNodes).flatMap((child: DigitText): readonly DigitText[] => textsIn(child))
  const drawnIn = (cell: DigitElement): Pick<DigitCell, 'widths' | 'rounding'> => {
    const size: number = Number(getComputedStyle(cell).getPropertyValue('font-size').replace('px', '')) || 1
    const drawn: readonly (readonly [string, number])[] = textsIn(cell)
      .flatMap((text: DigitText): readonly (readonly [string, number])[] =>
        Array.from((text.textContent ?? '').matchAll(/\d/gu), (match: RegExpExecArray): readonly [string, number] => {
          range.setStart(text, match.index)
          range.setEnd(text, match.index + 1)
          return [match[0], range.getBoundingClientRect().width]
        }),
      )
      .filter(([, width]: readonly [string, number]): boolean => width > 0)
    // A digit alone in its text, and the last one of a longer text, are not rounded at both edges, so one whole width tells.
    const isRounded: boolean = drawn.some(([, width]: readonly [string, number]): boolean =>
      Number.isSafeInteger(width),
    )
    const mostRounded: number = 2
    return {
      // Entered from the narrowest to the widest, so the widest of each digit is the one that stays.
      widths: Object.fromEntries(
        drawn
          .map(([digit, width]: readonly [string, number]): readonly [string, number] => [digit, width / size])
          .toSorted(([, first]: readonly [string, number], [, second]: readonly [string, number]) => first - second),
      ),
      rounding: isRounded ? mostRounded / size : 0,
    }
  }
  const spanOf = (cell: DigitElement): number => Math.max(1, Number(cell.getAttribute('colspan') ?? 1) || 1)
  return elements
    .filter((row: DigitElement): boolean => row.tagName.toLowerCase() === 'tr')
    .flatMap((row: DigitElement): readonly DigitCell[] => {
      const table: number = elements.findIndex((element: DigitElement): boolean => element === row.closest('table'))
      const cells: readonly DigitElement[] = Array.from(row.children)
      return cells.flatMap((cell: DigitElement, at: number): readonly DigitCell[] => {
        const text: string = (cell.textContent ?? '').trim()
        const before: readonly number[] = cells.slice(0, at).map((earlier: DigitElement): number => spanOf(earlier))
        const column: number = before.reduce((sum: number, span: number): number => sum + span, 1)
        return text.length <= longestNumber && /\d\D*\d/u.test(text) ? [{ table, column, text, ...drawnIn(cell) }] : []
      })
    })
}

// A number with its spaces removed: a sign or an opening bracket, a currency before it, digits with their separators,
// and a percent sign, a currency or a short unit after it.
const NUMBER: RegExp =
  /^[-+\u{2212}(]?(?:\p{Sc}|[A-Z]{3})?[-+\u{2212}]?\d[\d.,:/'\u{2019}-]*\)?(?:[%\p{Sc}]|\p{L}{0,3})$/u

const isNumber = (cell: DigitCell): boolean => NUMBER.test(cell.text.replaceAll(/\s/gu, ''))

const isSameColumn = (first: DigitCell, second: DigitCell): boolean =>
  first.table === second.table && first.column === second.column

const widestIn = (cells: readonly DigitCell[], digit: string): number =>
  Math.max(...cells.map((cell: DigitCell): number => cell.widths[digit] ?? 0))

// How much the digits of a column differ in width, beyond what the engine rounds: nothing for a column of fewer numbers than make one to compare.
const spreadOf = (cells: readonly DigitCell[]): number => {
  const digits: readonly string[] = [
    ...new Set<string>(cells.flatMap((cell: DigitCell): readonly string[] => Object.keys(cell.widths))),
  ]
  const widths: readonly number[] = digits.map((digit: string): number => widestIn(cells, digit))
  const rounding: number = Math.max(...cells.map((cell: DigitCell): number => cell.rounding))
  return cells.length < FEWEST_CELLS || widths.length === 0 ? 0 : Math.max(...widths) - Math.min(...widths) - rounding
}

/**
 * Every rendered table with a column of numbers whose digits differ in width.
 * @param snapshot the measured page.
 * @returns one candidate per column.
 */
export const findMisalignedDigits = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => {
  const numbers: readonly DigitCell[] = snapshot.digitCells.filter((cell: DigitCell): boolean => isNumber(cell))
  return numbers
    .filter(
      (cell: DigitCell, at: number): boolean =>
        numbers.findIndex((other: DigitCell): boolean => isSameColumn(cell, other)) === at,
    )
    .flatMap((first: DigitCell): readonly CandidateFinding[] => {
      const node: LayoutNode | undefined = snapshot.nodes[first.table]
      const spread: number = spreadOf(numbers.filter((other: DigitCell): boolean => isSameColumn(first, other)))
      return node === undefined || spread <= WIDTH_TOLERANCE || !isRendered(snapshot, node)
        ? []
        : [
            {
              rule: DIGITS_RULE,
              subjects: [node],
              message:
                `the digits of column ${String(first.column)} differ in width, so its numbers do not line up; set ` +
                'font-variant-numeric: tabular-nums, in a typeface that has such figures, or, where they widen its ' +
                'separators too, draw the digits alone from an @font-face with unicode-range: U+30-39 and ' +
                `font-feature-settings: "tnum": ${node.label}`,
            },
          ]
    })
}
