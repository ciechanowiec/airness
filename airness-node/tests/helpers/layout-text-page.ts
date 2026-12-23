// The news page the text layout specs judge: its paragraphs and the body that holds them, judged at one phone
// viewport, shared by the specs of the text rules.
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot.js'
import { LAYOUT_MINIMUM_GAP } from '@/settings.js'
import { layoutDefectsOf, nodeOf as layoutNode, rect } from './layout-fixture.js'

export const nodeOf = (fields: Partial<LayoutNode> & Pick<LayoutNode, 'index' | 'parent'>): LayoutNode =>
  layoutNode({ tag: 'p', label: `p#n${String(fields.index)}`, ...fields })

export const BODY: LayoutNode = nodeOf({
  index: 0,
  parent: -1,
  tag: 'body',
  label: 'body',
  rects: [rect(0, 0, 390, 400)],
})

export const defectsOf = (nodes: readonly LayoutNode[], scrollWidth: number = 390): readonly string[] =>
  layoutDefectsOf(
    [
      {
        route: '/news',
        viewportWidth: 390,
        viewportHeight: 844,
        scrollWidth,
        scrollHeight: 844,
        scrollX: 0,
        scrollY: 0,
        rootBackground: 'rgb(255, 255, 255)',
        rootOverflowX: 'visible',
        digitCells: [],
        design: { entries: [], links: [], ground: undefined, colorScheme: 'normal', lazyLargest: -1 },
        nodes,
        fontFaces: [],
      } satisfies LayoutSnapshot,
    ],
    LAYOUT_MINIMUM_GAP,
  )
