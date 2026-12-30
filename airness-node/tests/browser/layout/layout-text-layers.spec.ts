// Text beneath an opaque layer, text under a line height tighter than its font, text its own box cuts off, and a
// page wider than its viewport, each stated as the numbers the browser reports.
import { describe, expect, it } from 'vitest'
import type { LayoutNode } from '@/browser/layout/layout-snapshot.js'
import { rect } from '../../helpers/layout-fixture.js'
import { BODY, defectsOf, nodeOf } from '../../helpers/layout-text-page.js'

// An open menu panel laid over the page: the page's heading text runs beneath the panel's link.
const openMenu = (panel: Partial<LayoutNode>, page: Partial<LayoutNode> = {}): readonly LayoutNode[] => [
  BODY,
  nodeOf({
    index: 1,
    parent: 0,
    tag: 'h2',
    label: 'h2 "Results"',
    rects: [rect(0, 40, 300, 70)],
    textRects: [rect(0, 40, 200, 70)],
    ...page,
  }),
  nodeOf({
    index: 2,
    parent: 0,
    label: 'div.menu-panel',
    rects: [rect(0, 30, 390, 200)],
    position: 'absolute',
    backgroundColor: 'rgb(255, 255, 255)',
    ...panel,
  }),
  nodeOf({
    index: 3,
    parent: 2,
    tag: 'a',
    label: 'a "Tickets"',
    rects: [rect(10, 45, 120, 65)],
    textRects: [rect(10, 45, 120, 65)],
  }),
]

const COVERED_OVERLAP: string =
  '[text-overlap] /news @390x844 (chromium, resting): overlapping text: h2 "Results"  <->  a "Tickets"'

// A panel painted by its background image alone.
const through = (backgroundImage: string): Partial<LayoutNode> => ({
  backgroundColor: 'rgba(0, 0, 0, 0)',
  backgroundImage,
})

describe('text beneath an opaque positioned layer', () => {
  it('ignores page text an opaque panel covers', () => {
    expect(defectsOf(openMenu({}))).toEqual([])
  })

  it('ignores it when the opaque background is drawn inside the positioned layer', () => {
    const [body, heading, panel, link] = openMenu({
      backgroundColor: 'rgba(0, 0, 0, 0)',
    })
    const sheet: LayoutNode = nodeOf({
      index: 4,
      parent: 2,
      rects: [rect(0, 30, 390, 200)],
      backgroundColor: 'rgb(255, 255, 255)',
    })
    const nested: LayoutNode = { ...(link as LayoutNode), parent: 4 }
    expect(defectsOf([body, heading, panel, nested, sheet] as readonly LayoutNode[])).toEqual([])
  })

  it('ignores page text under a panel painted with a gradient of opaque stops only', () => {
    const opaque: Partial<LayoutNode> = {
      backgroundColor: 'rgba(0, 0, 0, 0)',
      backgroundImage: 'linear-gradient(180deg, rgb(19, 50, 115) 0%, oklch(0.3 0.1 260) 100%)',
    }
    expect(defectsOf(openMenu(opaque))).toEqual([])
  })

  it('reports text under a gradient a reader can see through', () => {
    expect(defectsOf(openMenu(through('linear-gradient(rgb(19, 50, 115), rgba(19, 50, 115, 0.5))')))).toEqual([
      COVERED_OVERLAP,
    ])
    expect(defectsOf(openMenu(through('linear-gradient(rgb(19, 50, 115), oklch(0.3 0.1 260 / 0.4))')))).toEqual([
      COVERED_OVERLAP,
    ])
    expect(defectsOf(openMenu(through('linear-gradient(rgb(19, 50, 115), transparent)')))).toEqual([COVERED_OVERLAP])
    expect(defectsOf(openMenu(through('url("/panel.png"), linear-gradient(rgb(0, 0, 0), rgb(0, 0, 0))')))).toEqual([
      COVERED_OVERLAP,
    ])
    expect(defectsOf(openMenu(through('url("/panel.png")')))).toEqual([COVERED_OVERLAP])
  })

  it('reports text the layer shows through', () => {
    expect(defectsOf(openMenu({ backgroundColor: 'rgba(255, 255, 255, 0.8)' }))).toEqual([COVERED_OVERLAP])
    expect(defectsOf(openMenu({ backgroundColor: 'rgba(0, 0, 0, 0)' }))).toEqual([COVERED_OVERLAP])
  })

  it('reports text an in-flow background is painted beneath, as text is painted after every one', () => {
    expect(defectsOf(openMenu({ position: 'static' }))).toEqual([COVERED_OVERLAP])
  })

  it('reports text the layer does not cover whole', () => {
    expect(defectsOf(openMenu({ rects: [rect(0, 50, 390, 200)] }))).toEqual([COVERED_OVERLAP])
  })

  it('orders the layer by z-index against a positioned layer around the page text', () => {
    expect(defectsOf(openMenu({}, { position: 'relative', zIndex: '10' }))).toEqual([COVERED_OVERLAP])
    expect(defectsOf(openMenu({ zIndex: '20' }, { position: 'relative', zIndex: '10' }))).toEqual([])
    expect(defectsOf(openMenu({}, { position: 'relative' }))).toEqual([])
  })

  it('reports text over a layer with a negative z-index, which is painted beneath the page', () => {
    expect(defectsOf(openMenu({ zIndex: '-1' }))).toEqual([COVERED_OVERLAP])
  })
})

