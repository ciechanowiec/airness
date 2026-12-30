// Text that overlaps other text, text cut off by its own box or by the viewport's edge, and a page wider than its
// viewport.
import {
  clipOf,
  hasHiddenLine,
  intersectionOf,
  outerBoxOf,
  STATIC_POSITION,
  textClippingAncestor,
  visibleRectsOf,
} from './layout-clip.js'
import {
  hasArea,
  isAncestorOf,
  isInAriaHidden,
  isInClip,
  isInTurn,
  isOpaqueBackground,
  type LayoutNode,
  type LayoutRect,
  type LayoutSnapshot,
} from './layout-snapshot.js'

/**
 * How far two text rects may intersect, in CSS pixels, before they overlap. Glyph boxes of adjacent
 * lines share a pixel row after rounding, which is a rounding artefact rather than a collision.
 */
const TEXT_OVERLAP_TOLERANCE: number = 1

const RELATIVE_POSITION: string = 'relative'

const HIDDEN_VISIBILITY: ReadonlySet<string> = new Set<string>(['hidden', 'collapse'])

// Form controls keep their value in a text node or render it themselves; neither is page text a
// reader sees laid out by the page.
const CONTROL_TAGS: ReadonlySet<string> = new Set<string>(['textarea', 'select', 'option'])

const CLIPPING_OVERFLOW: ReadonlySet<string> = new Set<string>(['hidden', 'clip'])

// A visually hidden element draws a 1px box and clips its text away on purpose.
const HIDDEN_BOX_LIMIT: number = 1

/**
 * Whether an element sets text of its own a reader sees: text with area, outside a form control, visible, and
 * neither hidden from assistive technology nor clipped away.
 * @param snapshot the measured page.
 * @param node the element.
 * @returns true for readable text of its own.
 */
export const isReadableText = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  node.textRects.some((rect: LayoutRect): boolean => hasArea(rect)) &&
  !CONTROL_TAGS.has(node.tag) &&
  !HIDDEN_VISIBILITY.has(node.visibility) &&
  !isInAriaHidden(snapshot, node) &&
  !isInClip(snapshot, node)

// A text rect spans the font's whole content area, its ascent and descent. A line box is `line-height`
// tall and centred on that area, so under a tight line height the content area overhangs it: two lines
// stacked with `line-height: 1` intersect as content areas while their glyphs never meet. The line box
// is what layout places, so it is what is compared. A line height of 0 is `normal`, which never
// shrinks the area.
// The leading is split evenly between the space above the content area and the space below it.
const LEADING_SIDES: number = 2

const lineBoxOf = (rect: LayoutRect, lineHeight: number): LayoutRect => {
  const height: number = rect.bottom - rect.top
  if (lineHeight <= 0 || lineHeight >= height) {
    return rect
  }
  const inset: number = (height - lineHeight) / LEADING_SIDES
  return {
    ...rect,
    top: Math.round(rect.top + inset),
    bottom: Math.round(rect.bottom - inset),
  }
}

const lineBoxesOf = (node: LayoutNode): readonly LayoutRect[] =>
  node.textRects.map((rect: LayoutRect): LayoutRect => lineBoxOf(rect, node.lineHeight))

const isIntersecting = (first: LayoutRect, second: LayoutRect): boolean => {
  const shared: LayoutRect = intersectionOf(first, second)
  return shared.right - shared.left > TEXT_OVERLAP_TOLERANCE && shared.bottom - shared.top > TEXT_OVERLAP_TOLERANCE
}

/**
 * What of an element's text a reader can see: each line box, cut by the element's own box when that box hides its
 * overflow, as an ellipsis or a line clamp does, and then by every ancestor that clips it.
 * @param snapshot the measured page.
 * @param node the element.
 * @returns the visible part of each line box.
 */
