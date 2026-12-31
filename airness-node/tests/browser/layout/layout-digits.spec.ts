import { describe, expect, it } from 'vitest'
import type { DigitCell } from '@/browser/layout/layout-facts'
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import { findMisalignedDigits } from '@/browser/layout/tables/layout-digits'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const NARROW: number = 0.43
const WIDE: number = 0.6
const ROUNDING: number = 0.14

// The cells of the second column, their digits drawn as a typeface with proportional figures draws them.
const column = (texts: readonly string[], narrow: number = NARROW): readonly DigitCell[] =>
  texts.map(
    (text: string): DigitCell => ({
      table: 1,
      column: 2,
      text,
      widths: Object.fromEntries(
        (text.match(/\d/gu) ?? []).map((digit: string) => [digit, digit === '1' ? narrow : WIDE]),
      ),
      rounding: 0,
    }),
  )

const page = (digitCells: readonly DigitCell[], fields: Partial<LayoutNode> = {}): LayoutSnapshot => ({
  ...snapshotOf([
    BODY,
    nodeOf({ index: 1, parent: 0, label: 'table.prices', tag: 'table', rects: [rect(0, 0, 300, 200)], ...fields }),
  ]),
  digitCells,
})

const shown = (snapshot: LayoutSnapshot): readonly string[] =>
  findMisalignedDigits(snapshot).map((candidate: CandidateFinding): string => candidate.message)

const PRICES: readonly DigitCell[] = column(['111', '88.50', '1,204'])

const FINDING: string =
  'the digits of column 2 differ in width, so its numbers do not line up; set ' +
  'font-variant-numeric: tabular-nums, in a typeface that has such figures, or, where they widen its separators too, ' +
  'draw the digits alone from an @font-face with unicode-range: U+30-39 and font-feature-settings: "tnum": table.prices'

describe('the digits of a column of numbers', () => {
  it('are reported once when they differ in width', () => {
    expect(shown(page(PRICES))).toEqual([FINDING])
    expect(restingCandidates(page(PRICES)).map((candidate: CandidateFinding): string => candidate.rule)).toEqual([
      'digits-misaligned',
    ])
  })

  it.each([
    ['a currency and a unit', ['EUR 12', '$1,200', '41 kg']],
    ['a sign, a percentage and brackets', ['-12%', '+31 %', '(1,250)']],
    ['a currency after it, and grouped by spaces', ['12 \u{20AC}', '1 250 z\u{142}', '19,99 \u{20AC}']],
    ['a time and a date in figures', ['10:30', '2026-12-23', '18:05']],
  ])('are compared in numbers with %s', (_case: string, texts: readonly string[]) => {
    expect(shown(page(column(texts)))).toEqual([FINDING])
  })

  it('pass when they share one width, give or take rounding', () => {
    expect(shown(page(column(['111', '88.50', '1,204'], WIDE - 0.01)))).toEqual([])
  })

  it('pass when they differ by the pixels an engine rounds, and are reported when they differ by more', () => {
    const rounded = (narrow: number): readonly DigitCell[] =>
      column(['111', '88.50', '1,204'], narrow).map((cell: DigitCell): DigitCell => ({ ...cell, rounding: ROUNDING }))
    expect(shown(page(rounded(WIDE - ROUNDING)))).toEqual([])
    expect(shown(page(rounded(WIDE - 2 * ROUNDING)))).toEqual([FINDING])
  })

  it('pass when only a pair of ones is set closer, as Arial sets it', () => {
    const [kerned, ...others]: readonly DigitCell[] = column(['112', '401', '1,204'], WIDE)
    expect(
      shown(page([{ ...kerned, table: 1, column: 2, text: '11', widths: { 1: NARROW }, rounding: 0 }, ...others])),
    ).toEqual([])
  })

  it.each([
    ['text with a number in it', ['Room 12', 'Gate 31', 'Hall 18']],
    ['dates that spell the month', ['12 March 2026', '1 April 2026', '31 May 2026']],
    ['only two numbers', ['111', '88', 'none 12 of 40']],
  ])('are not compared in a column of %s', (_case: string, texts: readonly string[]) => {
    expect(shown(page(column(texts)))).toEqual([])
  })

  it('pass where none is drawn, and in a table no reader sees', () => {
    expect(shown(page(PRICES.map((cell: DigitCell): DigitCell => ({ ...cell, widths: {} }))))).toEqual([])
    expect(shown(page(PRICES, { visibility: 'hidden' }))).toEqual([])
  })
})
