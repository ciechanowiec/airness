// Text that collides with other text and text an ancestor or its own box cuts off, each stated as the numbers
// the browser reports.
import { describe, expect, it } from 'vitest'
import type { LayoutNode } from '@/browser/layout/layout-snapshot.js'
import { rect } from '../../helpers/layout-fixture.js'
import { BODY, defectsOf, nodeOf } from '../../helpers/layout-text-page.js'

// A heading pulled up over the paragraph beneath it by a negative margin: the two text runs share
// `overlap` pixel rows.
const collidingText = (overlap: number, second: Partial<LayoutNode> = {}): readonly LayoutNode[] => [
  BODY,
  nodeOf({
    index: 1,
    parent: 0,
    tag: 'h2',
    label: 'h2 "Results"',
    rects: [rect(0, 0, 300, 30)],
    textRects: [rect(0, 0, 120, 30)],
  }),
  nodeOf({
    index: 2,
    parent: 0,
    label: 'p "Saturday fixtures"',
    rects: [rect(0, 30 - overlap, 300, 60 - overlap)],
    textRects: [rect(0, 30 - overlap, 200, 50 - overlap)],
    ...second,
  }),
]

describe('text that overlaps other text', () => {
  it('fails when two runs of text share more than one pixel row', () => {
    expect(defectsOf(collidingText(8))).toEqual([
      '[text-overlap] /news @390x844 (chromium, resting): overlapping text: h2 "Results"  <->  p "Saturday fixtures"',
    ])
  })

  it('accepts a single shared row, which is rounding rather than a collision', () => {
    expect(defectsOf(collidingText(1))).toEqual([])
  })

  it('accepts text inside the element whose own text it sits beside', () => {
    const nested: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        rects: [rect(0, 0, 300, 30)],
        textRects: [rect(0, 0, 120, 30)],
      }),
      nodeOf({
        index: 2,
        parent: 1,
        tag: 'strong',
        rects: [rect(60, 0, 120, 30)],
        textRects: [rect(60, 0, 120, 30)],
      }),
    ]
    expect(defectsOf(nested)).toEqual([])
  })

  it('ignores text hidden from assistive technology', () => {
    expect(defectsOf(collidingText(8, { isAriaHidden: true }))).toEqual([])
  })

  it('ignores text clipped away as visually hidden', () => {
    expect(defectsOf(collidingText(8, { isClipped: true }))).toEqual([])
  })

  it('ignores text that is not visible', () => {
    expect(defectsOf(collidingText(8, { visibility: 'hidden' }))).toEqual([])
  })

  it('ignores the value a form control draws for itself', () => {
    expect(defectsOf(collidingText(8, { tag: 'textarea' }))).toEqual([])
  })
})

const OVERLAP: string =
  '[text-overlap] /news @390x844 (chromium, resting): overlapping text: h2 "Results"  <->  p "Saturday fixtures"'

describe('text in a rotated or skewed subtree', () => {
  it('ignores text whose own transform turns it, as a card dealt at an angle is', () => {
    expect(
      defectsOf(
        collidingText(8, {
          transform: 'matrix(0.995, 0.0998, -0.0998, 0.995, 0, 0)',
        }),
      ),
    ).toEqual([])
  })

  it('ignores text turned by the individual rotate property', () => {
    expect(defectsOf(collidingText(8, { rotate: '3deg' }))).toEqual([])
  })

  it('ignores text inside a turned ancestor', () => {
    const [body, heading, paragraph] = collidingText(8, {
      parent: 3,
      index: 2,
    })
    const card: LayoutNode = nodeOf({
      index: 3,
      parent: 0,
      rects: [rect(0, 0, 300, 80)],
      rotate: '-2deg',
    })
    expect(defectsOf([body as LayoutNode, heading as LayoutNode, paragraph as LayoutNode, card])).toEqual([])
  })

  it('still judges text that is only scaled, moved or turned by zero', () => {
    expect(defectsOf(collidingText(8, { transform: 'matrix(1.5, 0, 0, 1.5, 10, 4)' }))).toEqual([OVERLAP])
    expect(
      defectsOf(
        collidingText(8, {
          transform: 'matrix3d(1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 5, 5, 0, 1)',
        }),
      ),
    ).toEqual([OVERLAP])
    expect(defectsOf(collidingText(8, { rotate: '0deg' }))).toEqual([OVERLAP])
  })
})