export const visibleLineBoxesOf = (snapshot: LayoutSnapshot, node: LayoutNode): readonly LayoutRect[] => {
  const own: LayoutRect | undefined = clipOf(node)
  const boxes: readonly LayoutRect[] = lineBoxesOf(node)
  return visibleRectsOf(
    snapshot,
    node,
    own === undefined ? boxes : boxes.map((box: LayoutRect): LayoutRect => intersectionOf(box, own)),
  )
}

/**
 * Every ancestor of an element, nearest first.
 * @param snapshot the measured page.
 * @param node the element.
 * @returns its parent, its parent's parent and so on up to `<body>`.
 */
export const ancestorsOf = (snapshot: LayoutSnapshot, node: LayoutNode): readonly LayoutNode[] => {
  const parent: LayoutNode | undefined = snapshot.nodes[node.parent]
  return parent === undefined ? [] : [parent, ...ancestorsOf(snapshot, parent)]
}

const isSelfOrAncestorOf = (snapshot: LayoutSnapshot, candidate: LayoutNode, node: LayoutNode): boolean =>
  candidate === node || isAncestorOf(snapshot, candidate, node)

const stackLevelOf = (node: LayoutNode): number => (node.zIndex === 'auto' ? 0 : Number(node.zIndex) || 0)

const nearestPositioned = (snapshot: LayoutSnapshot, node: LayoutNode, other: LayoutNode): LayoutNode | undefined =>
  [node, ...ancestorsOf(snapshot, node)].find(
    (candidate: LayoutNode): boolean =>
      candidate.position !== STATIC_POSITION && !isSelfOrAncestorOf(snapshot, candidate, other),
  )

const coversRegion = (outer: LayoutRect, inner: LayoutRect): boolean =>
  outer.left <= inner.left && outer.top <= inner.top && outer.right >= inner.right && outer.bottom >= inner.bottom

// Whether `cover` paints an opaque background over all of `region` without containing `under`.
const isOpaqueOver = (snapshot: LayoutSnapshot, cover: LayoutNode, under: LayoutNode, region: LayoutRect): boolean => {
  const box: LayoutRect | undefined = outerBoxOf(cover)
  return (
    box !== undefined &&
    isOpaqueBackground(cover) &&
    coversRegion(box, region) &&
    !isSelfOrAncestorOf(snapshot, cover, under)
  )
}

/**
 * Whether the positioned layer `cover` is painted in is painted after `under`.
 * @param snapshot the measured page.
 * @param cover the element that may be painted over the other.
 * @param under the element that may lie beneath it.
 * @returns true when `cover`'s layer is painted later.
 */
export const isPaintedAfter = (snapshot: LayoutSnapshot, cover: LayoutNode, under: LayoutNode): boolean => {
  const layer: LayoutNode | undefined = nearestPositioned(snapshot, cover, under)
  if (layer === undefined) {
    return false
  }
  const beneath: LayoutNode | undefined = nearestPositioned(snapshot, under, cover)
  if (beneath === undefined) {
    return stackLevelOf(layer) >= 0
  }
  return (
    stackLevelOf(layer) > stackLevelOf(beneath) ||
    (stackLevelOf(layer) === stackLevelOf(beneath) && layer.index > beneath.index)
  )
}

/**
 * Whether one element's text at a region is painted beneath an opaque background of another or of one of its
 * ancestors, such as an open menu panel laid over the page. In one stacking context every in-flow
 * background is painted before any text, so only a positioned layer covers text: it is painted after
 * the in-flow content beside it, and after another positioned layer of no higher `z-index` before it in
 * the document.
 * @param snapshot the measured page.
 * @param under the element that may lie beneath.
 * @param over the element that may be laid over it.
 * @param region the region where the two meet.
 * @returns true when a reader sees nothing of the first there.
 */
export const isCoveredBy = (
  snapshot: LayoutSnapshot,
  under: LayoutNode,
  over: LayoutNode,
  region: LayoutRect,
): boolean =>
  [over, ...ancestorsOf(snapshot, over)].some(
    (cover: LayoutNode): boolean =>
      isOpaqueOver(snapshot, cover, under, region) && isPaintedAfter(snapshot, cover, under),
  )

