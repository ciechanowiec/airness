import { describe, expect, it } from 'vitest'
import type { LayoutNode, LayoutSnapshot, SplitWord } from '@/browser/layout/layout-snapshot'
import { findBrokenWords } from '@/browser/layout/tables/layout-words'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { RESTING_ELEMENT_RULES, restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, FLOW, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const LINE: number = 22

// A word drawn over the given number of lines of a cell, each line 30 px wide.
const split = (word: string, lines: number = 2, fields: Partial<SplitWord> = {}): SplitWord => ({
  word,
  token: word,
  rects: Array.from({ length: lines }, (_unused: unknown, line: number) =>
    rect(4, 4 + line * LINE, 34, 20 + line * LINE),
  ),
  hyphens: 'manual',
  ...fields,
})

// A cell setting the given split words of its own, in a row that may hide or turn it.
const cell = (
  words: readonly SplitWord[],
  fields: Partial<LayoutNode> = {},
  row: Partial<LayoutNode> = {},
): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({ index: 1, parent: 0, tag: 'tr', rects: [rect(0, 0, 300, 90)], ...row }),
    nodeOf({
      index: 2,
      parent: 1,
      tag: 'td',
      label: 'td.name',
      rects: [rect(0, 0, 40, 90)],
      textRects: [rect(4, 4, 34, 20)],
      splitWords: words,
      isTableCell: true,
      ...fields,
    }),
  ])

// The name of an event in a column its neighbours squeezed, outside any table.
const squeezed = (words: readonly SplitWord[]): LayoutSnapshot =>
  cell(words, { tag: 'a', label: 'a.event', isTableCell: false }, { tag: 'li' })

const messages = (snapshot: LayoutSnapshot): readonly string[] =>
  findBrokenWords(snapshot).map((candidate: CandidateFinding): string => candidate.message)

const brokenOver = (word: string, lines: number, more: string = ''): string =>
  `"${word}"${more} broken over ${String(lines)} lines in a table cell; widen the column, or let the table scroll ` +
  'sideways: td.name'

