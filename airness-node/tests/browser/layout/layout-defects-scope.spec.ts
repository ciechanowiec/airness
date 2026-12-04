// What the layout rules leave uncompared, the viewports a scan runs at, the colours they read and the key that
// follows an element across viewports, each stated as the numbers a real page produces.
import { describe, expect, it } from 'vitest'
import { layoutViewportsWith } from '@/browser/layout/layout-defects'
import { hasBorderOn, keyOf, type LayoutNode, type LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { Viewport } from '@/browser/scan/browser-findings'
import { BASELINE_VIEWPORTS } from '@/browser/scan/browser-viewports'
import { LAYOUT_MINIMUM_GAP } from '@/settings'
import {
  BODY,
  defectsOf,
  GREEN_BORDER,
  layoutDefectsOf,
  NO_BORDER,
  nodeOf,
  RED,
  rect,
  snapshotOf,
  TINT,
} from '../../helpers/layout-fixture.js'
import { stacked, verifyPage } from '../../helpers/layout-pages.js'

const touchingRed = (second: Partial<LayoutNode>): readonly LayoutNode[] => stacked({ backgroundColor: RED }, second)

// A card whose blurb scrolls inside an area that ends at 150, above a legend boxed from 160.
const card = (overflowY: string): readonly LayoutNode[] => [
  BODY,
  nodeOf({
    index: 1,
    parent: 0,
    rects: [rect(0, 0, 200, 200)],
    backgroundColor: TINT,
  }),
  nodeOf({ index: 2, parent: 1, rects: [rect(0, 10, 200, 150)], overflowY }),
  nodeOf({
    index: 3,
    parent: 2,
    tag: 'p',
    label: 'p.blurb',
    rects: [rect(10, 10, 190, 230)],
    textRects: [rect(10, 10, 190, 230)],
  }),
  nodeOf({
    index: 4,
    parent: 1,
    label: 'div.legend',
    rects: [rect(0, 160, 200, 190)],
    backgroundColor: RED,
  }),
]

// A table whose cells draw the rule between its rows.
const ruled: Partial<LayoutNode> = {
  borders: {
    top: NO_BORDER,
    right: NO_BORDER,
    bottom: GREEN_BORDER,
    left: NO_BORDER,
  },
}
const ruledTable: readonly LayoutNode[] = [
  BODY,
  nodeOf({
    index: 1,
    parent: 0,
    tag: 'table',
    display: 'table',
    rects: [rect(0, 0, 200, 80)],
  }),
  nodeOf({
    index: 2,
    parent: 1,
    tag: 'tbody',
    display: 'table-row-group',
    rects: [rect(0, 0, 200, 80)],
  }),
  nodeOf({
    index: 3,
    parent: 2,
    tag: 'tr',
    display: 'table-row',
    rects: [rect(0, 0, 200, 40)],
  }),
  nodeOf({
    index: 4,
    parent: 3,
    tag: 'td',
    display: 'table-cell',
    rects: [rect(0, 0, 200, 40)],
    ...ruled,
  }),
  nodeOf({
    index: 5,
    parent: 2,
    tag: 'tr',
    display: 'table-row',
    rects: [rect(0, 40, 200, 80)],
  }),
  nodeOf({
    index: 6,
    parent: 5,
    tag: 'td',
    display: 'table-cell',
    rects: [rect(0, 40, 200, 80)],
    ...ruled,
  }),
]

describe('what is not compared', () => {
  // Rows paint nothing, so without this every cell would be compared with the cell below it, and each
  // would fail on the rule the table draws between them.
  it('leaves the rows and cells of a table to the table', () => {
    expect(defectsOf(ruledTable)).toEqual([])
  })

  it('still compares the content inside one table cell', () => {
    const cell: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        tag: 'td',
        display: 'table-cell',
        rects: [rect(0, 0, 200, 80)],
      }),
      nodeOf({
        index: 2,
        parent: 1,
        rects: [rect(0, 0, 200, 40)],
        backgroundColor: RED,
      }),
      nodeOf({ index: 3, parent: 1, rects: [rect(0, 40, 200, 80)] }),
    ]
    expect(defectsOf(cell)).toEqual([
      '[attached] /en/account/verify @390x844 (chromium, resting): touching boxes (gap 0px): div#n2  <->  div#n3',
    ])
  })

  it('skips a sibling hidden from assistive technology as decoration', () => {
    expect(defectsOf(touchingRed({ isAriaHidden: true }))).toEqual([])
  })

  it('skips an absolutely positioned layer', () => {
    expect(defectsOf(touchingRed({ position: 'absolute' }))).toEqual([])
  })

  it('skips a fixed layer', () => {
    expect(defectsOf(touchingRed({ position: 'fixed' }))).toEqual([])
  })

  it('skips a rotated sibling, whose upright bounding box is larger than the card it paints', () => {
    expect(defectsOf(touchingRed({ rotate: '4deg' }))).toEqual([])
    expect(defectsOf(touchingRed({ transform: 'matrix(1, 0, 0.2, 1, 0, 0)' }))).toEqual([])
    expect(defectsOf(touchingRed({ transform: 'matrix(1, 0, 0, 1, 0, 8)' }))).toHaveLength(1)
  })

  it('measures what a scroll area shows, not the content scrolled out of sight', () => {
    expect(defectsOf(card('auto'))).toEqual([])
    expect(defectsOf(card('visible'))).toEqual([
      '[attached] /en/account/verify @390x844 (chromium, resting): overlapping boxes: p.blurb  <->  div.legend',
    ])
  })

  it('skips an invisible sibling', () => {
    expect(defectsOf(touchingRed({ visibility: 'hidden' }))).toEqual([])
  })

  it('skips a sibling with no size', () => {
    expect(defectsOf(touchingRed({ rects: [rect(0, 40, 200, 40)] }))).toEqual([])
  })

  it('looks through display: contents to the children it lays out', () => {
    const contents: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        rects: [rect(0, 0, 200, 40)],
        backgroundColor: RED,
      }),
      nodeOf({
        index: 2,
        parent: 0,
        display: 'contents',
        backgroundColor: TINT,
      }),
      nodeOf({ index: 3, parent: 2, rects: [rect(0, 40, 200, 80)] }),
    ]
    expect(defectsOf(contents)).toEqual([
      '[attached] /en/account/verify @390x844 (chromium, resting): touching boxes (gap 0px): div#n1  <->  div#n3',
    ])
  })

  it('does not look through a wrapper that carries text of its own', () => {
    const textual: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        rects: [rect(0, 0, 200, 40)],
        backgroundColor: RED,
      }),
      nodeOf({
        index: 2,
        parent: 0,
        tag: 'p',
        rects: [rect(0, 60, 200, 100)],
        textRects: [rect(0, 60, 80, 80)],
      }),
      nodeOf({
        index: 3,
        parent: 2,
        tag: 'a',
        rects: [rect(80, 60, 120, 80)],
        backgroundColor: TINT,
      }),
    ]
    expect(defectsOf(textual)).toEqual([])
  })
})