// Whether nothing takes the element out of the flow the other lies in: no layer of its own, no shift and no `z-index`.
const isInFlowBeside = (snapshot: LayoutSnapshot, node: LayoutNode, other: LayoutNode): boolean =>
  [node, ...ancestorsOf(snapshot, node)]
    .filter((candidate: LayoutNode): boolean => !isSelfOrAncestorOf(snapshot, candidate, other))
    .every(
      (candidate: LayoutNode): boolean =>
        candidate.position === STATIC_POSITION ||
        (candidate.position === RELATIVE_POSITION &&
          candidate.zIndex === 'auto' &&
          candidate.transform === 'none' &&
          Object.values(candidate.insets).every((inset: number | undefined): boolean => (inset ?? 0) === 0)),
    )

// A menu or a dialog lies over the page on purpose, and says so by leaving the flow. Two boxes of one flow were laid out
// beside each other, so one that hides the text of the other is a layout that failed, such as a row too low for it.
const isLaidOver = (snapshot: LayoutSnapshot, under: LayoutNode, over: LayoutNode, region: LayoutRect): boolean =>
  isCoveredBy(snapshot, under, over, region) &&
  !(isInFlowBeside(snapshot, under, over) && isInFlowBeside(snapshot, over, under))

/** A readable element with the line boxes of its text a reader can see, worked out once per judgement. */
interface VisibleText {
  readonly node: LayoutNode
  readonly boxes: readonly LayoutRect[]
}

const hasCollidingText = (snapshot: LayoutSnapshot, first: VisibleText, second: VisibleText): boolean =>
  first.boxes.some((left: LayoutRect): boolean =>
    second.boxes.some((right: LayoutRect): boolean => {
      const region: LayoutRect = intersectionOf(left, right)
      return (
        isIntersecting(left, right) &&
        !isLaidOver(snapshot, first.node, second.node, region) &&
        !isLaidOver(snapshot, second.node, first.node, region)
      )
    }),
  )

/** One visible line box, and the position among the readable elements of the element that sets it. */
interface OwnedBox {
  readonly owner: number
  readonly box: LayoutRect
}

// What a range is divided into to search it.
const HALVES: number = 2

// A box no taller or wider than the tolerance can intersect nothing by more than it.
const isComparable = (box: LayoutRect): boolean =>
  box.right - box.left > TEXT_OVERLAP_TOLERANCE && box.bottom - box.top > TEXT_OVERLAP_TOLERANCE

// The first position in boxes sorted by their top whose top is at or below `top`.
const firstFrom = (sorted: readonly OwnedBox[], top: number, low: number = 0, high: number = sorted.length): number => {
  if (low >= high) {
    return low
  }
  const middle: number = Math.floor((low + high) / HALVES)
  return (sorted[middle]?.box.top ?? top) < top
    ? firstFrom(sorted, top, middle + 1, high)
    : firstFrom(sorted, top, low, middle)
}

/**
 * The pairs of readable elements, by position, of which some line box of one intersects some line box of the
 * other. The boxes are taken from the top of the page down, and each is compared only with those starting
 * above its bottom edge less the tolerance, the only ones it can share more than that of its height with, so
 * a page whose text lies on separate lines is judged in time proportional to its text, not to its square.
 * @param texts the readable elements, each with its visible line boxes.
 * @returns each pair once, the earlier position first, ordered by that position and then by the later one.
 */
