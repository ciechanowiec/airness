import { describe, expect, it } from 'vitest'
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import { findLeadingBreaks, startsWithBreak } from '@/browser/layout/tables/layout-breaks'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { RESTING_ELEMENT_RULES, restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const TEXT: number = 3
const ELEMENT: number = 1

const holding = (nodeType: number, textContent: string | null): Parameters<typeof startsWithBreak>[0] => ({
  childNodes: [{ nodeType, textContent }],
})

// A cell holding a note that starts with a line break of its markup.
const note = (fields: Partial<LayoutNode> = {}, cell: Partial<LayoutNode> = {}): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({ index: 1, parent: 0, tag: 'td', rects: [rect(0, 0, 200, 60)], isTableCell: true, ...cell }),
    nodeOf({
      index: 2,
      parent: 1,
      tag: 'div',
      label: 'div.note',
      rects: [rect(4, 4, 196, 56)],
      whiteSpace: 'pre-line',
      startsWithBreak: true,
      ...fields,
    }),
  ])

describe('whether an element starts with a line break it draws', () => {
  it.each(['pre-line', 'pre-wrap', 'break-spaces'])(
    'is so where %s keeps the break before the content',
    (style: string) => {
      expect(startsWithBreak(holding(TEXT, '\n      '), style)).toBe(true)
      expect(startsWithBreak(holding(TEXT, '  \n  Two rooms'), style)).toBe(true)
    },
  )

  it.each(['normal', 'nowrap', 'pre'])('is not so under %s', (style: string) => {
    expect(startsWithBreak(holding(TEXT, '\n'), style)).toBe(false)
  })

  it('is not so where something else comes first', () => {
    expect(startsWithBreak(holding(TEXT, 'Two rooms\n'), 'pre-line')).toBe(false)
    expect(startsWithBreak(holding(TEXT, null), 'pre-line')).toBe(false)
    expect(startsWithBreak(holding(ELEMENT, '\n'), 'pre-line')).toBe(false)
    expect(startsWithBreak({ childNodes: [] }, 'pre-line')).toBe(false)
  })
})

describe('an empty line above the content of a table cell', () => {
  it('names the element and the style that keeps the break', () => {
    expect(findLeadingBreaks(note()).map((each: CandidateFinding): string => each.message)).toEqual([
      'an empty line above the content of a table cell, drawn for a line break of the markup under white-space ' +
        'pre-line; set the content right after the tag, or the style on the text alone: div.note',
    ])
  })

  it('is a rule of the resting scan', () => {
    expect(RESTING_ELEMENT_RULES).toContain('leading-break')
    expect(restingCandidates(note()).map(({ rule }: CandidateFinding): string => rule)).toEqual(['leading-break'])
  })

  it.each([
    ['that starts with its text', note({ startsWithBreak: false })],
    ['outside a table', note({}, { isTableCell: false })],
    ['that is hidden', note({ visibility: 'hidden' })],
    ['that is transparent', note({}, { opacity: 0 })],
    ['that draws no box', note({ rects: [] })],
  ])('passes an element %s', (_what: string, snapshot: LayoutSnapshot) => {
    expect(findLeadingBreaks(snapshot)).toEqual([])
  })
})
