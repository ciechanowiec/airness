// A pinned box that sets text on a ground content scrolling beneath it shows through (rule `sticky-see-through`).
//
// WHY. A sticky or fixed box stays where it is while the rest of its scroll container moves, so whatever scrolls
// that way is carried under it: the cells of a table under its pinned first column, a list under a pinned header, a
// page under a fixed bar. A box whose ground is not opaque - a tint of partial alpha, or no background at all - lets
// all of that show through behind its text, line after line, so the text is read over a moving pattern of other
// text and marks. The box is judged only where something does pass beneath it: content of the same scroll
// container, beyond the box in the direction the scroll carries it, across from the box's text, painted under the
// box and within the scroll's reach. A box nothing passes beneath, such as a transparent sticky sidebar beside the
// content, passes; so does a ground the box lays a backdrop filter over, which frosts what lies beneath on purpose,
// and one painted with an image, whose pixels the measurement cannot read.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import { intersectionOf, outerBoxOf } from './layout-clip.js'
import {
  hasArea,
  hasPaintedBox,
  isAncestorOf,
  isInClip,
  isOpaqueBackground,
  type LayoutNode,
  type LayoutRect,
  type LayoutSide,
  type LayoutSnapshot,
} from './layout-snapshot.js'
import { ancestorsOf, fixedBoxOf, isPaintedAfter, isReadableText, viewportOf } from './layout-text.js'

/** The rule's name. */
export const STICKY_SEE_THROUGH_RULE: string = 'sticky-see-through'

const STICKY_POSITION: string = 'sticky'

// What scrolls the document, as a finding names it.
const PAGE_SCROLLER: string = 'the page'

// The overflow that makes a box the scroll container a sticky box sticks in, and the overflow a reader scrolls.
const CONTAINING_OVERFLOW: ReadonlySet<string> = new Set<string>(['auto', 'scroll', 'overlay', 'hidden'])
const SCROLLING_OVERFLOW: ReadonlySet<string> = new Set<string>(['auto', 'scroll', 'overlay'])

// The parts of a table, whose sticky cells and rows stick within the table rather than within their row.
const TABLE_PARTS: ReadonlySet<string> = new Set<string>(['td', 'th', 'tr', 'thead', 'tbody', 'tfoot'])

// How far, in CSS pixels, content must lie across from the text before it passes behind it, beyond rounding.
const CROSS_TOLERANCE: number = 1

type Axis = 'x' | 'y'

/** One way the scroll carries content under a pinned box. */
interface Passage {
  readonly axis: Axis
  /** Whether the box sticks at the axis's start, `top` or `left`, so content after it passes beneath. */
  readonly isAtStart: boolean
  readonly inset: number
  /** What of the scroll container the viewport showed, along the axis. */
  readonly window: readonly [number, number]
  /** How much further the scroll container scrolls along the axis. */
  readonly range: number
  /** The content that scrolls with it. */
  readonly within: LayoutNode | undefined
  readonly scroller: string
}

const spanOf = (rect: LayoutRect, axis: Axis): readonly [number, number] =>
  axis === 'y' ? [rect.top, rect.bottom] : [rect.left, rect.right]

const crossOf = (axis: Axis): Axis => (axis === 'y' ? 'x' : 'y')

const SIDES: readonly (readonly [LayoutSide, Axis, boolean])[] = [
  ['top', 'y', true],
  ['bottom', 'y', false],
  ['left', 'x', true],
  ['right', 'x', false],
]

/**
 * The box an element is pinned in: its nearest sticky self or ancestor, or the fixed box that holds it still.
 * @param snapshot the measured page.
 * @param node the element.
 * @returns the pinned box, or undefined when the element scrolls with its container.
 */
const pinnedBoxOf = (snapshot: LayoutSnapshot, node: LayoutNode): LayoutNode | undefined => {
  const lineage: readonly LayoutNode[] = [node, ...ancestorsOf(snapshot, node)]
  const pinned: LayoutNode | undefined = lineage.find(
    (each: LayoutNode): boolean => each.position === STICKY_POSITION || each.position === 'fixed',
  )
  return pinned?.position === STICKY_POSITION ? pinned : fixedBoxOf(snapshot, node)
}