const intersectingPairs = (texts: readonly VisibleText[]): readonly (readonly [number, number])[] => {
  const sorted: readonly OwnedBox[] = texts
    .flatMap((text: VisibleText, owner: number): readonly OwnedBox[] =>
      text.boxes.filter((box: LayoutRect): boolean => isComparable(box)).map((box: LayoutRect) => ({ owner, box })),
    )
    .toSorted((first: OwnedBox, second: OwnedBox): number => first.box.top - second.box.top)
  const codes: readonly number[] = sorted.flatMap((upper: OwnedBox, position: number): readonly number[] =>
    sorted
      .slice(position + 1, firstFrom(sorted, upper.box.bottom - TEXT_OVERLAP_TOLERANCE))
      .filter((lower: OwnedBox): boolean => lower.owner !== upper.owner && isIntersecting(upper.box, lower.box))
      .map(
        (lower: OwnedBox): number =>
          Math.min(upper.owner, lower.owner) * texts.length + Math.max(upper.owner, lower.owner),
      ),
  )
  return [...new Set<number>(codes)]
    .toSorted((first: number, second: number): number => first - second)
    .map((code: number): readonly [number, number] => [Math.floor(code / texts.length), code % texts.length])
}

/** Two elements whose own text overlaps. */
export interface TextFinding {
  readonly first: LayoutNode
  readonly second: LayoutNode
}

/**
 * Every pair of unrelated elements whose visible text overlaps.
 *
 * Text inside a rotated or skewed subtree is not compared: its rects are the upright boxes around the
 * turned lines, which meet where the glyphs do not.
 * @param snapshot the measured page.
 * @returns one finding per pair, in document order.
 */
export const findOverlappingText = (snapshot: LayoutSnapshot): readonly TextFinding[] => {
  const texts: readonly VisibleText[] = snapshot.nodes
    .filter((node: LayoutNode): boolean => isReadableText(snapshot, node) && !isInTurn(snapshot, node))
    .map((node: LayoutNode): VisibleText => ({ node, boxes: visibleLineBoxesOf(snapshot, node) }))
  return intersectingPairs(texts).flatMap(([earlier, later]: readonly [number, number]): readonly TextFinding[] => {
    const first: VisibleText | undefined = texts[earlier]
    const second: VisibleText | undefined = texts[later]
    return first !== undefined &&
      second !== undefined &&
      !(isAncestorOf(snapshot, first.node, second.node) || isAncestorOf(snapshot, second.node, first.node)) &&
      hasCollidingText(snapshot, first, second)
      ? [{ first: first.node, second: second.node }]
      : []
  })
}

/** An element whose own box cuts off part of its text. */
export interface ClipFinding {
  readonly node: LayoutNode
  /** The ancestor cutting off the text, absent for overflow of the text's own box. */
  readonly clippedBy?: LayoutNode
  /** True when the element declares truncation but names its full text nowhere a reader can reach. */
  readonly isUnnamedTruncation: boolean
}

const hasHiddenOverflowX = (node: LayoutNode): boolean =>
  CLIPPING_OVERFLOW.has(node.overflowX) && node.scrollWidth > node.clientWidth

const hasHiddenOverflowY = (node: LayoutNode): boolean =>
  CLIPPING_OVERFLOW.has(node.overflowY) && node.scrollHeight > node.clientHeight

const hasTruncatedText = (node: LayoutNode): boolean => hasHiddenOverflowX(node) || hasHiddenLine(node)

const isVisuallyHiddenBox = (node: LayoutNode): boolean =>
  node.clientWidth <= HIDDEN_BOX_LIMIT || node.clientHeight <= HIDDEN_BOX_LIMIT

const declaresTruncation = (node: LayoutNode): boolean =>
  node.textOverflow === 'ellipsis' || (node.lineClamp !== 'none' && node.lineClamp !== '')

const hasFullTextName = (node: LayoutNode): boolean =>
  node.text.length > 0 && [node.title, node.ariaLabel].some((name: string): boolean => name.includes(node.text))

const isInactiveText = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  [node, ...ancestorsOf(snapshot, node)].some(
    (ancestor: LayoutNode): boolean => ancestor.isInert === true || HIDDEN_VISIBILITY.has(ancestor.visibility),
  )

