// What the measurement describes in full while a pass holds a dialog open, and what the rules make of the rest.
import { describe, expect, it } from 'vitest'
import { isAboutOpenedDialog, reflowCandidates } from '@/browser/layout/layout-defects.js'
import {
  isMeasuredPage,
  openedDialogScope,
  type ScopeElement,
  type ScopeTools,
  snapshotOf as snapshotOfMeasurement,
  type UnmeasuredElement,
  unmeasuredOf,
  wholePage,
} from '@/browser/layout/layout-scope.js'
import { keyOf, type LayoutNode, type LayoutSnapshot } from '@/browser/layout/layout-snapshot.js'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions.js'
import { BODY, nodeOf, rect, snapshotOf, WHITE } from '../../helpers/layout-fixture.js'

/** A rect of an element's own text, relative to the viewport. */
interface TextRect {
  readonly left: number
  readonly top: number
  readonly right: number
  readonly bottom: number
  readonly width: number
  readonly height: number
}

const textAt = (left: number, top: number, right: number, bottom: number): TextRect => ({
  left,
  top,
  right,
  bottom,
  width: right - left,
  height: bottom - top,
})

/** An element of a stand-in page: its name, its parent and the rects of its own text. */
class PageNode implements ScopeElement {
  readonly tagName: string

  readonly contains = (other: ScopeElement): boolean =>
    other === this || (other.parentElement !== null && this.contains(other.parentElement))

  readonly getAttribute = (name: string): string | null => this.attributes[name] ?? null

  constructor(
    readonly name: string,
    readonly parentElement: PageNode | null,
    readonly textRects: readonly TextRect[] = [],
    readonly attributes: Readonly<Record<string, string>> = {},
  ) {
    this.tagName = name.split('.', 1)[0]?.toUpperCase() ?? 'DIV'
  }
}

// The steps the scope is handed, reading the stand-in page with `marked` as the dialog a pass holds open.
const toolsWith = (marked: PageNode | null): ScopeTools => ({
  ownText: () => [],
  textRectsOf: (element: ScopeElement): readonly TextRect[] => (element instanceof PageNode ? element.textRects : []),
  openedDialogOf: (): PageNode | null => marked,
})

// A page with a dialog open over its top: a line of the page beneath reaches the dialog's text, a line
// further down and a long table do not, and the header holds the control that opened it.
const body: PageNode = new PageNode('body', null)
const header: PageNode = new PageNode('header', body)
const opener: PageNode = new PageNode('button.opener', header, [textAt(0, 0, 80, 20)])
const main: PageNode = new PageNode('main', body)
const beneath: PageNode = new PageNode('p.beneath', main, [textAt(0, 40, 300, 60)])
const far: PageNode = new PageNode('p.far', main, [textAt(0, 400, 300, 420)])
const table: PageNode = new PageNode('table', main)
const cells: readonly PageNode[] = Array.from(
  { length: 50 },
  (_unused: unknown, row: number): PageNode =>
    new PageNode(`td.row${String(row)}`, table, [textAt(0, 500 + row * 20, 90, 518 + row * 20)]),
)
const dialog: PageNode = new PageNode('div.dialog', body)
const inside: PageNode = new PageNode('p.inside', dialog, [textAt(20, 50, 280, 70)])
const close: PageNode = new PageNode('button.close', dialog)
const PAGE: readonly PageNode[] = [body, header, opener, main, beneath, far, table, ...cells, dialog, inside, close]

const scopeWith = (marked: PageNode | null, elements: readonly PageNode[] = PAGE): readonly string[] | undefined => {
  const scope: ReadonlySet<ScopeElement> | undefined = openedDialogScope(elements, toolsWith(marked))
  return scope === undefined
    ? undefined
    : elements
        .filter((element: PageNode): boolean => scope.has(element))
        .map((element: PageNode): string => element.name)
}