const widthsOf = (viewports: readonly Viewport[]): readonly number[] =>
  viewports.map((viewport: Viewport): number => viewport.width)

describe('the viewports a scan runs at', () => {
  it('keeps every baseline width when a project adds its own', () => {
    expect(widthsOf(layoutViewportsWith([{ width: 1366, height: 768 }]))).toEqual([
      ...widthsOf(BASELINE_VIEWPORTS),
      1366,
    ])
  })

  it('measures a viewport a project repeats only once', () => {
    expect(widthsOf(layoutViewportsWith([{ width: 390, height: 844 }]))).toEqual(widthsOf(BASELINE_VIEWPORTS))
  })

  it('reports a defect at each viewport it appears at', () => {
    const phone: LayoutSnapshot = snapshotOf(verifyPage(100))
    const desktop: LayoutSnapshot = snapshotOf(verifyPage(100), {
      width: 1280,
      height: 800,
    })
    expect(
      layoutDefectsOf([phone, desktop], LAYOUT_MINIMUM_GAP).map((line: string): string => line.split(':', 1)[0] ?? ''),
    ).toEqual([
      '[attached] /en/account/verify @390x844 (chromium, resting)',
      '[attached] /en/account/verify @1280x800 (chromium, resting)',
    ])
  })
})

describe('reading computed colours', () => {
  it.each([
    ['transparent', false],
    ['', false],
    ['rgba(0, 0, 0, 0)', false],
    ['color(srgb 1 0 0 / 0)', false],
    ['rgba(0, 0, 0, 0.5)', true],
    ['rgb(220, 38, 38)', true],
    ['oklch(0.6 0.2 30 / 50%)', true],
  ])('reads %j as visible: %s', (color: string, isVisible: boolean) => {
    // A drawn border is visible exactly when its colour is.
    const bordered: LayoutNode = nodeOf({
      index: 1,
      parent: 0,
      borders: { top: { ...GREEN_BORDER, color }, right: NO_BORDER, bottom: NO_BORDER, left: NO_BORDER },
    })
    expect(hasBorderOn(bordered, 'top')).toBe(isVisible)
  })
})

describe('the key that follows an element across viewports', () => {
  it('names each ancestor by its tag and its position among its siblings', () => {
    const snapshot: LayoutSnapshot = snapshotOf(verifyPage(100))
    const button: LayoutNode | undefined = snapshot.nodes[7]
    expect(button === undefined ? '' : keyOf(snapshot, button)).toBe('body/div:0/p:2/a:0')
  })
})
