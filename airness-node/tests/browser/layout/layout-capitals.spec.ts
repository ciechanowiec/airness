import { describe, expect, it } from 'vitest'
import { findUppercaseText } from '@/browser/layout/layout-capitals'
import type { LayoutNode, LayoutSnapshot, LayoutWord } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const SENTENCE: string =
  'Every club in the league plays at home on the first Saturday before the travelling fixtures begin'
const LABEL: string = 'Get started with your season ticket today'
// A greeting in Arabic, which has no capitals, long enough to be running text.
const ARABIC: string = Array.from({ length: 20 }, () => '\u{645}\u{631}\u{62D}\u{628}\u{627}').join(' ')
const LINE_HEIGHT: number = 20
const CHARACTER_WIDTH: number = 8
const WORDS_A_LINE: number = 5

// The words of a text as a phone sets them: five to a line.
const wordsOf = (text: string): readonly LayoutWord[] =>
  text.split(' ').map((word: string, index: number): LayoutWord => {
    const top: number = Math.floor(index / WORDS_A_LINE) * LINE_HEIGHT
    const left: number = (index % WORDS_A_LINE) * CHARACTER_WIDTH * WORDS_A_LINE
    return {
      rect: rect(left, top, left + CHARACTER_WIDTH, top + LINE_HEIGHT),
      characters: word.length,
      cjkCharacters: 0,
    }
  })

const paragraph = (text: string, fields: Partial<LayoutNode> = {}): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({
      index: 1,
      parent: 0,
      label: 'p.lead',
      tag: 'p',
      rects: [rect(0, 0, 300, 200)],
      words: wordsOf(text),
      textRects: wordsOf(text).map((word: LayoutWord) => word.rect),
      ownTexts: [text],
      ...fields,
    }),
  ])

const shown = (snapshot: LayoutSnapshot): readonly string[] =>
  findUppercaseText(snapshot).map((candidate: CandidateFinding): string => candidate.message)

describe('running text in capitals', () => {
  it('is reported when text-transform sets it', () => {
    expect(shown(paragraph(SENTENCE, { textTransform: 'uppercase' }))).toEqual([
      'running text of 81 characters set in capitals, which are read letter by letter; ' +
        'set it in sentence case: p.lead',
    ])
  })

  it('is reported when it was typed in capitals', () => {
    expect(shown(paragraph(SENTENCE.toUpperCase()))).toHaveLength(1)
  })

  it.each([
    ['a label over two lines', paragraph(LABEL, { textTransform: 'uppercase' })],
    ['a sentence in its own case', paragraph(SENTENCE)],
    ['a sentence with each word capitalised', paragraph(SENTENCE, { textTransform: 'capitalize' })],
    ['a large heading', paragraph(SENTENCE, { textTransform: 'uppercase', fontSize: 24 })],
    ['preformatted text', paragraph(SENTENCE.toUpperCase(), { tag: 'pre' })],
    ['a script without case', paragraph(ARABIC, { textTransform: 'uppercase' })],
    ['text no reader sees', paragraph(SENTENCE, { textTransform: 'uppercase', visibility: 'hidden' })],
  ])('leaves %s alone', (_case: string, snapshot: LayoutSnapshot) => {
    expect(shown(snapshot)).toEqual([])
  })
})