describe('a word broken in a table cell', () => {
  it('names the first broken word, its lines, and how many more the element breaks', () => {
    expect(messages(cell([split('Lindqvist', 5)]))).toEqual([brokenOver('Lindqvist', 5)])
    expect(messages(cell([split('Anna'), split('Lindqvist', 3)]))).toEqual([brokenOver('Anna', 2, ' and 1 more')])
  })

  it('is a rule of the resting scan', () => {
    expect(RESTING_ELEMENT_RULES).toContain('word-broken')
    expect(restingCandidates(cell([split('Lindqvist')])).map(({ rule }: CandidateFinding): string => rule)).toEqual([
      'word-broken',
    ])
  })

  it.each([
    ['confirmed.', 'confirmed'],
    ['(confirmed),', 'confirmed'],
    ['\u{201E}Lindqvist\u{201D}', 'Lindqvist'],
    ['«Lindqvist»', 'Lindqvist'],
    ['Customer*', 'Customer'],
    ['Customer▲', 'Customer'],
    ["O'Sullivan", 'Sullivan'],
    ['O\u{2019}Sullivan', 'Sullivan'],
    ['CUSTOMER', 'CUSTOMER'],
    ['Παπαδόπουλος', 'Παπαδόπουλος'],
    ['Александрова', 'Александрова'],
    ['לינדקוויסט', 'לינדקוויסט'],
    ['Zażółcony'.normalize('NFD'), 'Zażółcony'.normalize('NFD')],
    ['Rechtsschutzversiche', 'Rechtsschutzversiche'],
  ])('reports the word of %j', (token: string, word: string) => {
    expect(messages(cell([split(word, 2, { token })]))).toEqual([brokenOver(word, 2)])
  })

  it.each([
    ['an address', 'anna.lindqvist@example.com', 'lindqvist'],
    ['a handle', '@lindqvist', 'lindqvist'],
    ['a path', '/reservations/confirmed', 'reservations'],
    ['a file name', '.reservations', 'reservations'],
    ['a constant', 'reservation_confirmed', 'reservation'],
    ['a hyphenated name', 'Lindqvist-Wierzbicka', 'Lindqvist'],
    ['a number and its unit', '2100INVOICES', 'INVOICES'],
    ['an identifier with inner capitals', 'orderStatus', 'orderStatus'],
    ['a word with a soft hyphen', 'reser­vation', 'vation'],
    ['a word with a zero-width space', 'reser\u{200B}vation', 'vation'],
    ['a word of 21 letters', 'Rechtsschutzversicher', 'Rechtsschutzversicher'],
    ['Chinese', '预订已经确认了', '预订已经确认了'],
    ['Thai', 'การจองได้รับ', 'การจองได้รับ'],
    ['Khmer', 'ការកក់ត្រូវ', 'ការកក់ត្រូវ'],
  ])('passes %s', (_what: string, token: string, word: string) => {
    expect(messages(cell([split(word, 2, { token })]))).toEqual([])
  })

  it('passes a word the browser may hyphenate', () => {
    expect(messages(cell([split('reservation', 2, { hyphens: 'auto' })]))).toEqual([])
  })

  it('counts boxes that share a line as one line, whatever their tops', () => {
    const initial: SplitWord = split('Lindqvist', 2, { rects: [rect(4, 4, 20, 40), rect(20, 18, 80, 36)] })
    const reversed: SplitWord = split('Lindqvist', 2, { rects: [rect(40, 4, 60, 20), rect(4, 5, 40, 21)] })
    expect(messages(cell([initial, reversed]))).toEqual([])
    expect(messages(cell([split('Lindqvist', 3, { rects: [...initial.rects, rect(4, 44, 50, 60)] })]))).toEqual([
      brokenOver('Lindqvist', 2),
    ])
  })

  it('counts only the lines a reader sees', () => {
    const words: readonly SplitWord[] = [split('Lindqvist', 3)]
    const box: readonly ReturnType<typeof rect>[] = [rect(0, 0, 40, 22)]
    expect(messages(cell(words, { rects: box, overflowX: 'hidden', overflowY: 'hidden' }))).toEqual([])
    expect(messages(cell(words, {}, { rects: box, overflowX: 'clip', overflowY: 'clip' }))).toEqual([])
    expect(messages(cell(words, {}, { rects: [rect(0, 0, 40, 44)], overflowX: 'clip', overflowY: 'clip' }))).toEqual([
      brokenOver('Lindqvist', 2),
    ])
  })

  it.each([
    ['invisible', { visibility: 'hidden' }, {}],
    ['hidden from assistive technology', {}, { isAriaHidden: true }],
    ['clipped away', { isClipped: true }, {}],
    ['transparent', {}, { opacity: 0 }],
    ['turned', { rotate: '90deg' }, {}],
    ['written from top to bottom', { flow: { ...FLOW, writingMode: 'vertical-rl' } }, {}],
    ['preformatted', { whiteSpace: 'pre-wrap' }, {}],
    ['code', { tag: 'code' }, {}],
    ['the value of a control', { tag: 'textarea' }, {}],
  ])('passes a word that is %s', (_what: string, fields: Partial<LayoutNode>, row: Partial<LayoutNode>) => {
    expect(messages(cell([split('Lindqvist')], fields, row))).toEqual([])
  })
})

describe('a word broken outside a table', () => {
  it('is reported two letters to a line or fewer', () => {
    const more: string = 'of two letters or fewer; give the text room, such as a line of its own: a.event'
    expect(messages(squeezed([split('Conference', 5)]))).toEqual([`"Conference" broken over 5 lines ${more}`])
    expect(messages(squeezed([split('Gala', 4)]))).toEqual([`"Gala" broken over 4 lines ${more}`])
  })

  it('passes a word of more letters to a line, and one too short to tell', () => {
    expect(messages(squeezed([split('Conference', 4), split('Conference'), split('and', 3)]))).toEqual([])
  })

  it('is judged as a cell wherever it lies in one', () => {
    const inside: LayoutSnapshot = cell([split('Lindqvist')], { tag: 'p', isTableCell: false }, { isTableCell: true })
    expect(messages(inside)).toEqual([brokenOver('Lindqvist', 2)])
  })
})
