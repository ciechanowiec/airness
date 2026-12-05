import { describe, expect, it } from 'vitest'
import { judgeLayout } from '@/browser/layout/layout-defects'
import { findSeeThroughPins } from '@/browser/layout/layout-pinned'
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { staleExemptions } from '@/browser/scan/browser-exemptions'
import { type BrowserFinding, type FindingPlace, findingLine } from '@/browser/scan/browser-findings'
import { LAYOUT_MINIMUM_GAP } from '@/settings'
import { nodeOf, rect, snapshotOf, TRANSPARENT, WHITE } from '../../helpers/layout-fixture'

// A phone, 390 by 844, whose pinned boxes set text over content, each stated as the numbers the browser reports in
// document coordinates: a stock ledger wider than the screen with its first column stuck at the left, and a page
// taller than the screen with a header stuck at the top.

const SEE_THROUGH: string = 'rgba(240, 244, 255, 0.45)'
const LONG_PAGE: number = 2000
const NO_INSETS: LayoutNode['insets'] = { top: undefined, right: undefined, bottom: undefined, left: undefined }

const pinnedAt = (side: keyof LayoutNode['insets']): LayoutNode['insets'] => ({ ...NO_INSETS, [side]: 0 })

const messagesOf = (nodes: readonly LayoutNode[], fields: Partial<LayoutSnapshot> = {}): readonly string[] =>
  findSeeThroughPins({ ...snapshotOf(nodes), ...fields }).map(
    (finding: CandidateFinding): string => `${finding.subjects[0]?.label ?? ''}: ${finding.message}`,
  )

// The body of a page as tall as `height`.
const bodyOf = (height: number): LayoutNode =>
  nodeOf({ index: 0, parent: -1, tag: 'body', label: 'body', rects: [rect(0, 0, 390, height)] })

interface LedgerLayout {
  readonly scroller?: Partial<LayoutNode>
  readonly pinned?: Partial<LayoutNode>
}

// A ledger 900px wide in a scroller as wide as the phone, whose row holds a pinned name and a count to its right.
const ledger = (layout: LedgerLayout = {}): readonly LayoutNode[] => [
  bodyOf(844),
  nodeOf({
    index: 1,
    parent: 0,
    label: 'div.ledger-scroll',
    overflowX: 'auto',
    overflowY: 'hidden',
    rects: [rect(0, 0, 390, 200)],
    scrollWidth: 900,
    clientWidth: 390,
    scrollHeight: 200,
    clientHeight: 200,
    ...layout.scroller,
  }),
  nodeOf({ index: 2, parent: 1, tag: 'table', label: 'table', rects: [rect(0, 0, 900, 200)] }),
  nodeOf({ index: 3, parent: 2, tag: 'tr', label: 'tr', rects: [rect(0, 0, 900, 40)] }),
  nodeOf({
    index: 4,
    parent: 3,
    tag: 'th',
    label: 'th "Steel bolts"',
    position: 'sticky',
    insets: pinnedAt('left'),
    backgroundColor: SEE_THROUGH,
    rects: [rect(0, 0, 120, 40)],
    textRects: [rect(8, 10, 100, 30)],
    ...layout.pinned,
  }),
  nodeOf({
    index: 5,
    parent: 3,
    tag: 'td',
    label: 'td "1200"',
    rects: [rect(120, 0, 240, 40)],
    textRects: [rect(130, 10, 200, 30)],
  }),
]

interface PageLayout {
  readonly header?: Partial<LayoutNode>
  readonly note?: Partial<LayoutNode>
}

// A page taller than the phone whose header sticks at the top over a note further down.
const headedPage = (layout: PageLayout = {}): readonly LayoutNode[] => [
  bodyOf(LONG_PAGE),
  nodeOf({
    index: 1,
    parent: 0,
    tag: 'header',
    label: 'header "Inventory"',
    position: 'sticky',
    insets: pinnedAt('top'),
    backgroundColor: SEE_THROUGH,
    rects: [rect(0, 0, 390, 60)],
    textRects: [rect(16, 20, 200, 40)],
    ...layout.header,
  }),
  nodeOf({ index: 2, parent: 0, tag: 'main', label: 'main', rects: [rect(0, 60, 390, LONG_PAGE)] }),
  nodeOf({
    index: 3,
    parent: 2,
    tag: 'p',
    label: 'p "Stock is counted every Monday."',
    rects: [rect(16, 80, 374, 120)],
    textRects: [rect(16, 80, 300, 120)],
    ...layout.note,
  }),
]

const LONG: Partial<LayoutSnapshot> = { scrollHeight: LONG_PAGE }