// A wordmark set with `line-height: 1`: a 26px name line above a 16px tagline line. The browser reports
// each line's whole font content area, 33px and 20px tall, which overhangs the line box above and below.
// `taglineTop` is where the tagline's line box starts: 26 sits it under the name, 16 pulls it up over it.
const wordmark = (taglineTop: number): readonly LayoutNode[] => [
  BODY,
  nodeOf({
    index: 1,
    parent: 0,
    tag: 'span',
    label: 'span.wordmark-name "Canada Soccer"',
    rects: [rect(0, 0, 120, 26)],
    textRects: [rect(0, -3, 120, 30)],
    lineHeight: 26,
  }),
  nodeOf({
    index: 2,
    parent: 0,
    tag: 'span',
    label: 'span.wordmark-tagline "Registration"',
    rects: [rect(0, taglineTop, 100, taglineTop + 16)],
    textRects: [rect(0, taglineTop - 2, 100, taglineTop + 18)],
    lineHeight: 16,
  }),
]

// Two cells of one table, the later one painted over the text of the earlier.
const lowRow = (over: Partial<LayoutNode>, under: Partial<LayoutNode> = {}): readonly LayoutNode[] =>
  openMenu({ position: 'relative', ...over }, { position: 'relative', ...under })

describe('text beneath a box of the same flow', () => {
  it('reports text that a neighbour laid out beside it hides', () => {
    expect(defectsOf(lowRow({}))).toEqual([COVERED_OVERLAP])
  })

  it('ignores a neighbour raised or moved over it on purpose', () => {
    expect(defectsOf(lowRow({ zIndex: '1' }))).toEqual([])
    expect(defectsOf(lowRow({ transform: 'matrix(1, 0, 0, 1, 0, -20)' }))).toEqual([])
    expect(defectsOf(lowRow({ insets: { top: -20, right: 0, bottom: 20, left: 0 } }))).toEqual([])
  })

  it('ignores text in a layer of its own', () => {
    expect(defectsOf(lowRow({}, { position: 'absolute' }))).toEqual([])
    expect(defectsOf(lowRow({}, { position: 'sticky' }))).toEqual([])
  })
})

describe('text under a line height tighter than its font', () => {
  it('accepts lines whose content areas overhang each other while their line boxes only meet', () => {
    expect(defectsOf(wordmark(26))).toEqual([])
  })

  it('still fails lines pulled over each other', () => {
    expect(defectsOf(wordmark(16))).toEqual([
      '[text-overlap] /news @390x844 (chromium, resting): ' +
        'overlapping text: span.wordmark-name "Canada Soccer"  <->  span.wordmark-tagline "Registration"',
    ])
  })
})

// A one-line label in a 200px box with its overflow hidden, holding `contentWidth` pixels of text.
const label = (contentWidth: number, fields: Partial<LayoutNode> = {}): readonly LayoutNode[] => [
  BODY,
  nodeOf({
    index: 1,
    parent: 0,
    tag: 'span',
    label: 'span.team-name "Borussia Mönchengladbach"',
    rects: [rect(0, 0, 200, 20)],
    textRects: [rect(0, 0, 200, 20)],
    text: 'Borussia Mönchengladbach',
    overflowX: 'hidden',
    overflowY: 'hidden',
    scrollWidth: contentWidth,
    clientWidth: 200,
    scrollHeight: 20,
    clientHeight: 20,
    ...fields,
  }),
]