const ancestorClip = (snapshot: LayoutSnapshot, node: LayoutNode): readonly ClipFinding[] => {
  const ancestor: LayoutNode | undefined = textClippingAncestor(snapshot, node, lineBoxesOf(node))
  if (ancestor === undefined || (declaresTruncation(ancestor) && hasFullTextName(ancestor))) {
    return []
  }
  return [{ node, clippedBy: ancestor, isUnnamedTruncation: declaresTruncation(ancestor) }]
}

/**
 * Every element whose text its own box or an ancestor cuts off.
 *
 * Truncation declared with an ellipsis or a line clamp is intentional when the full text is in the
 * element's `title` or `aria-label`; declared without either, it is reported as unnamed.
 * @param snapshot the measured page.
 * @returns one finding per clipping element.
 */
export const findClippedText = (snapshot: LayoutSnapshot): readonly ClipFinding[] =>
  snapshot.nodes
    .filter(
      (node: LayoutNode): boolean =>
        isReadableText(snapshot, node) &&
        !isVisuallyHiddenBox(node) &&
        !isInactiveText(snapshot, node) &&
        !isInTurn(snapshot, node),
    )
    .flatMap((node: LayoutNode): readonly ClipFinding[] => {
      if (!(hasHiddenOverflowX(node) || hasHiddenOverflowY(node))) {
        return ancestorClip(snapshot, node)
      }
      if (!declaresTruncation(node)) {
        return [{ node, isUnnamedTruncation: false }]
      }
      return hasFullTextName(node) || !hasTruncatedText(node) ? [] : [{ node, isUnnamedTruncation: true }]
    })

const rightEdge = (node: LayoutNode): number =>
  Math.max(
    ...node.rects.filter((rect: LayoutRect): boolean => hasArea(rect)).map((rect: LayoutRect): number => rect.right),
  )

const isWiderThan = (node: LayoutNode, width: number): boolean =>
  node.rects.some((rect: LayoutRect): boolean => hasArea(rect)) && rightEdge(node) > width

// A scroll container keeps what overflows it inside itself, so nothing beneath it widens the page.
const isContained = (snapshot: LayoutSnapshot, node: LayoutNode): boolean => {
  const parent: LayoutNode | undefined = snapshot.nodes[node.parent]
  return parent !== undefined && (parent.overflowX !== 'visible' || isContained(snapshot, parent))
}

/**
 * The outermost elements that make the page wider than its viewport.
 *
 * An element is reported when it reaches past the viewport and its parent does not, so a wide table is
 * named once rather than with every cell inside it. A fixed element is ignored: it never widens a page.
 * @param snapshot the measured page.
 * @returns the culprits, or an empty list when the page fits or no element can be blamed.
 */
export const findOverflowingElements = (snapshot: LayoutSnapshot): readonly LayoutNode[] =>
  snapshot.nodes.filter((node: LayoutNode): boolean => {
    const parent: LayoutNode | undefined = snapshot.nodes[node.parent]
    return (
      node.position !== 'fixed' &&
      isWiderThan(node, snapshot.viewportWidth) &&
      !isContained(snapshot, node) &&
      (parent === undefined || !isWiderThan(parent, snapshot.viewportWidth))
    )
  })

/** Text in a fixed box that runs past an edge of the viewport, where no scroll brings it into view. */
export interface OffscreenFinding {
  readonly node: LayoutNode
  /** The fixed box the text is set in, which stays where it is however the page scrolls. */
  readonly box: LayoutNode
  /** The first edge of the viewport the text runs past. */
  readonly edge: 'bottom' | 'left' | 'right' | 'top'
}

// How far, in CSS pixels, text may reach past the viewport's edge before it is cut off there: a rounding
// artefact of the text's own rects.
const OFFSCREEN_TOLERANCE: number = 1

const FIXED_POSITION: string = 'fixed'

const NO_TRANSFORM: string = 'none'

/**
 * The box that holds an element still against the viewport: the element itself or its nearest ancestor that is
 * fixed, as long as no ancestor of that box is transformed, which makes the transformed ancestor the containing
 * block the box is fixed in, so that it scrolls with the page.
 * @param snapshot the measured page.
 * @param node the element.
 * @returns the fixed box, or undefined when nothing holds the element still.
 */