const REPAIR: string =
  'give it an opaque background-color, lay a tint over an opaque colour as a background image, or set a ' +
  'backdrop-filter where the see-through is meant'

describe('a pinned box whose ground lets what scrolls beneath it show through', () => {
  it('reports a sticky first column of a ledger over the counts that scroll beneath it', () => {
    expect(messagesOf(ledger())).toEqual([
      'th "Steel bolts": th "Steel bolts" stays pinned while td "1200" passes beneath it as div.ledger-scroll ' +
        `scrolls, and its ground (background-color ${SEE_THROUGH}) lets that show through its text; ${REPAIR}`,
    ])
  })

  it('reports a ground of partial alpha in each spelling a browser computes, and no ground at all', () => {
    for (const ground of ['rgb(240 244 255 / 45%)', 'color(srgb 0.94 0.96 1 / 0.45)', 'rgba(240, 244, 255, 0.45)']) {
      expect(messagesOf(ledger({ pinned: { backgroundColor: ground } }))).toHaveLength(1)
    }
    expect(messagesOf(ledger({ pinned: { backgroundColor: TRANSPARENT } }))[0]).toContain('(no background)')
  })

  it('reports a sticky header over the page that scrolls beneath it', () => {
    expect(messagesOf(headedPage(), LONG)).toEqual([
      'header "Inventory": header "Inventory" stays pinned while p "Stock is counted every Monday." passes ' +
        `beneath it as the page scrolls, and its ground (background-color ${SEE_THROUGH}) lets that show through ` +
        `its text; ${REPAIR}`,
    ])
  })

  it('names the text set on the ground when a child of the pinned box sets it', () => {
    const nodes: readonly LayoutNode[] = headedPage({ header: { textRects: [] } })
    const title: LayoutNode = nodeOf({
      index: 4,
      parent: 1,
      tag: 'h1',
      label: 'h1 "Inventory"',
      rects: [rect(16, 20, 200, 40)],
      textRects: [rect(16, 20, 200, 40)],
    })
    expect(messagesOf([...nodes, title], LONG)[0]).toContain('lets that show through the text of h1 "Inventory"')
  })

  it('reports a box stuck at the bottom over content before it', () => {
    const nodes: readonly LayoutNode[] = headedPage({
      header: { insets: pinnedAt('bottom'), rects: [rect(0, 1500, 390, 1560)], textRects: [rect(16, 1520, 200, 1540)] },
      note: { rects: [rect(16, 700, 374, 800)], textRects: [rect(16, 700, 300, 800)] },
    })
    expect(messagesOf(nodes, LONG)).toHaveLength(1)
  })

  it('reports a cell stuck at the right over the counts before it that reach its stuck place', () => {
    const nodes: readonly LayoutNode[] = ledger({
      pinned: { insets: pinnedAt('right'), rects: [rect(780, 0, 900, 40)], textRects: [rect(788, 10, 880, 30)] },
    })
    // Stuck at the scroller's right edge, the cell covers 270 to 390 of what it shows: the first count, at 120,
    // never reaches it, while a count at 600 passes beneath it as the ledger scrolls.
    expect(messagesOf(nodes)).toEqual([])
    const later: LayoutNode = nodeOf({
      index: 6,
      parent: 3,
      tag: 'td',
      label: 'td "860"',
      rects: [rect(600, 0, 720, 40)],
      textRects: [rect(610, 10, 680, 30)],
    })
    expect(messagesOf([...nodes, later])[0]).toContain('while td "860" passes beneath it')
  })

  it('reports a fixed bar over the page that scrolls beneath it', () => {
    const nodes: readonly LayoutNode[] = headedPage({
      header: {
        position: 'fixed',
        insets: NO_INSETS,
        rects: [rect(0, 784, 390, 844)],
        textRects: [rect(16, 800, 200, 828)],
      },
      note: { rects: [rect(16, 900, 374, 940)], textRects: [rect(16, 900, 300, 940)] },
    })
    expect(messagesOf(nodes, LONG)).toHaveLength(1)
  })

  it('passes a ground that hides what lies beneath it', () => {
    expect(messagesOf(ledger({ pinned: { backgroundColor: WHITE } }))).toEqual([])
    expect(
      messagesOf(
        ledger({
          pinned: {
            backgroundColor: WHITE,
            backgroundImage: 'linear-gradient(rgba(236, 253, 245, 0.5), rgba(236, 253, 245, 0.5))',
          },
        }),
      ),
    ).toEqual([])
    expect(messagesOf(ledger({ pinned: { backgroundImage: 'url("https://example.com/paper.png")' } }))).toEqual([])
    expect(messagesOf(ledger({ pinned: { backdropFilter: 'blur(8px)' } }))).toEqual([])
  })

  it('passes a transparent pinned box whose opaque child lies behind the text', () => {
    const nodes: readonly LayoutNode[] = headedPage({ header: { backgroundColor: TRANSPARENT, textRects: [] } })
    const bar: LayoutNode = nodeOf({
      index: 4,
      parent: 1,
      label: 'div.bar',
      backgroundColor: WHITE,
      rects: [rect(0, 0, 390, 60)],
      textRects: [rect(16, 20, 200, 40)],
    })
    expect(messagesOf([...nodes, bar], LONG)).toEqual([])
  })

  it('passes a pinned box that sets no text', () => {
    expect(messagesOf(headedPage({ header: { textRects: [] } }), LONG)).toEqual([])
  })

  it('passes content that lies only before a box stuck at the top', () => {
    const nodes: readonly LayoutNode[] = headedPage({
      header: { rects: [rect(0, 500, 390, 560)], textRects: [rect(16, 520, 200, 540)] },
    })
    expect(messagesOf(nodes, LONG)).toEqual([])
  })

  it('passes a scroller a reader cannot scroll, and a page no taller than its viewport', () => {
    expect(messagesOf(ledger({ scroller: { overflowX: 'hidden' } }))).toEqual([])
    expect(messagesOf(ledger({ scroller: { scrollWidth: 390 } }))).toEqual([])
    expect(messagesOf(headedPage())).toEqual([])
  })

  it('passes content beyond the reach of the scroll', () => {
    const nodes: readonly LayoutNode[] = headedPage({
      note: { rects: [rect(16, 700, 374, 740)], textRects: [rect(16, 700, 300, 740)] },
    })
    expect(messagesOf(nodes, { scrollHeight: 900 })).toEqual([])
  })

  it('passes a sticky sidebar beside the content rather than over it', () => {
    const nodes: readonly LayoutNode[] = headedPage({
      header: { rects: [rect(0, 0, 100, 400)], textRects: [rect(8, 20, 90, 40)] },
      note: { rects: [rect(120, 80, 374, 120)], textRects: [rect(120, 80, 374, 120)] },
    })
    expect(messagesOf(nodes, LONG)).toEqual([])
  })

  it('passes content painted over the pinned box', () => {
    expect(messagesOf(headedPage({ note: { position: 'relative', zIndex: '2' } }), LONG)).toEqual([])
  })

  it('passes a fixed box held by a transformed ancestor, and one parked outside the viewport', () => {
    const bar: Partial<LayoutNode> = {
      position: 'fixed',
      insets: NO_INSETS,
      rects: [rect(0, 784, 390, 844)],
      textRects: [rect(16, 800, 200, 828)],
    }
    const held: readonly LayoutNode[] = headedPage({ header: bar }).map(
      (node: LayoutNode): LayoutNode => (node.index === 0 ? { ...node, transform: 'matrix(1, 0, 0, 1, 0, 0)' } : node),
    )
    expect(messagesOf(held, LONG)).toEqual([])
    const parked: readonly LayoutNode[] = headedPage({
      header: { ...bar, rects: [rect(-400, 0, -100, 844)], textRects: [rect(-380, 20, -200, 40)] },
    })
    expect(messagesOf(parked, LONG)).toEqual([])
  })
})

