// How the touching-box rule judges a sticky box: where the flow lays it, not where it stuck once a pass scrolled.
import { describe, expect, it } from 'vitest'
import { type BoxFinding, findTouchingBoxes } from '@/browser/layout/layout-boxes'
import type { LayoutNode, LayoutOffset, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import { inFlowSnapshot } from '@/browser/layout/layout-stuck'
import { LAYOUT_MINIMUM_GAP } from '@/settings'
import { nodeOf, rect, snapshotOf, TINT } from '../../helpers/layout-fixture.js'

const NAVY: string = 'rgb(30, 58, 138)'

const STILL: LayoutOffset = { x: 0, y: 0 }

// A page scrolled 1200px down. The site header's place in the flow is 16 to 64, the hero below it starts at
// `heroTop`, and the header, sticking at the top, is measured where it stands: 1200 to 1248, over the hero.
const SCROLLED: number = 1200
const HEADER_TOP: number = 16
const STUCK: LayoutOffset = { x: 0, y: SCROLLED - HEADER_TOP }

const page = (...nodes: readonly LayoutNode[]): LayoutSnapshot =>
  snapshotOf([nodeOf({ index: 0, parent: -1, tag: 'body', label: 'body', rects: [rect(0, 0, 390, 2400)] }), ...nodes])

const header = (stuckOffset: LayoutOffset, fields: Partial<LayoutNode> = {}): LayoutNode =>
  nodeOf({
    index: 1,
    parent: 0,
    tag: 'header',
    label: 'header.site',
    position: 'sticky',
    insets: { top: 0, right: undefined, bottom: undefined, left: undefined },
    rects: [rect(16, HEADER_TOP + stuckOffset.y, 374, 64 + stuckOffset.y)],
    backgroundColor: NAVY,
    stuckOffset,
    ...fields,
  })

const hero = (index: number, top: number): LayoutNode =>
  nodeOf({ index, parent: 0, label: 'div.hero', rects: [rect(16, top, 374, top + 1600)], backgroundColor: TINT })

const pairs = (snapshot: LayoutSnapshot): readonly string[] =>
  findTouchingBoxes(snapshot, LAYOUT_MINIMUM_GAP).map(
    (finding: BoxFinding): string => `${finding.first.label} | ${finding.second.label}`,
  )

describe('a sticky box that stuck as the page scrolled', () => {
  it('is not reported over the content it stuck above', () => {
    expect(pairs(page(header(STUCK), hero(2, 80)))).toEqual([])
  })

  it('would be, were it judged where it stands, so the case reaches the rule', () => {
    const standing: LayoutNode = header(STILL, { rects: [rect(16, SCROLLED, 374, SCROLLED + 48)] })
    expect(pairs(page(standing, hero(2, 80)))).toEqual(['header.site | div.hero'])
  })

  it('is still reported when its place in the flow touches its neighbour', () => {
    expect(pairs(page(header(STUCK), hero(2, 64)))).toEqual(['header.site | div.hero'])
  })

  it('is reported at rest, unscrolled, when it touches its neighbour', () => {
    expect(pairs(page(header(STILL), hero(2, 64)))).toEqual(['header.site | div.hero'])
  })

  it('is moved back up when it sticks at the bottom, as a bar stuck at the foot of the screen before any scroll', () => {
    // A list running past the fold, and a bar whose place is after it, at 2016, held at the foot of an 844px screen.
    const list: LayoutNode = nodeOf({ index: 1, parent: 0, label: 'ul.results', rects: [rect(16, 16, 374, 2000)] })
    const bar: LayoutNode = nodeOf({
      index: 2,
      parent: 0,
      label: 'div.actions',
      position: 'sticky',
      insets: { top: undefined, right: undefined, bottom: 0, left: undefined },
      rects: [rect(16, 780, 374, 828)],
      backgroundColor: NAVY,
      stuckOffset: { x: 0, y: 780 - 2016 },
    })
    expect(pairs(page({ ...list, backgroundColor: TINT }, bar))).toEqual([])
  })

  it('is moved back along the row when it sticks at the start or the end of one', () => {
    // A row scrolled 300px to the side: its pinned label stuck at the left edge, over the second cell.
    const label = (left: number, stuckOffset: LayoutOffset, insets: LayoutNode['insets']): LayoutNode =>
      nodeOf({
        index: 1,
        parent: 0,
        label: 'th.team',
        position: 'sticky',
        insets,
        rects: [rect(left, 16, left + 80, 64)],
        backgroundColor: NAVY,
        stuckOffset,
      })
    const cell = (index: number, left: number): LayoutNode =>
      nodeOf({
        index,
        parent: 0,
        label: `td.c${String(index)}`,
        rects: [rect(left, 16, left + 160, 64)],
        backgroundColor: TINT,
      })
    const atStart: LayoutNode = label(
      16,
      { x: 300, y: 0 },
      { top: undefined, right: undefined, bottom: undefined, left: 0 },
    )
    expect(pairs(page(atStart, cell(2, -196), cell(3, 40)))).toEqual([])
    const atEnd: LayoutNode = label(
      294,
      { x: -300, y: 0 },
      { top: undefined, right: 0, bottom: undefined, left: undefined },
    )
    expect(pairs(page(atEnd, cell(2, 374), cell(3, 200)))).toEqual([])
  })

  it('carries what it holds back with it when it paints nothing of its own', () => {
    // A transparent sticky wrapper, looked through, so the header it holds is compared with the hero.
    const wrapper: LayoutNode = header(STUCK, { tag: 'div', label: 'div.pin', backgroundColor: 'rgba(0, 0, 0, 0)' })
    const inner: LayoutNode = nodeOf({
      index: 2,
      parent: 1,
      tag: 'header',
      label: 'header.site',
      rects: wrapper.rects,
      backgroundColor: NAVY,
    })
    expect(pairs(page(wrapper, inner, hero(3, 80)))).toEqual([])
  })

  it('adds the offsets of every sticky box around it', () => {
    const outer: LayoutNode = header(
      { x: 0, y: 100 },
      { tag: 'div', label: 'div.pin', backgroundColor: 'rgba(0, 0, 0, 0)' },
    )
    const inner: LayoutNode = header(
      { x: 0, y: STUCK.y - 100 },
      { index: 2, parent: 1, rects: [rect(16, SCROLLED, 374, SCROLLED + 48)] },
    )
    expect(pairs(page({ ...outer, rects: inner.rects }, inner, hero(3, 80)))).toEqual([])
  })

  it('keeps the boxes it holds judged against each other', () => {
    const logo: LayoutNode = nodeOf({
      index: 2,
      parent: 1,
      label: 'a.logo',
      rects: [rect(24, SCROLLED + 8, 120, SCROLLED + 40)],
      backgroundColor: TINT,
    })
    const menu: LayoutNode = nodeOf({
      index: 3,
      parent: 1,
      label: 'button.menu',
      rects: [rect(120, SCROLLED + 8, 200, SCROLLED + 40)],
      backgroundColor: TINT,
    })
    expect(pairs(page(header(STUCK), logo, menu, hero(4, 80)))).toEqual(['a.logo | button.menu'])
  })
})

describe('the page as the flow lays it', () => {
  it('is the measured page itself when no box has stuck', () => {
    const measured: LayoutSnapshot = page(header(STILL), hero(2, 80))
    expect(inFlowSnapshot(measured)).toBe(measured)
  })
})