// A blurb in a scroll area that ends at 60px, above a legend at 62px. The blurb's text runs on to 100px,
// out of sight until the area is scrolled.
const scrolledBlurb = (scroller: Partial<LayoutNode>, blurb: Partial<LayoutNode> = {}): readonly LayoutNode[] => [
  BODY,
  nodeOf({
    index: 1,
    parent: 0,
    label: 'div.blurb-scroller',
    rects: [rect(0, 0, 300, 60)],
    overflowY: 'auto',
    ...scroller,
  }),
  nodeOf({
    index: 2,
    parent: 1,
    label: 'p "Saturday fixtures"',
    rects: [rect(0, 0, 300, 100)],
    textRects: [rect(0, 0, 280, 100)],
    ...blurb,
  }),
  nodeOf({
    index: 3,
    parent: 0,
    label: 'p.legend "Legend"',
    rects: [rect(0, 62, 300, 80)],
    textRects: [rect(0, 62, 100, 80)],
  }),
]

describe('text cut off by an ancestor that clips it', () => {
  it('ignores the part of the text a scroll area keeps out of sight', () => {
    expect(defectsOf(scrolledBlurb({}))).toEqual([])
  })

  it('still reports the overlap when the area lets its content overflow', () => {
    expect(defectsOf(scrolledBlurb({ overflowY: 'visible' }))).toEqual([
      '[text-overlap] /news @390x844 (chromium, resting): overlapping text: ' +
        'p "Saturday fixtures"  <->  p.legend "Legend"',
    ])
  })

  it('clips only along the axis the area clips', () => {
    expect(defectsOf(scrolledBlurb({ overflowX: 'hidden', overflowY: 'visible' }))).toHaveLength(1)
  })

  it('does not clip absolute text by a static ancestor below its containing block', () => {
    expect(defectsOf(scrolledBlurb({}, { position: 'absolute' }))).toHaveLength(1)
    expect(defectsOf(scrolledBlurb({ position: 'relative' }, { position: 'absolute' }))).toEqual([])
  })

  it('does not clip fixed text at all', () => {
    expect(defectsOf(scrolledBlurb({ position: 'relative' }, { position: 'fixed' }))).toHaveLength(1)
  })
})

// An address cut off with an ellipsis in a 112px column, beside a role chip from 124px. Its text runs on
// to 200px, hidden by its own box, so only its first 112px are drawn.
const truncatedAddress = (address: Partial<LayoutNode>): readonly LayoutNode[] => [
  BODY,
  nodeOf({
    index: 1,
    parent: 0,
    tag: 'span',
    label: 'span "ada@example.org"',
    rects: [rect(0, 0, 112, 20)],
    textRects: [rect(0, 0, 200, 20)],
    overflowX: 'hidden',
    textOverflow: 'ellipsis',
    title: 'ada@example.org',
    ...address,
  }),
  nodeOf({
    index: 2,
    parent: 0,
    tag: 'span',
    label: 'span.chip "Administrator"',
    rects: [rect(124, 0, 230, 20)],
    textRects: [rect(132, 0, 222, 20)],
  }),
]

describe('text cut off by its own box', () => {
  it('ignores the part of the text an ellipsis hides', () => {
    expect(defectsOf(truncatedAddress({}))).toEqual([])
  })

  it('ignores the part of the text a box clips with overflow: clip', () => {
    expect(defectsOf(truncatedAddress({ overflowX: 'clip' }))).toEqual([])
  })

  it('ignores the part of the text a line clamp hides', () => {
    expect(defectsOf(truncatedAddress({ textOverflow: 'clip', lineClamp: '1' }))).toEqual([])
  })

  it('still reports the overlap when the box lets its text overflow', () => {
    expect(defectsOf(truncatedAddress({ overflowX: 'visible', textOverflow: 'clip' }))).toEqual([
      '[text-overlap] /news @390x844 (chromium, resting): overlapping text: ' +
        'span "ada@example.org"  <->  span.chip "Administrator"',
    ])
  })

  it('clips only along the axis the box clips', () => {
    expect(defectsOf(truncatedAddress({ overflowX: 'visible', overflowY: 'hidden' }))).toHaveLength(1)
  })
})