const scrollContainerOf = (snapshot: LayoutSnapshot, node: LayoutNode): LayoutNode | undefined =>
  ancestorsOf(snapshot, node).find(
    (ancestor: LayoutNode): boolean =>
      CONTAINING_OVERFLOW.has(ancestor.overflowX) || CONTAINING_OVERFLOW.has(ancestor.overflowY),
  )

// How far a scroll container scrolls along an axis, or 0 where a reader cannot scroll it that way.
const rangeOf = (snapshot: LayoutSnapshot, container: LayoutNode | undefined, axis: Axis): number => {
  if (container === undefined) {
    return axis === 'y'
      ? snapshot.scrollHeight - snapshot.viewportHeight - snapshot.scrollY
      : snapshot.scrollWidth - snapshot.viewportWidth - snapshot.scrollX
  }
  const overflow: string = axis === 'y' ? container.overflowY : container.overflowX
  const extent: number =
    axis === 'y' ? container.scrollHeight - container.clientHeight : container.scrollWidth - container.clientWidth
  return SCROLLING_OVERFLOW.has(overflow) ? extent : 0
}

// What of a scroll container the viewport showed along an axis: the viewport itself for the document.
const windowOf = (
  snapshot: LayoutSnapshot,
  container: LayoutNode | undefined,
  axis: Axis,
): readonly [number, number] | undefined => {
  const box: LayoutRect | undefined = container === undefined ? viewportOf(snapshot) : outerBoxOf(container)
  return box === undefined ? undefined : spanOf(box, axis)
}

// The block a sticky box sticks within, whose content alone it passes over: a table for a part of one, and the
// box's parent otherwise.
const stickingBlockOf = (snapshot: LayoutSnapshot, box: LayoutNode): LayoutNode | undefined => {
  const ancestors: readonly LayoutNode[] = ancestorsOf(snapshot, box)
  const table: LayoutNode | undefined = TABLE_PARTS.has(box.tag)
    ? ancestors.find((ancestor: LayoutNode): boolean => ancestor.tag === 'table')
    : undefined
  return table ?? ancestors[0]
}

const stickyPassages = (snapshot: LayoutSnapshot, box: LayoutNode): readonly Passage[] => {
  const container: LayoutNode | undefined = scrollContainerOf(snapshot, box)
  const block: LayoutNode | undefined = stickingBlockOf(snapshot, box)
  return SIDES.flatMap(([side, axis, isAtStart]: readonly [LayoutSide, Axis, boolean]): readonly Passage[] => {
    const inset: number | undefined = box.insets[side]
    const range: number = rangeOf(snapshot, container, axis)
    const window: readonly [number, number] | undefined = windowOf(snapshot, container, axis)
    return inset === undefined || window === undefined || range <= 0
      ? []
      : [{ axis, isAtStart, inset, window, range, within: block, scroller: container?.label ?? PAGE_SCROLLER }]
  })
}

const passagesOf = (snapshot: LayoutSnapshot, box: LayoutNode): readonly Passage[] =>
  box.position === STICKY_POSITION ? stickyPassages(snapshot, box) : []

// Whether a fixed box's scroll carries content across it: the document scrolls, and some scroll within its reach
// brings the content's span over the box's, which stays where it is in the viewport.
const isPassingFixed = (snapshot: LayoutSnapshot, box: LayoutRect, content: LayoutRect): boolean => {
  const range: number = snapshot.scrollHeight - snapshot.viewportHeight
  const shiftFrom: number = content.top - box.bottom + snapshot.scrollY
  const shiftTo: number = content.bottom - box.top + snapshot.scrollY
  return range > 0 && shiftTo > 0 && shiftFrom < range
}

