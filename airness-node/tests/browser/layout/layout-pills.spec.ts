import { describe, expect, it } from 'vitest'
import type { LayoutBorder, LayoutCorners, LayoutNode, LayoutRect, LayoutWord } from '@/browser/layout/layout-snapshot'
import { findWrappedPills } from '@/browser/layout/shapes/layout-pills'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { RESTING_ELEMENT_RULES, restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, messages, nodeOf, rect, snapshotOf, TINT } from '../../helpers/layout-fixture.js'

const HAIRLINE: LayoutBorder = { width: 1, style: 'solid', color: 'rgb(211, 208, 199)' }

const cornersOf = (radius: number): LayoutCorners => ({
  topLeft: radius,
  topRight: radius,
  bottomRight: radius,
  bottomLeft: radius,
})

const wordAt = (box: LayoutRect, characters: number = 7): LayoutWord => ({ rect: box, characters, cjkCharacters: 0 })

const TWO_LINES: readonly LayoutWord[] = [wordAt(rect(20, 14, 70, 28)), wordAt(rect(20, 30, 70, 44))]
const ONE_LINE: readonly LayoutWord[] = [wordAt(rect(20, 14, 70, 28)), wordAt(rect(74, 14, 124, 28))]

// A tinted label of two words with ends round at any height, squeezed onto two lines: 40px tall and 80px wide.
const PILL: Partial<LayoutNode> = {
  tag: 'span',
  label: 'span.badge "Awaiting payment"',
  display: 'inline-flex',
  rects: [rect(10, 10, 90, 50)],
  textRects: TWO_LINES.map(({ rect: box }: LayoutWord): LayoutRect => box),
  words: TWO_LINES,
  ownTexts: ['Awaiting payment'],
  backgroundColor: TINT,
  corners: cornersOf(9999),
}

const found = (fields: Partial<LayoutNode>, around: readonly LayoutNode[] = []): readonly string[] =>
  messages(findWrappedPills(snapshotOf([BODY, nodeOf({ index: 1, parent: 0, ...PILL, ...fields }), ...around])))

const FINDING: string =
  'pill-wrapped: a label with round ends broken over 2 lines, which its shape is not drawn for; keep it on one line ' +
  'with white-space: nowrap, shorten it, or give the box smaller corners: span.badge "Awaiting payment"'

describe('a pill-shaped label broken over several lines', () => {
  it('reports the label once, among the rules of the resting scan', () => {
    expect(found({})).toEqual([FINDING])
    expect(RESTING_ELEMENT_RULES).toContain('pill-wrapped')
    expect(
      restingCandidates(snapshotOf([BODY, nodeOf({ index: 1, parent: 0, ...PILL })])).map(
        ({ rule }: CandidateFinding): string => rule,
      ),
    ).toContain('pill-wrapped')
  })

  it.each([
    [
      'a border for its ground',
      { backgroundColor: 'transparent', borders: { top: HAIRLINE, right: HAIRLINE, bottom: HAIRLINE, left: HAIRLINE } },
    ],
    ['a gradient for its ground', { backgroundColor: 'transparent', backgroundImage: 'linear-gradient(red, blue)' }],
    ['ends that are round on one line alone', { corners: cornersOf(12) }],
    [
      'a sentence between ends that are still round',
      { words: TWO_LINES.map(({ rect: box }: LayoutWord): LayoutWord => wordAt(box, 24)) },
    ],
  ])('reports a label with %s', (_: string, fields: Partial<LayoutNode>) => {
    expect(found(fields)).toEqual([FINDING])
  })

  it('reads the text of an element inside the label', () => {
    const inner: LayoutNode = nodeOf({
      index: 2,
      parent: 1,
      tag: 'span',
      display: 'inline',
      rects: [rect(20, 14, 70, 44)],
      words: TWO_LINES,
    })
    expect(found({ words: [], textRects: [], ownTexts: [] }, [inner])).toEqual([FINDING])
  })

  it.each([
    ['a label on one line', { words: ONE_LINE, rects: [rect(10, 10, 134, 32)] }],
    ['a box with small corners', { corners: cornersOf(8) }],
    ['a box with one square corner', { corners: { ...cornersOf(9999), topLeft: 0 } }],
    ['a box that paints nothing', { backgroundColor: 'transparent' }],
    ['a disc', { rects: [rect(10, 10, 60, 50)] }],
    ['an inline box the lines break apart', { rects: [rect(10, 10, 90, 28), rect(10, 30, 60, 48)] }],
    [
      'a speech bubble',
      { corners: cornersOf(12), words: TWO_LINES.map(({ rect: box }: LayoutWord): LayoutWord => wordAt(box, 24)) },
    ],
    ['a button', { tag: 'button' }],
    ['an element with the role of a button', { control: 'button' as const }],
    ['a link', { tag: 'a' }],
    ['text that keeps its own breaks', { whiteSpace: 'pre-line' }],
    ['code', { tag: 'code' }],
  ])('passes %s', (_: string, fields: Partial<LayoutNode>) => {
    expect(found(fields)).toEqual([])
  })

  it('passes a label a link holds', () => {
    const link: LayoutNode = nodeOf({ index: 1, parent: 0, tag: 'a', rects: [rect(0, 0, 200, 60)] })
    expect(findWrappedPills(snapshotOf([BODY, link, nodeOf({ index: 2, parent: 1, ...PILL })]))).toEqual([])
  })

  it.each([
    ['a control', { tag: 'button', rects: [rect(72, 14, 88, 28)] }],
    ['a written line break', { tag: 'br', display: 'inline' }],
    ['a second text', { rects: [rect(72, 14, 88, 28)], words: [wordAt(rect(72, 14, 88, 28), 2)] }],
  ])('passes a box that holds %s', (_: string, fields: Partial<LayoutNode>) => {
    expect(found({}, [nodeOf({ index: 2, parent: 1, ...fields })])).toEqual([])
  })
})