describe('an exemption from the see-through rule', () => {
  const Place: FindingPlace = {
    location: '/ledger',
    state: 'resting',
    engine: 'chromium',
    viewport: { width: 390, height: 844 },
  }

  const linesOf = (nodes: readonly LayoutNode[]): readonly string[] => {
    const snapshot: LayoutSnapshot = snapshotOf(nodes)
    const judged: ReturnType<typeof judgeLayout> = judgeLayout(snapshot, Place, {
      minimumGap: LAYOUT_MINIMUM_GAP,
      rules: [],
      extra: findSeeThroughPins(snapshot),
    })
    return [
      ...judged.findings,
      ...staleExemptions(judged.declared, judged.used, ['sticky-see-through'], 'chromium'),
    ].map((finding: BrowserFinding): string => findingLine(finding))
  }

  const exempted: Partial<LayoutNode> = {
    exemption: 'sticky-see-through',
    exemptionReason: 'the counts beneath the name are meant to show as a watermark',
  }

  it('excuses the pinned box it is set on', () => {
    expect(linesOf(ledger({ pinned: exempted }))).toEqual([])
  })

  it('excuses the pinned box from an ancestor', () => {
    expect(linesOf(ledger({ scroller: exempted }))).toEqual([])
  })

  it('is reported when it excuses nothing', () => {
    expect(linesOf(ledger({ pinned: { ...exempted, backgroundColor: WHITE } }))).toEqual([
      expect.stringContaining('[exemption]'),
    ])
  })
})
