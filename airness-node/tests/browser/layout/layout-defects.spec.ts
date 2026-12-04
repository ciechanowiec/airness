import { describe, expect, it } from 'vitest'
import type { LayoutNode } from '@/browser/layout/layout-snapshot'
import {
  BODY,
  defectsOf,
  GREEN_BORDER,
  NO_BORDER,
  nodeOf,
  RED,
  rect,
  TINT,
  TRANSPARENT,
  WHITE,
} from '../../helpers/layout-fixture.js'
import { stacked, verifyPage } from '../../helpers/layout-pages.js'

// The rules judge a page as the browser reported it, so every case here is the numbers a real page
// produces: whole CSS pixels and computed style strings. The first case is the page that escaped
// every other gate - a confirmation notice and the button after it, rendered with no gap at all.
describe('the email confirmation page that escaped every other gate', () => {
  it('fails while the notice and the button touch', () => {
    expect(defectsOf(verifyPage(100))).toEqual([
      '[attached] /en/account/verify @390x844 (chromium, resting): ' +
        'touching boxes (gap 0px): div.notice.notice-success  <->  a.button "Sign in"',
    ])
  })

  it('passes once the parent lays its children out with a gap', () => {
    expect(defectsOf(verifyPage(116))).toEqual([])
  })
})

describe('what makes an element boxed', () => {
  it('leaves two siblings alone when neither paints anything', () => {
    expect(defectsOf(stacked({}, {}))).toEqual([])
  })

  it('reads a background the same as the one beneath it as no box at all', () => {
    expect(defectsOf(stacked({ backgroundColor: WHITE }, {}))).toEqual([])
  })

  it('treats a background image as a box whatever its colour', () => {
    expect(defectsOf(stacked({ backgroundImage: 'linear-gradient(red, blue)' }, {}))).toHaveLength(1)
  })

  it('reads a background clipped to the text as the text, however far its padding reaches', () => {
    // A gradient title whose padding reaches 6px past its line, above and below, to colour the marks over
    // and under its letters, and gives the room back with a negative margin: its box overlaps the next line.
    const title: Partial<LayoutNode> = {
      label: 'span.title',
      rects: [rect(0, -6, 200, 46)],
      textRects: [rect(0, 0, 160, 40)],
      backgroundImage: 'linear-gradient(90deg, rgb(255, 200, 0), rgb(255, 120, 0))',
    }
    const next: Partial<LayoutNode> = { label: 'p.date', textRects: [rect(0, 44, 120, 80)] }
    expect(defectsOf(stacked({ ...title, isBackgroundClippedToText: true }, next, 44))).toEqual([])
    expect(defectsOf(stacked(title, next, 44))).toHaveLength(1)
  })

  it('treats a shadow as a box', () => {
    expect(defectsOf(stacked({ boxShadow: 'rgba(0, 0, 0, 0.2) 0px 1px 3px 0px' }, {}))).toHaveLength(1)
  })

  it('counts a border only on the side that faces the neighbour', () => {
    const leftOnly: Partial<LayoutNode> = {
      borders: {
        top: NO_BORDER,
        right: NO_BORDER,
        bottom: NO_BORDER,
        left: GREEN_BORDER,
      },
    }
    const bottom: Partial<LayoutNode> = {
      borders: {
        top: NO_BORDER,
        right: NO_BORDER,
        bottom: GREEN_BORDER,
        left: NO_BORDER,
      },
    }
    expect([defectsOf(stacked(leftOnly, {})), defectsOf(stacked(bottom, {}))]).toEqual([
      [],
      ['[attached] /en/account/verify @390x844 (chromium, resting): touching boxes (gap 0px): div#n1  <->  div#n2'],
    ])
  })

  it('ignores a border drawn in a transparent colour or with no style', () => {
    const invisible: Partial<LayoutNode> = {
      borders: {
        top: NO_BORDER,
        right: NO_BORDER,
        bottom: { width: 2, style: 'solid', color: TRANSPARENT },
        left: NO_BORDER,
      },
    }
    expect(defectsOf(stacked(invisible, {}))).toEqual([])
  })

  it('compares a tinted box with its parent background, not with the page canvas', () => {
    const tinted: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        rects: [rect(0, 0, 200, 80)],
        backgroundColor: TINT,
      }),
      nodeOf({
        index: 2,
        parent: 1,
        rects: [rect(0, 0, 200, 40)],
        backgroundColor: TINT,
      }),
      nodeOf({ index: 3, parent: 1, rects: [rect(0, 40, 200, 80)] }),
    ]
    expect(defectsOf(tinted)).toEqual([])
  })
})

describe('how close is too close', () => {
  it('accepts a gap at the minimum', () => {
    expect(defectsOf(stacked({ backgroundColor: RED }, {}, 44))).toEqual([])
  })

  it('rejects a gap one pixel under it', () => {
    expect(defectsOf(stacked({ backgroundColor: RED }, {}, 43))).toEqual([
      '[attached] /en/account/verify @390x844 (chromium, resting): touching boxes (gap 3px): div#n1  <->  div#n2',
    ])
  })

  it('rejects the same gap under a stricter minimum a project declared', () => {
    expect(defectsOf(stacked({ backgroundColor: RED }, {}, 44), 8)).toHaveLength(1)
  })

  it('reports overlapping boxes as overlapping rather than as a gap', () => {
    expect(defectsOf(stacked({ backgroundColor: RED }, {}, 30))).toEqual([
      '[attached] /en/account/verify @390x844 (chromium, resting): overlapping boxes: div#n1  <->  div#n2',
    ])
  })

  it('judges side by side boxes along the horizontal axis', () => {
    const sideBySide: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        rects: [rect(0, 0, 100, 40)],
        backgroundColor: RED,
      }),
      nodeOf({
        index: 2,
        parent: 0,
        rects: [rect(102, 0, 200, 40)],
        backgroundColor: RED,
      }),
    ]
    expect(defectsOf(sideBySide)).toEqual([
      '[attached] /en/account/verify @390x844 (chromium, resting): touching boxes (gap 2px): div#n1  <->  div#n2',
    ])
  })

  // An inline link wrapped over two lines has a bounding box covering both lines. Judged on that box it
  // overlaps the code span after it; judged on its two fragments, which is what a reader sees, it does
  // not.
  it('measures an inline element by its line fragments, not by their bounding box', () => {
    const wrapped: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        tag: 'p',
        rects: [rect(0, 0, 300, 40)],
        textRects: [rect(0, 0, 40, 20)],
      }),
      nodeOf({
        index: 2,
        parent: 1,
        tag: 'a',
        display: 'inline',
        rects: [rect(40, 0, 300, 20), rect(0, 20, 120, 40)],
      }),
      nodeOf({
        index: 3,
        parent: 1,
        tag: 'code',
        display: 'inline',
        rects: [rect(130, 20, 180, 40)],
        backgroundColor: TINT,
      }),
    ]
    expect(defectsOf(wrapped)).toEqual([])
  })
})