export const fixedBoxOf = (snapshot: LayoutSnapshot, node: LayoutNode): LayoutNode | undefined => {
  const lineage: readonly LayoutNode[] = [node, ...ancestorsOf(snapshot, node)]
  const fixedIndex: number = lineage.findIndex((each: LayoutNode): boolean => each.position === FIXED_POSITION)
  if (fixedIndex === -1) {
    return undefined
  }
  const isHeldByTransform: boolean = lineage
    .slice(fixedIndex + 1)
    .some((ancestor: LayoutNode): boolean => ancestor.transform !== NO_TRANSFORM && ancestor.transform !== '')
  return isHeldByTransform ? undefined : lineage[fixedIndex]
}

/**
 * The part of the document the viewport showed when the page was measured, in document coordinates.
 * @param snapshot the measured page.
 * @returns the viewport's rectangle.
 */
export const viewportOf = (snapshot: LayoutSnapshot): LayoutRect => ({
  left: snapshot.scrollX,
  top: snapshot.scrollY,
  right: snapshot.scrollX + snapshot.viewportWidth,
  bottom: snapshot.scrollY + snapshot.viewportHeight,
})

const edgePast = (viewport: LayoutRect, rect: LayoutRect): OffscreenFinding['edge'] | undefined => {
  if (rect.right > viewport.right + OFFSCREEN_TOLERANCE) {
    return 'right'
  }
  if (rect.left < viewport.left - OFFSCREEN_TOLERANCE) {
    return 'left'
  }
  if (rect.bottom > viewport.bottom + OFFSCREEN_TOLERANCE) {
    return 'bottom'
  }
  return rect.top < viewport.top - OFFSCREEN_TOLERANCE ? 'top' : undefined
}

const offscreenEdgeOf = (snapshot: LayoutSnapshot, node: LayoutNode, box: LayoutNode): OffscreenFinding[] => {
  const viewport: LayoutRect = viewportOf(snapshot)
  const outer: LayoutRect | undefined = outerBoxOf(box)
  if (outer === undefined || !hasArea(intersectionOf(outer, viewport))) {
    return []
  }
  const edge: OffscreenFinding['edge'] | undefined = visibleLineBoxesOf(snapshot, node)
    .map((rect: LayoutRect): OffscreenFinding['edge'] | undefined => edgePast(viewport, rect))
    .find((each: OffscreenFinding['edge'] | undefined): boolean => each !== undefined)
  return edge === undefined ? [] : [{ node, box, edge }]
}

/**
 * Every element whose text runs past an edge of the viewport inside a fixed box, such as a dialog wider or taller
 * than the screen. A fixed box stays where it is however the page scrolls, so what of it lies past the viewport no
 * reader reaches, and it never widens the page for the overflow rule to see. Text a scrollable ancestor inside the
 * box can bring into view is trimmed to what that ancestor shows, and a box wholly outside the viewport, such as a
 * drawer parked off the screen until it opens, is not judged. Sticky boxes are not judged: they stay in the flow,
 * where scrolling reaches them.
 * @param snapshot the measured page.
 * @returns one finding per element, naming the first edge its text runs past.
 */
export const findOffscreenText = (snapshot: LayoutSnapshot): readonly OffscreenFinding[] =>
  snapshot.nodes
    .filter(
      (node: LayoutNode): boolean =>
        isReadableText(snapshot, node) &&
        !isVisuallyHiddenBox(node) &&
        !isInactiveText(snapshot, node) &&
        !isInTurn(snapshot, node),
    )
    .flatMap((node: LayoutNode): readonly OffscreenFinding[] => {
      const box: LayoutNode | undefined = fixedBoxOf(snapshot, node)
      return box === undefined ? [] : offscreenEdgeOf(snapshot, node, box)
    })