describe('the elements a measurement describes in full while a dialog is held open', () => {
  it('describes the dialog, what it holds, the page text reaching its text, and the ancestors of both', () => {
    expect(scopeWith(dialog)).toEqual(['body', 'main', 'p.beneath', 'div.dialog', 'p.inside', 'button.close'])
  })

  it('describes no neighbour of a dialog that sets no text, since no text can meet it', () => {
    const silent: PageNode = new PageNode('div.dialog', body)
    const icon: PageNode = new PageNode('svg.icon', silent)
    expect(scopeWith(silent, [body, header, opener, main, beneath, silent, icon])).toEqual([
      'body',
      'div.dialog',
      'svg.icon',
    ])
  })

  it('describes every element of a page that holds no dialog open', () => {
    expect(scopeWith(null)).toBeUndefined()
  })

  it('describes every element of a page judged whole', () => {
    expect(wholePage()).toBeUndefined()
  })
})

describe('what the page reports of an element outside the scope', () => {
  it('reports its place, its tag and the exemption it declares, with the reason trimmed', () => {
    const ticker: PageNode = new PageNode('marquee.ticker', main, [], {
      'data-airness-layout': 'text-overlap',
      'data-airness-layout-reason': '  a ticker that scrolls over the headline ',
    })
    expect(unmeasuredOf(ticker, { index: 9, parent: 3 })).toEqual({
      index: 9,
      parent: 3,
      tag: 'marquee',
      exemption: 'text-overlap',
      exemptionReason: 'a ticker that scrolls over the headline',
      isUnmeasured: true,
    })
  })

  it('reports no exemption for an element that declares none', () => {
    expect(unmeasuredOf(far, { index: 5, parent: 3 })).toMatchObject({ exemption: undefined, exemptionReason: '' })
  })
})

// The same page as the rules read it: the dialog's text laid over a line of the page beneath it, and further
// down two lines of the page overlapping each other, a defect of the page at rest that is no concern of the dialog.
const fixed: Partial<LayoutNode> = { position: 'fixed', zIndex: '10' }
const FULL: readonly LayoutNode[] = [
  BODY,
  nodeOf({ index: 1, parent: 0, tag: 'main', rects: [rect(0, 0, 390, 300)] }),
  nodeOf({
    index: 2,
    parent: 1,
    tag: 'p',
    label: 'p.beneath',
    rects: [rect(0, 40, 300, 60)],
    textRects: [rect(0, 40, 300, 60)],
  }),
  nodeOf({
    index: 3,
    parent: 1,
    tag: 'p',
    label: 'p.far',
    rects: [rect(0, 200, 300, 220)],
    textRects: [rect(0, 200, 300, 220)],
  }),
  nodeOf({
    index: 4,
    parent: 1,
    tag: 'p',
    label: 'p.further',
    rects: [rect(0, 205, 300, 225)],
    textRects: [rect(0, 205, 300, 225)],
  }),
  nodeOf({
    index: 5,
    parent: 0,
    label: 'div.dialog',
    rects: [rect(10, 30, 290, 90)],
    isInOpenedDialog: true,
    ...fixed,
  }),
  nodeOf({
    index: 6,
    parent: 5,
    tag: 'p',
    label: 'p.inside',
    rects: [rect(20, 50, 280, 70)],
    textRects: [rect(20, 50, 280, 70)],
    isInOpenedDialog: true,
  }),
  nodeOf({ index: 7, parent: 0, tag: 'footer', rects: [rect(0, 300, 390, 340)] }),
]

const unmeasured = (node: LayoutNode): UnmeasuredElement => ({
  index: node.index,
  parent: node.parent,
  tag: node.tag,
  exemption: node.exemption,
  exemptionReason: node.exemptionReason,
  isUnmeasured: true,
})

