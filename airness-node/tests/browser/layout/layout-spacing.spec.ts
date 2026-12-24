import { describe, expect, it } from 'vitest'
import type { LayoutNode, LayoutRect, LayoutWord } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, FLOW, GREEN_BORDER, nodeOf, rect, snapshotOf, TINT } from '../../helpers/layout-fixture.js'

const GLYPHS: number = 18
const CHARACTERS: number = 45
const WORDS: string = 'Text that runs on for a while and says something'

// A block of text whose lines are drawn one below the other, each as one long word.
const textAt = (
  index: number,
  [top, lines, distance]: readonly [number, number, number],
  fields: Partial<LayoutNode> = {},
): LayoutNode => {
  const rects: readonly LayoutRect[] = Array.from(
    { length: lines },
    (_line: unknown, at: number): LayoutRect => rect(10, top + at * distance, 370, top + at * distance + GLYPHS),
  )
  return nodeOf({
    index,
    parent: 0,
    tag: 'p',
    label: `p${String(index)}`,
    rects: [rect(10, top, 370, top + (lines - 1) * distance + GLYPHS)],
    textRects: rects,
    words: rects.map((line: LayoutRect): LayoutWord => ({ rect: line, characters: CHARACTERS, cjkCharacters: 0 })),
    ownTexts: [WORDS],
    lineHeight: distance,
    ...fields,
  })
}

const found = (rule: string, nodes: readonly LayoutNode[]): readonly string[] =>
  restingCandidates(snapshotOf([BODY, ...nodes]))
    .filter((candidate: CandidateFinding): boolean => candidate.rule === rule)
    .map((candidate: CandidateFinding): string => candidate.message)

const cramped = (nodes: readonly LayoutNode[]): readonly string[] => found('line-cramped', nodes)
const detached = (nodes: readonly LayoutNode[]): readonly string[] => found('heading-detached', nodes)

describe('running text', () => {
  it('is reported where its lines stand too close together', () => {
    expect(cramped([textAt(1, [20, 3, 18])])).toEqual([
      'lines of running text stand 1.13 times the font size apart, below 1.25, over 3 lines; ' +
        'set a line-height of about 1.5: p1',
    ])
  })

  it('is measured where the page sets no line height', () => {
    expect(cramped([textAt(1, [20, 4, 18], { lineHeight: 0 })])).toHaveLength(1)
    expect(cramped([textAt(1, [20, 4, 20], { lineHeight: 0 })])).toEqual([])
  })

  it.each<readonly [string, LayoutNode]>([
    ['at 1.25', textAt(1, [20, 3, 20])],
    ['over two lines', textAt(1, [20, 2, 18])],
    ['of a heading', textAt(1, [20, 3, 18], { tag: 'h2' })],
    ['of a cell', textAt(1, [20, 3, 18], { tag: 'td' })],
    ['of a listing', textAt(1, [20, 3, 18], { tag: 'pre' })],
    ['of a display size', textAt(1, [20, 3, 24], { fontSize: 24 })],
    ['set from top to bottom', textAt(1, [20, 3, 18], { flow: { ...FLOW, writingMode: 'vertical-rl' } })],
  ])('passes %s', (_name: string, block: LayoutNode) => {
    expect(cramped([block])).toEqual([])
  })
})

const heading = (index: number, top: number, fields: Partial<LayoutNode> = {}): LayoutNode =>
  textAt(index, [top, 1, 24], { tag: 'h2', label: 'h2', ...fields })

// Two paragraphs and the heading between them: the first ends at 58, the second starts at 120.
const above: LayoutNode = textAt(1, [20, 2, 20])
const below: LayoutNode = textAt(3, [120, 2, 20])

describe('a heading between two paragraphs', () => {
  it('is reported where it stands closer to the one above', () => {
    expect(detached([above, heading(2, 68), below])).toEqual([
      'a heading stands 10px below the text above it and 34px above its own; give it more space above than below: h2',
    ])
  })

  it('passes closer to its own, or about as far from either', () => {
    expect(detached([above, heading(2, 92), below])).toEqual([])
    expect(detached([above, heading(2, 78), below])).toEqual([])
    expect(detached([above, heading(2, 60), textAt(3, [84, 2, 20])])).toEqual([])
  })

  it('is not judged below a short label, a picture or nothing, nor as the title of the page', () => {
    const label: LayoutNode = textAt(1, [40, 1, 20], {
      ownTexts: ['Fixtures'],
      words: [{ rect: rect(10, 40, 90, 58), characters: 8, cjkCharacters: 0 }],
    })
    const byline: LayoutNode = textAt(1, [40, 1, 20], { ownTexts: ['by', 'on 17 December 2026 in'] })
    const line: LayoutNode = nodeOf({ index: 1, parent: 0, tag: 'hr', rects: [rect(10, 56, 370, 58)] })
    expect(detached([label, heading(2, 68), below])).toEqual([])
    expect(detached([byline, heading(2, 68), below])).toEqual([])
    expect(detached([line, heading(2, 68), below])).toEqual([])
    expect(detached([nodeOf({ index: 1, parent: 0 }), heading(2, 68), below])).toEqual([])
    expect(detached([above, heading(2, 68, { tag: 'h1' }), below])).toEqual([])
  })

  it('is not judged where a card or a band sets it apart from the text above', () => {
    const card = (fields: Partial<LayoutNode>): readonly LayoutNode[] => [
      above,
      nodeOf({ index: 2, parent: 0, rects: [rect(0, 62, 390, 170)], ...fields }),
      heading(3, 68, { parent: 2 }),
      textAt(4, [120, 2, 20], { parent: 2 }),
    ]
    const top: Partial<LayoutNode> = { borders: { ...BODY.borders, top: GREEN_BORDER } }
    expect(detached(card({}))).toHaveLength(1)
    expect(detached(card({ backgroundColor: TINT }))).toEqual([])
    expect(detached(card(top))).toEqual([])
    expect(detached([{ ...above, backgroundColor: TINT }, heading(2, 68), below])).toEqual([])
  })
})
