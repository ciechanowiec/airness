import { describe, expect, it } from 'vitest'
import type { LayoutNode, LayoutSnapshot, MediaFacts } from '@/browser/layout/layout-snapshot'
import { findCellOverflow } from '@/browser/layout/tables/layout-cells'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { RESTING_ELEMENT_RULES, restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, GREEN_BORDER, nodeOf, rect, snapshotOf, TINT, WHITE } from '../../helpers/layout-fixture.js'

const TABLE: number = 1
const FIRST_CELL: number = 2
const CONTENT: number = 3
const SECOND_CELL: number = 4
const NEIGHBOUR: number = 5

const PHOTO: MediaFacts = {
  isComplete: true,
  isVector: false,
  naturalWidth: 120,
  naturalHeight: 40,
  encodedBytes: 900,
  contentWidth: 120,
  contentHeight: 40,
  objectFit: 'fill',
  reservedWidth: 120,
  reservedHeight: 40,
}

const BUTTON: Partial<LayoutNode> = { tag: 'button', label: 'button', control: 'button', backgroundColor: TINT }
const READY: Partial<LayoutNode> = { tag: 'p', label: 'p "Ready"', textRects: [rect(84, 10, 124, 26)] }

// Two cells side by side, 80 and 200 px wide. The first holds the content, 120 px wide, and the second the neighbour,
// whose box and text lie 4 px inside it.
interface Row {
  readonly content?: Partial<LayoutNode>
  readonly neighbour?: Partial<LayoutNode>
  readonly table?: Partial<LayoutNode>
  readonly first?: Partial<LayoutNode>
  readonly second?: Partial<LayoutNode>
}

const row = ({ content = BUTTON, neighbour = READY, table = {}, first = {}, second = {} }: Row): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({ index: TABLE, parent: 0, tag: 'table', rects: [rect(0, 0, 280, 40)], ...table }),
    nodeOf({ index: FIRST_CELL, parent: TABLE, tag: 'td', isTableCell: true, rects: [rect(0, 0, 80, 40)], ...first }),
    nodeOf({ index: CONTENT, parent: FIRST_CELL, rects: [rect(4, 4, 124, 36)], ...content }),
    nodeOf({
      index: SECOND_CELL,
      parent: TABLE,
      tag: 'td',
      isTableCell: true,
      rects: [rect(80, 0, 280, 40)],
      ...second,
    }),
    nodeOf({ index: NEIGHBOUR, parent: SECOND_CELL, rects: [rect(84, 4, 276, 36)], ...neighbour }),
  ])

const messages = (snapshot: LayoutSnapshot): readonly string[] =>
  findCellOverflow(snapshot).map((candidate: CandidateFinding): string => candidate.message)

const runsOver = (width: number, content: string, neighbour: string): readonly string[] => [
  `content of a table cell runs ${String(width)}px over what the next cell shows; widen the column, or let the table ` +
    `scroll sideways: ${content}  <->  ${neighbour}`,
]

// The first cell holding a table of its own, whose one cell and the button in it reach as far right as asked.
const nested = (right: number): LayoutSnapshot => {
  const outer: LayoutSnapshot = row({ content: {} })
  return {
    ...outer,
    nodes: [
      ...outer.nodes,
      nodeOf({ index: 6, parent: CONTENT, tag: 'td', isTableCell: true, rects: [rect(4, 4, right, 36)] }),
      nodeOf({ ...BUTTON, index: 7, parent: 6, rects: [rect(4, 4, right, 36)] }),
    ],
  }
}

