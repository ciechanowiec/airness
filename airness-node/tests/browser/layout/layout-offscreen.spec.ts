import { describe, expect, it } from 'vitest'
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot.js'
import { findOffscreenText, type OffscreenFinding } from '@/browser/layout/layout-text.js'
import { LAYOUT_MINIMUM_GAP } from '@/settings.js'
import { layoutDefectsOf, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

// A phone, 390 by 844, holding a fixed panel with one line of text in it, each stated as the numbers the
// browser reports in document coordinates.

const BODY: LayoutNode = nodeOf({ index: 0, parent: -1, tag: 'body', label: 'body', rects: [rect(0, 0, 390, 2000)] })

interface PanelLayout {
  readonly panel?: Partial<LayoutNode>
  readonly text?: Partial<LayoutNode>
}

// A fixed panel 480px wide, wider than the phone, with a note whose text runs across it.
const panelPage = (layout: PanelLayout = {}): readonly LayoutNode[] => [
  BODY,
  nodeOf({
    index: 1,
    parent: 0,
    tag: 'div',
    label: 'div.notice',
    position: 'fixed',
    rects: [rect(0, 0, 480, 120)],
    clientWidth: 480,
    clientHeight: 120,
    ...layout.panel,
  }),
  nodeOf({
    index: 2,
    parent: 1,
    tag: 'p',
    label: 'p "Opening hours change on public holidays"',
    rects: [rect(16, 16, 464, 40)],
    textRects: [rect(16, 16, 460, 40)],
    clientWidth: 448,
    clientHeight: 24,
    ...layout.text,
  }),
]

const offscreenOf = (nodes: readonly LayoutNode[], fields: Partial<LayoutSnapshot> = {}): readonly string[] =>
  findOffscreenText({ ...snapshotOf(nodes), ...fields }).map(
    (finding: OffscreenFinding): string => `${finding.edge} ${finding.box.label} ${finding.node.label}`,
  )

describe('text in a fixed box past the edge of the viewport', () => {
  it('reports text a fixed panel wider than the screen carries past its right edge', () => {
    expect(layoutDefectsOf([snapshotOf(panelPage())], LAYOUT_MINIMUM_GAP)).toEqual([
      '[offscreen-text] /en/account/verify @390x844 (chromium, resting): text runs past the right edge of the ' +
        'viewport in a fixed box that cannot scroll to it (div.notice): p "Opening hours change on public holidays"',
    ])
  })

  it('reports text past the left edge, as a panel centred by a translate wider than the screen draws it', () => {
    expect(
      offscreenOf(
        panelPage({ panel: { rects: [rect(-45, 0, 435, 120)] }, text: { textRects: [rect(-29, 16, 380, 40)] } }),
      ),
    ).toEqual(['left div.notice p "Opening hours change on public holidays"'])
  })

  it('reports text of a dialog taller than the screen past its bottom edge', () => {
    const tall: readonly LayoutNode[] = panelPage({
      panel: { rects: [rect(0, 100, 390, 1000)] },
      text: { textRects: [rect(16, 900, 300, 924)] },
    })
    expect(offscreenOf(tall)).toEqual(['bottom div.notice p "Opening hours change on public holidays"'])
  })

  it('accepts text inside the screen', () => {
    expect(offscreenOf(panelPage({ text: { textRects: [rect(16, 16, 370, 40)] } }))).toEqual([])
  })

  it('accepts a single pixel past the edge, which is rounding', () => {
    expect(offscreenOf(panelPage({ text: { textRects: [rect(16, 16, 391, 40)] } }))).toEqual([])
  })

  it('accepts text a fixed panel lets its reader scroll to', () => {
    const scrolling: readonly LayoutNode[] = panelPage({
      panel: { rects: [rect(0, 0, 390, 400)], overflowY: 'auto', clientHeight: 400, scrollHeight: 900 },
      text: { textRects: [rect(16, 860, 300, 884)] },
    })
    expect(offscreenOf(scrolling)).toEqual([])
  })

  it('still reports what a scrolling panel itself carries past the screen', () => {
    const overhanging: readonly LayoutNode[] = panelPage({
      panel: { rects: [rect(0, 0, 390, 1200)], overflowY: 'auto', clientHeight: 1200, scrollHeight: 1600 },
      text: { textRects: [rect(16, 1000, 300, 1024)] },
    })
    expect(offscreenOf(overhanging)).toEqual(['bottom div.notice p "Opening hours change on public holidays"'])
  })

  it('ignores a drawer parked wholly outside the screen until it opens', () => {
    const parked: readonly LayoutNode[] = panelPage({
      panel: { rects: [rect(390, 0, 780, 844)] },
      text: { textRects: [rect(406, 16, 700, 40)] },
    })
    expect(offscreenOf(parked)).toEqual([])
  })

  it('measures against the viewport where the page was scrolled to', () => {
    const scrolled: readonly LayoutNode[] = panelPage({
      panel: { rects: [rect(0, 1000, 390, 1900)] },
      text: { textRects: [rect(16, 1800, 300, 1824)] },
    })
    expect(offscreenOf(scrolled, { scrollY: 1000 })).toEqual([])
    expect(offscreenOf(scrolled, { scrollY: 900 })).toEqual([
      'bottom div.notice p "Opening hours change on public holidays"',
    ])
  })

  it('judges text set in an absolute element inside the fixed box', () => {
    expect(offscreenOf(panelPage({ text: { position: 'absolute' } }))).toHaveLength(1)
  })

  it('reports text a fixed element sets itself', () => {
    const own: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        tag: 'p',
        label: 'p.toast',
        position: 'fixed',
        rects: [rect(200, 0, 500, 40)],
        textRects: [rect(208, 8, 480, 32)],
        clientWidth: 300,
        clientHeight: 40,
      }),
    ]
    expect(offscreenOf(own)).toEqual(['right p.toast p.toast'])
  })

  it('does not judge a sticky box, which stays in the flow a reader scrolls', () => {
    expect(offscreenOf(panelPage({ panel: { position: 'sticky' } }))).toEqual([])
  })

  it('does not judge a box fixed inside a transformed ancestor, which scrolls with the page', () => {
    const held: readonly LayoutNode[] = [{ ...BODY, transform: 'matrix(1, 0, 0, 1, 0, 0)' }, ...panelPage().slice(1)]
    expect(offscreenOf(held)).toEqual([])
  })

  it('ignores text hidden from assistive technology or made inert', () => {
    expect(offscreenOf(panelPage({ panel: { isAriaHidden: true } }))).toEqual([])
    expect(offscreenOf(panelPage({ panel: { isInert: true } }))).toEqual([])
  })

  it('honours an exemption on the fixed box', () => {
    const exempted: readonly LayoutNode[] = panelPage({
      panel: { exemption: 'offscreen-text', exemptionReason: 'a ticker that runs past the edge on purpose' },
    })
    expect(layoutDefectsOf([snapshotOf(exempted)], LAYOUT_MINIMUM_GAP)).toEqual([])
  })
})