// Whether the scroll carries content along an axis under a box stuck at one of its edges: content after a box
// stuck at the start, within the scroll's reach of the stuck box's far edge; content before a box stuck at the
// end, reaching past the stuck box's near edge, while the box lies beyond the window and so sticks.
const isPassingSticky = (passage: Passage, box: LayoutRect, content: LayoutRect): boolean => {
  const [boxStart, boxEnd] = spanOf(box, passage.axis)
  const [contentStart, contentEnd] = spanOf(content, passage.axis)
  const [windowStart, windowEnd] = passage.window
  const size: number = boxEnd - boxStart
  if (passage.isAtStart) {
    return contentEnd > boxEnd && contentStart < windowStart + passage.inset + size + passage.range
  }
  const stuckStart: number = windowEnd - passage.inset - size
  return contentStart < boxStart && contentEnd > stuckStart && boxStart > stuckStart
}

const isAcross = (axis: Axis, content: LayoutRect, text: LayoutRect): boolean => {
  const [contentStart, contentEnd] = spanOf(content, crossOf(axis))
  const [textStart, textEnd] = spanOf(text, crossOf(axis))
  return Math.min(contentEnd, textEnd) - Math.max(contentStart, textStart) > CROSS_TOLERANCE
}

// Whether an element draws something that shows through a ground laid over it.
const isDrawn = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  node.textRects.some((rect: LayoutRect): boolean => hasArea(rect)) ||
  hasPaintedBox(snapshot, node) ||
  node.media !== undefined ||
  node.tag === 'svg'

// Whether an element is content that scrolls beneath a pinned box: neither the box, inside it nor around it, not
// pinned itself, drawn, and painted under the box.
const isContentUnder = (snapshot: LayoutSnapshot, box: LayoutNode, node: LayoutNode): boolean =>
  node !== box &&
  !isAncestorOf(snapshot, box, node) &&
  !isAncestorOf(snapshot, node, box) &&
  node.visibility === 'visible' &&
  !isInClip(snapshot, node) &&
  pinnedBoxOf(snapshot, node) === undefined &&
  isDrawn(snapshot, node) &&
  isPaintedAfter(snapshot, box, node)

const textBoxOf = (node: LayoutNode): LayoutRect | undefined => outerBoxOf({ ...node, rects: node.textRects })

/** A pinned box with the text it sets, as the search for what passes beneath it reads them. */
interface Scene {
  readonly snapshot: LayoutSnapshot
  readonly box: LayoutNode
  readonly boxRect: LayoutRect
  readonly textRect: LayoutRect
  readonly passages: readonly Passage[]
}

/** Content that passes beneath a pinned box, and what scrolls to carry it there. */
interface Passing {
  readonly content: LayoutNode
  readonly scroller: string
}

// What scrolls to carry an element beneath the box across from its text, or undefined when nothing does.
const scrollerCarrying = (scene: Scene, node: LayoutNode, rect: LayoutRect): string | undefined => {
  if (scene.box.position !== STICKY_POSITION) {
    return isPassingFixed(scene.snapshot, scene.boxRect, rect) && isAcross('y', rect, scene.textRect)
      ? PAGE_SCROLLER
      : undefined
  }
  return scene.passages.find(
    (passage: Passage): boolean =>
      (passage.within === undefined || isAncestorOf(scene.snapshot, passage.within, node)) &&
      isPassingSticky(passage, scene.boxRect, rect) &&
      isAcross(passage.axis, rect, scene.textRect),
  )?.scroller
}

const passingOf = (scene: Scene, node: LayoutNode): Passing | undefined => {
  const rect: LayoutRect | undefined = outerBoxOf(node)
  if (rect === undefined || !isContentUnder(scene.snapshot, scene.box, node)) {
    return undefined
  }
  const scroller: string | undefined = scrollerCarrying(scene, node, rect)
  return scroller === undefined ? undefined : { content: node, scroller }
}