describe('content of a cell over the next cell', () => {
  it('names a button painted over the text beside it, and how far it reaches', () => {
    expect(messages(row({}))).toEqual(runsOver(40, 'button', 'p "Ready"'))
  })

  it('is a rule of the resting scan', () => {
    expect(RESTING_ELEMENT_RULES).toContain('cell-overflow')
    expect(restingCandidates(row({})).map(({ rule }: CandidateFinding): string => rule)).toEqual(['cell-overflow'])
  })

  it.each([
    ['a badge', { label: 'span', backgroundColor: TINT, textRects: [rect(6, 10, 60, 26)] }],
    [
      'a bordered link',
      { label: 'span', borders: { ...BODY.borders, left: GREEN_BORDER }, textRects: [rect(6, 10, 60, 26)] },
    ],
    ['a photograph', { label: 'span', tag: 'img', media: PHOTO }],
    [
      'a select',
      { label: 'span', tag: 'select', control: 'field' as const, borders: { ...BODY.borders, top: GREEN_BORDER } },
    ],
    ['a slider', { label: 'span', tag: 'input' }],
    ['a link of one icon on a ground', { label: 'span', tag: 'a', backgroundColor: TINT }],
    [
      'a link of one icon in a border',
      {
        label: 'span',
        tag: 'a',
        borders: { top: GREEN_BORDER, right: GREEN_BORDER, bottom: GREEN_BORDER, left: GREEN_BORDER },
      },
    ],
    ['a positioned button', { ...BUTTON, label: 'span', position: 'relative' }],
  ])('reports %s', (_what: string, content: Partial<LayoutNode>) => {
    expect(messages(row({ content }))).toEqual(runsOver(40, 'span', 'p "Ready"'))
  })

  it('reports text painted over a control', () => {
    const name: Partial<LayoutNode> = { label: 'p "Lindqvist"', textRects: [rect(4, 10, 120, 26)] }
    const box: Partial<LayoutNode> = { tag: 'input', label: 'input', rects: [rect(90, 10, 106, 26)] }
    expect(messages(row({ content: name, neighbour: box }))).toEqual(runsOver(16, 'p "Lindqvist"', 'input'))
  })

  it.each([
    ['a badge', { backgroundColor: TINT, textRects: [rect(130, 10, 170, 26)] }],
    ['a photograph', { tag: 'img', media: PHOTO }],
  ])('reports a control that runs out beneath %s', (_what: string, shape: Partial<LayoutNode>) => {
    expect(messages(row({ neighbour: { ...shape, label: 'span' } }))).toEqual(runsOver(40, 'button', 'span'))
  })

  it('reports text cut off behind a control laid over it', () => {
    const name: Partial<LayoutNode> = { label: 'p "Lindqvist"', textRects: [rect(4, 10, 120, 26)] }
    const field: Partial<LayoutNode> = { ...BUTTON, label: 'select', position: 'relative' }
    expect(messages(row({ content: name, neighbour: field }))).toEqual(runsOver(36, 'p "Lindqvist"', 'select'))
  })

  it('leaves overlapping text to the rule that names it', () => {
    const name: Partial<LayoutNode> = { textRects: [rect(4, 10, 120, 26)] }
    expect(messages(row({ content: name }))).toEqual([])
    expect(messages(row({ content: { ...BUTTON, ...name } }))).toEqual([])
  })

  it.each([
    ['runs over an empty cell', { neighbour: {} }],
    ['runs over padding', { neighbour: { ...READY, textRects: [rect(130, 10, 170, 26)] } }],
    ['meets text by a rounding alone', { neighbour: { ...READY, textRects: [rect(122, 10, 170, 26)] } }],
    [
      'is a badge over a photograph',
      { content: { backgroundColor: TINT, textRects: [rect(6, 10, 60, 26)] }, neighbour: { tag: 'img', media: PHOTO } },
    ],
    ['fills its cell', { content: { ...BUTTON, rects: [rect(0, 0, 81, 40)] } }],
    ['draws no box', { content: { tag: 'button', control: 'button' as const, boxShadow: 'rgba(0, 0, 0, 0) 0px 0px' } }],
    ['is an underlined link', { content: { tag: 'a', borders: { ...BODY.borders, bottom: GREEN_BORDER } } }],
    ['is a bar without text', { content: { backgroundColor: TINT } }],
    ['is a vector image', { content: { tag: 'img', media: { ...PHOTO, isVector: true } } }],
    ['is transparent', { content: { ...BUTTON, opacity: 0 } }],
    ['is invisible', { content: { ...BUTTON, visibility: 'hidden' } }],
    ['is turned', { content: { ...BUTTON, rotate: '4deg' } }],
    ['is clipped by its cell', { first: { overflowX: 'hidden', overflowY: 'hidden' } }],
    ['is laid over the page', { content: { ...BUTTON, position: 'absolute' } }],
    ['lies in a pinned column', { first: { position: 'sticky' } }],
    ['runs beneath a pinned column', { second: { position: 'sticky', backgroundColor: WHITE } }],
    ['is covered by the next cell', { second: { position: 'relative', backgroundColor: WHITE } }],
  ])('passes content that %s', (_what: string, parts: Row) => {
    expect(messages(row(parts))).toEqual([])
  })

  it('compares the content of one layer, whatever holds the table', () => {
    expect(messages(row({ table: { position: 'fixed' } }))).toHaveLength(1)
    expect(messages(row({ table: { position: 'sticky' } }))).toHaveLength(1)
  })

  it('reports a pair of cells once, by what comes first in the document', () => {
    const two: LayoutSnapshot = row({})
    const badge: LayoutNode = nodeOf({ ...BUTTON, index: 6, parent: FIRST_CELL, rects: [rect(4, 4, 120, 36)] })
    expect(messages({ ...two, nodes: [...two.nodes, badge] })).toEqual(runsOver(40, 'button', 'p "Ready"'))
  })

  it('judges a table inside a cell by the cells that part the two', () => {
    expect(messages(nested(76))).toEqual([])
    expect(messages(nested(124))).toEqual(runsOver(40, 'button', 'p "Ready"'))
  })

  it('judges nothing on a page without a cell', () => {
    expect(messages(row({ first: { isTableCell: false }, second: { isTableCell: false } }))).toEqual([])
  })
})