describe('text its own box cuts off', () => {
  it('fails when the content is wider than the box that hides it', () => {
    expect(defectsOf(label(240))).toEqual([
      '[clipped-text] /news @390x844 (chromium, resting): ' +
        'clipped text (content 240x20px in a 200x20px box): span.team-name "Borussia Mönchengladbach"',
    ])
  })

  it('fails when the content is taller than the box that hides it', () => {
    expect(defectsOf(label(200, { scrollHeight: 38 }))).toHaveLength(1)
  })

  it('accepts content that fits', () => {
    expect(defectsOf(label(200))).toEqual([])
  })

  it('accepts overflow a reader can scroll to', () => {
    expect(defectsOf(label(240, { overflowX: 'auto', overflowY: 'auto' }))).toEqual([])
  })

  it('accepts an ellipsis whose full text is in the title', () => {
    expect(
      defectsOf(
        label(240, {
          textOverflow: 'ellipsis',
          title: 'Borussia Mönchengladbach',
        }),
      ),
    ).toEqual([])
  })

  it('accepts a line clamp whose full text is in the accessible name', () => {
    expect(
      defectsOf(
        label(200, {
          scrollHeight: 60,
          lineClamp: '2',
          ariaLabel: 'Borussia Mönchengladbach',
        }),
      ),
    ).toEqual([])
  })

  it('fails an ellipsis that names its full text nowhere', () => {
    expect(defectsOf(label(240, { textOverflow: 'ellipsis' }))).toEqual([
      '[clipped-text] /news @390x844 (chromium, resting): ' +
        'truncated text without its full text in title or aria-label: span.team-name "Borussia Mönchengladbach"',
    ])
  })

  it('fails a line clamp that hides a line and names it nowhere', () => {
    const lines: Partial<LayoutNode> = { textRects: [rect(0, 0, 200, 20), rect(0, 20, 120, 40)], lineClamp: '1' }
    expect(defectsOf(label(200, { scrollHeight: 40, ...lines }))).toHaveLength(1)
  })

  it('accepts a truncation whose only line is a pixel or two taller than its box', () => {
    const line: Partial<LayoutNode> = { textRects: [rect(0, -2, 90, 22)], scrollHeight: 22 }
    expect(defectsOf(label(200, { textOverflow: 'ellipsis', ...line }))).toEqual([])
    expect(defectsOf(label(200, { lineClamp: '2', ...line }))).toEqual([])
  })

  it('fails an ellipsis whose title holds only part of the text', () => {
    expect(defectsOf(label(240, { textOverflow: 'ellipsis', title: 'Borussia' }))).toHaveLength(1)
  })

  it('ignores the one-pixel box of a visually hidden element', () => {
    expect(defectsOf(label(240, { clientWidth: 1, clientHeight: 1 }))).toEqual([])
  })
})

describe('a page wider than its viewport', () => {
  const wide: readonly LayoutNode[] = [
    BODY,
    nodeOf({
      index: 1,
      parent: 0,
      tag: 'div',
      label: 'div.fixture-table',
      rects: [rect(0, 0, 412, 100)],
    }),
    nodeOf({
      index: 2,
      parent: 1,
      tag: 'div',
      label: 'div.cell',
      rects: [rect(300, 0, 412, 100)],
    }),
  ]

  it('names the outermost element that reaches past the viewport, once', () => {
    expect(defectsOf(wide, 412)).toEqual([
      '[overflow] /news @390x844 (chromium, resting): ' +
        'horizontal overflow (page 412px wide in a 390px viewport): div.fixture-table',
    ])
  })

  it('passes a page that fits, whatever its elements do', () => {
    expect(defectsOf(wide, 390)).toEqual([])
  })

  it('does not blame an element inside a scroll container', () => {
    const scrolled: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        tag: 'div',
        rects: [rect(0, 0, 390, 100)],
        overflowX: 'auto',
      }),
      nodeOf({
        index: 2,
        parent: 1,
        tag: 'table',
        rects: [rect(0, 0, 600, 100)],
      }),
    ]
    expect(defectsOf(scrolled, 400)).toEqual([
      '[overflow] /news @390x844 (chromium, resting): ' +
        'horizontal overflow (page 400px wide in a 390px viewport): document',
    ])
  })

  it('does not blame a fixed layer, which never widens a page', () => {
    const fixed: readonly LayoutNode[] = [
      BODY,
      nodeOf({
        index: 1,
        parent: 0,
        tag: 'div',
        label: 'div.toast',
        position: 'fixed',
        rects: [rect(200, 0, 500, 40)],
      }),
    ]
    expect(defectsOf(fixed, 400)).toEqual([
      '[overflow] /news @390x844 (chromium, resting): ' +
        'horizontal overflow (page 400px wide in a 390px viewport): document',
    ])
  })
})