// The page as a scoped measurement answers it, the two lines far from the dialog and the footer unmeasured, read as
// the rules read it.
const measuredWith = (nodes: readonly LayoutNode[], skipped: readonly number[]): LayoutSnapshot => {
  const { nodes: _nodes, route, ...page }: LayoutSnapshot = snapshotOf(nodes)
  const answered: readonly (LayoutNode | UnmeasuredElement)[] = nodes.map(
    (node: LayoutNode): LayoutNode | UnmeasuredElement => (skipped.includes(node.index) ? unmeasured(node) : node),
  )
  return snapshotOfMeasurement({ ...page, nodes: answered }, route)
}

const messagesOf = (candidates: readonly CandidateFinding[]): readonly string[] =>
  candidates.map((candidate: CandidateFinding): string => `${candidate.rule}: ${candidate.message}`)

describe('the page a scoped measurement reports', () => {
  const full: LayoutSnapshot = snapshotOf(FULL)
  const scoped: LayoutSnapshot = measuredWith(FULL, [3, 4, 7])

  it('finds every defect of the dialog the whole page shows, the page text beneath it included', () => {
    const owned: readonly string[] = messagesOf(reflowCandidates(full).filter(isAboutOpenedDialog))
    expect(owned).toEqual(['text-overlap: overlapping text: p.beneath  <->  p.inside'])
    expect(messagesOf(reflowCandidates(scoped).filter(isAboutOpenedDialog))).toEqual(owned)
  })

  it('judges nothing of an unmeasured element', () => {
    expect(messagesOf(reflowCandidates(full))).toContain('text-overlap: overlapping text: p.far  <->  p.further')
    expect(messagesOf(reflowCandidates(scoped))).toEqual(['text-overlap: overlapping text: p.beneath  <->  p.inside'])
  })

  it('keeps the key of every element the whole page gives it, so exemptions are matched as at rest', () => {
    expect(scoped.nodes.map((node: LayoutNode): string => keyOf(scoped, node))).toEqual(
      FULL.map((node: LayoutNode): string => keyOf(full, node)),
    )
  })

  it('keeps the exemption an unmeasured element declares', () => {
    const declaring: LayoutNode = nodeOf({
      index: 3,
      parent: 1,
      exemption: 'text-overlap',
      exemptionReason: 'a ticker that scrolls over the headline',
      backgroundColor: WHITE,
    })
    expect(measuredWith([BODY, FULL[1] ?? BODY, declaring], [3]).nodes[2]).toMatchObject({
      exemption: 'text-overlap',
      exemptionReason: 'a ticker that scrolls over the headline',
      rects: [],
      textRects: [],
    })
  })

  it('reads each element the page described in full as it was described', () => {
    expect(scoped.nodes.filter((node: LayoutNode, index: number): boolean => node === FULL[index])).toHaveLength(5)
  })
})

/** What a page answers a measurement with, before the rules read it. */
const ANSWER: Readonly<Record<string, unknown>> = {
  viewportWidth: 1280,
  viewportHeight: 800,
  scrollWidth: 1280,
  scrollHeight: 2400,
  scrollX: 0,
  scrollY: -0,
  rootBackground: 'rgb(255, 255, 255)',
  rootOverflowX: 'visible',
  digitCells: [],
  design: { entries: [], links: [], ground: undefined, colorScheme: 'normal', lazyLargest: -1 },
  nodes: [],
  fontFaces: [],
}

describe('an answer the page gives a measurement', () => {
  it('is a measurement when it holds its numbers, the style of its root and its lists', () => {
    expect(isMeasuredPage(ANSWER)).toBe(true)
  })

  it('is not a measurement when any of them is missing or of another kind', () => {
    expect(
      [
        undefined,
        'measured',
        [ANSWER],
        { ...ANSWER, scrollY: undefined },
        { ...ANSWER, viewportWidth: '1280' },
        { ...ANSWER, rootBackground: undefined },
        { ...ANSWER, rootOverflowX: undefined },
        { ...ANSWER, digitCells: undefined },
        { ...ANSWER, nodes: {} },
        { ...ANSWER, fontFaces: undefined },
      ].map((answer: unknown): boolean => isMeasuredPage(answer)),
    ).toEqual(Array.from({ length: 10 }, () => false))
  })
})
