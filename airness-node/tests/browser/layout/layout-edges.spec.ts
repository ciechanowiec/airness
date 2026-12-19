import { describe, expect, it } from 'vitest'
import { findRoundedEdges } from '@/browser/layout/layout-edges'
import type { LayoutBorder, LayoutCorners, LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, NO_BORDER, nodeOf, rect, snapshotOf, WHITE } from '../../helpers/layout-fixture.js'

const HAIRLINE: LayoutBorder = { width: 1, style: 'solid', color: 'rgb(211, 208, 199)' }
const STRIPE: LayoutBorder = { width: 4, style: 'solid', color: 'rgb(37, 99, 235)' }
const ROUNDED: LayoutCorners = { topLeft: 8, topRight: 8, bottomRight: 8, bottomLeft: 8 }
const SQUARE: LayoutCorners = { topLeft: 0, topRight: 0, bottomRight: 0, bottomLeft: 0 }

const box = (fields: Partial<LayoutNode>): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({
      index: 1,
      parent: 0,
      label: 'div.card',
      rects: [rect(10, 10, 300, 80)],
      backgroundColor: WHITE,
      corners: ROUNDED,
      ...fields,
    }),
  ])

const shown = (snapshot: LayoutSnapshot): readonly string[] =>
  findRoundedEdges(snapshot).map((candidate: CandidateFinding): string => candidate.message)

const message = (side: string): string =>
  `a thick ${side} edge bends around the rounded corners of its box into a bracket; ` +
  'mark it by a dot, an icon or a tint instead: div.card'

describe('a thick edge on one side of a rounded box', () => {
  it('reports a thick left border beside hairlines', () => {
    expect(shown(box({ borders: { top: HAIRLINE, right: HAIRLINE, bottom: HAIRLINE, left: STRIPE } }))).toEqual([
      message('left'),
    ])
  })

  it('reports a thick top border on a box with no other border', () => {
    expect(shown(box({ borders: { top: STRIPE, right: NO_BORDER, bottom: NO_BORDER, left: NO_BORDER } }))).toEqual([
      message('top'),
    ])
  })

  it.each([
    ['rgb(37, 99, 235) 4px 0px 0px 0px inset', 'left'],
    ['inset -3px 0px 0px 0px rgb(37, 99, 235)', 'right'],
    ['rgb(37, 99, 235) 0px 4px 0px 0px inset', 'top'],
    ['rgba(0, 0, 0, 0.1) 0px 1px 2px 0px, rgb(220, 38, 38) 0px -4px 0px 0px inset', 'bottom'],
  ])('reports the stripe the inset shadow %s draws on the %s', (boxShadow: string, side: string) => {
    expect(shown(box({ boxShadow }))).toEqual([message(side)])
  })

  it.each([
    ['a frame of even width', { borders: { top: STRIPE, right: STRIPE, bottom: STRIPE, left: STRIPE } }],
    ['stripes on two sides', { borders: { top: NO_BORDER, right: STRIPE, bottom: NO_BORDER, left: STRIPE } }],
    [
      'a thick side meeting square corners',
      { borders: { top: NO_BORDER, right: NO_BORDER, bottom: NO_BORDER, left: STRIPE }, corners: SQUARE },
    ],
    [
      'a thick side with one square corner',
      {
        borders: { top: NO_BORDER, right: NO_BORDER, bottom: NO_BORDER, left: STRIPE },
        corners: { ...ROUNDED, bottomLeft: 0 },
      },
    ],
    [
      'a 1px border one pixel wider than nothing',
      { borders: { top: NO_BORDER, right: NO_BORDER, bottom: NO_BORDER, left: HAIRLINE } },
    ],
    ['an inset ring on every side', { boxShadow: 'rgb(37, 99, 235) 0px 0px 0px 2px inset' }],
    [
      'inset stripes on all four sides',
      {
        boxShadow:
          'rgb(37, 99, 235) 2px 0px 0px 0px inset, rgb(37, 99, 235) -2px 0px 0px 0px inset, ' +
          'rgb(37, 99, 235) 0px 2px 0px 0px inset, rgb(37, 99, 235) 0px -2px 0px 0px inset',
      },
    ],
    ['a blurred inner shadow', { boxShadow: 'rgba(23, 23, 26, 0.03) 0px 1px 1px 0px inset' }],
    ['a transparent stripe', { boxShadow: 'rgba(0, 0, 0, 0) 4px 0px 0px 0px inset' }],
    ['an outer shadow', { boxShadow: 'rgb(37, 99, 235) 4px 0px 0px 0px' }],
    [
      'a dashed stripe of no colour',
      { borders: { top: NO_BORDER, right: NO_BORDER, bottom: NO_BORDER, left: { ...STRIPE, color: 'transparent' } } },
    ],
  ])('passes %s', (_: string, fields: Partial<LayoutNode>) => {
    expect(shown(box(fields))).toEqual([])
  })

  it('leaves a box no reader sees alone', () => {
    expect(
      shown(
        box({ borders: { top: NO_BORDER, right: NO_BORDER, bottom: NO_BORDER, left: STRIPE }, visibility: 'hidden' }),
      ),
    ).toEqual([])
  })

  it('is one of the resting scan rules', () => {
    expect(
      restingCandidates(box({ borders: { top: NO_BORDER, right: NO_BORDER, bottom: NO_BORDER, left: STRIPE } })).map(
        (candidate: CandidateFinding): string => candidate.rule,
      ),
    ).toContain('rounded-edge')
  })
})