// The first content the scroll carries beneath a pinned box across from the text it sets.
const passingContent = (snapshot: LayoutSnapshot, box: LayoutNode, text: LayoutNode): Passing | undefined => {
  const boxRect: LayoutRect | undefined = outerBoxOf(box)
  const textRect: LayoutRect | undefined = textBoxOf(text)
  if (boxRect === undefined || textRect === undefined) {
    return undefined
  }
  const scene: Scene = { snapshot, box, boxRect, textRect, passages: passagesOf(snapshot, box) }
  for (const node of snapshot.nodes) {
    const passing: Passing | undefined = passingOf(scene, node)
    if (passing !== undefined) {
      return passing
    }
  }
  return undefined
}

// The layers from an element's text up to the pinned box: what lies behind the text and moves with it.
const groundOf = (snapshot: LayoutSnapshot, text: LayoutNode, box: LayoutNode): readonly LayoutNode[] => {
  const lineage: readonly LayoutNode[] = [text, ...ancestorsOf(snapshot, text)]
  return lineage.slice(0, lineage.indexOf(box) + 1)
}

// Whether a layer hides what lies beneath it: an opaque colour or gradient, an image whose pixels are unknown, or
// a backdrop filter laid over what lies behind it on purpose.
const isHiding = (layer: LayoutNode): boolean =>
  isOpaqueBackground(layer) ||
  layer.backgroundImage.includes('url(') ||
  (layer.backdropFilter !== 'none' && layer.backdropFilter !== '')

// The computed colours that paint nothing.
const UNPAINTED_COLORS: ReadonlySet<string> = new Set<string>(['transparent', '', 'rgba(0, 0, 0, 0)'])

const groundText = (ground: readonly LayoutNode[]): string => {
  const painted: readonly string[] = ground
    .map((layer: LayoutNode): string => layer.backgroundColor)
    .filter((color: string): boolean => !UNPAINTED_COLORS.has(color))
  return painted.length === 0 ? 'no background' : `background-color ${painted.join(' over ')}`
}

const isInViewWhenFixed = (snapshot: LayoutSnapshot, box: LayoutNode): boolean => {
  const rect: LayoutRect | undefined = outerBoxOf(box)
  return box.position === STICKY_POSITION || (rect !== undefined && hasArea(intersectionOf(rect, viewportOf(snapshot))))
}

const seeThroughOf = (snapshot: LayoutSnapshot, text: LayoutNode): CandidateFinding | undefined => {
  const box: LayoutNode | undefined = pinnedBoxOf(snapshot, text)
  if (box === undefined || !isInViewWhenFixed(snapshot, box)) {
    return undefined
  }
  const ground: readonly LayoutNode[] = groundOf(snapshot, text, box)
  const passing: Passing | undefined = ground.some((layer: LayoutNode): boolean => isHiding(layer))
    ? undefined
    : passingContent(snapshot, box, text)
  if (passing === undefined) {
    return undefined
  }
  const own: string = text === box ? 'its text' : `the text of ${text.label}`
  return {
    rule: STICKY_SEE_THROUGH_RULE,
    subjects: [box],
    message:
      `${box.label} stays pinned while ${passing.content.label} passes beneath it as ${passing.scroller} ` +
      'scrolls, and its ground ' +
      `(${groundText(ground)}) lets that show through ${own}; give it an opaque background-color, lay a tint over ` +
      'an opaque colour as a background image, or set a backdrop-filter where the see-through is meant',
  }
}

/**
 * Every sticky or fixed box that sets text on a ground content scrolling beneath it shows through: one finding per
 * box, naming one element that passes beneath it.
 * @param snapshot the measured page.
 * @returns the candidates of `sticky-see-through`.
 */
export const findSeeThroughPins = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => [
  ...new Map(
    snapshot.nodes
      .filter((node: LayoutNode): boolean => isReadableText(snapshot, node))
      .map((node: LayoutNode): CandidateFinding | undefined => seeThroughOf(snapshot, node))
      .filter((finding: CandidateFinding | undefined): finding is CandidateFinding => finding !== undefined)
      .map((finding: CandidateFinding): readonly [LayoutNode | undefined, CandidateFinding] => [
        finding.subjects[0],
        finding,
      ]),
  ).values(),
]
