// Where a sticky box would sit had it not stuck.
//
// A sticky box is laid out in the flow like any other and then moved, while its scroll container is scrolled
// past it, so that it stays at the edge it sticks to. Once a pass scrolls the page, as a click scrolls its
// control into view, a pinned header has moved over the content after it: what sticking is for, not two boxes
// laid against each other. The box takes the same space in the flow whether it sticks or not, so the page
// measures each sticky box once as it stands and once set `static`, which is its place in the flow, and records
// the difference. A rule that judges boxes by how the flow lays them reads the snapshot with every stuck box
// moved back.
//
// `stuckOffsetOf` is handed to the page with the rest of the layout tools, by its source, so it reads nothing
// outside its own parameters and the tools it is handed.
import type { OverridableElement, overrideStyle } from './layout-override.js'
import type { LayoutNode, LayoutOffset, LayoutRect, LayoutSnapshot } from './layout-snapshot.js'

/** What a measured element offers the reading of its place in the flow. */
export interface StickableElement extends OverridableElement {
  readonly getClientRects: () => ArrayLike<{ readonly left: number; readonly top: number }>
}

/** The tools the reading uses. */
export interface StickingTools {
  readonly overrideStyle: typeof overrideStyle
}

/**
 * How far sticking has moved the element from its place in the flow.
 * @param element the measured element.
 * @param position its computed `position`.
 * @param tools the step that sets the element `static` for the reading.
 * @returns the offset in whole CSS pixels; zero for an element that is not sticky or has no box.
 */
export const stuckOffsetOf = (element: StickableElement, position: string, tools: StickingTools): LayoutOffset => {
  const still: LayoutOffset = { x: 0, y: 0 }
  if (position !== 'sticky') {
    return still
  }
  const stuck: { readonly left: number; readonly top: number } | undefined = element.getClientRects()[0]
  if (stuck === undefined) {
    return still
  }
  const restore: () => void = tools.overrideStyle(element, 'position', 'static')
  const placed: { readonly left: number; readonly top: number } | undefined = element.getClientRects()[0]
  restore()
  return placed === undefined
    ? still
    : { x: Math.round(stuck.left - placed.left), y: Math.round(stuck.top - placed.top) }
}

const isStill = (offset: LayoutOffset): boolean => offset.x === 0 && offset.y === 0

const movedBack = (rect: LayoutRect, offset: LayoutOffset): LayoutRect => ({
  left: rect.left - offset.x,
  top: rect.top - offset.y,
  right: rect.right - offset.x,
  bottom: rect.bottom - offset.y,
})

// The offsets of the node and of every sticky box around it, added up.
const totalOffsetOf = (snapshot: LayoutSnapshot, node: LayoutNode): LayoutOffset => {
  const parent: LayoutNode | undefined = snapshot.nodes[node.parent]
  const above: LayoutOffset = parent === undefined ? { x: 0, y: 0 } : totalOffsetOf(snapshot, parent)
  return { x: above.x + node.stuckOffset.x, y: above.y + node.stuckOffset.y }
}

/**
 * The page with every stuck box, and what it holds, moved back to its place in the flow. A box inside sticky boxes
 * moves back by the offsets of all of them, so two boxes under one parent keep the geometry the flow gives them.
 * @param snapshot the measured page.
 * @returns the page as the flow lays it, or the same snapshot when no box has stuck.
 */
export const inFlowSnapshot = (snapshot: LayoutSnapshot): LayoutSnapshot => {
  if (snapshot.nodes.every((node: LayoutNode): boolean => isStill(node.stuckOffset))) {
    return snapshot
  }
  return {
    ...snapshot,
    nodes: snapshot.nodes.map((node: LayoutNode): LayoutNode => {
      const total: LayoutOffset = totalOffsetOf(snapshot, node)
      return isStill(total)
        ? node
        : {
            ...node,
            rects: node.rects.map((rect: LayoutRect): LayoutRect => movedBack(rect, total)),
            textRects: node.textRects.map((rect: LayoutRect): LayoutRect => movedBack(rect, total)),
          }
    }),
  }
}
