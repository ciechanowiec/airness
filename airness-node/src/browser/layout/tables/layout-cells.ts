// The content of a table cell painted over what a neighbouring cell shows (rule `cell-overflow`).
//
// A column too narrow for a button, a badge or a name that may not wrap lets it run past the cell's edge, over the
// text or the control of the next cell. The page stays as wide as it was and no box clips anything, so neither the
// overflow nor the clipping rule sees it. Text over text is `text-overlap` already, whatever holds the two, and the
// touching-box rule compares the content of a cell only with the rest of that cell. What is left, and judged here, is
// a pair of which at least one side is painted as something other than text.
//
// Only paint counts. A cell's content that runs over the padding of the next cell meets nothing, and a control or a
// link that draws no background and no border shows only its text. A box laid over the page on purpose, such as an open
// menu, a dialog or a pinned column, is a layer of its own, and only what lies in one layer is compared. A neighbouring
// cell that paints an opaque ground over what runs into it hides it, and the two do not meet either.

import { intersectionOf, isInTransparent, outerBoxOf, visibleRectsOf } from '#src/browser/layout/layout-clip'
import {
  hasArea,
  hasBorderOn,
  hasPaintedBackground,
  isAncestorOf,
  isInTurn,
  type LayoutNode,
  type LayoutRect,
  type LayoutSide,
  type LayoutSnapshot,
} from '#src/browser/layout/layout-snapshot'
import {
  ancestorsOf,
  findOverlappingText,
  isCoveredBy,
  isReadableText,
  type TextFinding,
  visibleLineBoxesOf,
} from '#src/browser/layout/layout-text'
import { isRendered } from '#src/browser/layout/media-rules'
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'

/** The rule content painted over a neighbouring cell's is reported under. */
export const CELL_OVERFLOW_RULE: string = 'cell-overflow'

/** How far, in CSS pixels, two painted things may intersect before they overlap, which rounding alone can make them. */
const OVERLAP_TOLERANCE: number = 2

// The positions that take a box out of the flow of its table and lay it over the page.
const LAYERED: ReadonlySet<string> = new Set<string>(['absolute', 'fixed', 'sticky'])

const SIDES: readonly LayoutSide[] = ['top', 'right', 'bottom', 'left']

type Paint = 'control' | 'shape' | 'text'

/** One thing a cell paints, with the cells around it. */
interface CellContent {
  readonly node: LayoutNode
  readonly paint: Paint
  readonly rects: readonly LayoutRect[]
  /** Every cell that holds it, nearest first: more than one in a table inside a table. */
  readonly cells: readonly LayoutNode[]
  /** The nearest box laid over the page that holds it, or undefined for content of the page itself. */
  readonly layer: LayoutNode | undefined
}

// A Tailwind shadow of no colour is still a computed shadow, so a shadow alone is not taken for paint.
const isDrawn = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  hasPaintedBackground(snapshot, node) || SIDES.some((side: LayoutSide): boolean => hasBorderOn(node, side))

// A checkbox, a radio button and a slider are drawn by the browser, whatever their computed background and border.
const isDrawnByBrowser = (node: LayoutNode): boolean => node.tag === 'input' && node.control === undefined

// A link drawn as a box is a button to a reader, whatever it holds. One with a line on some sides alone is underlined.
const isBoxedLink = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  node.tag === 'a' &&
  (hasPaintedBackground(snapshot, node) || SIDES.every((side: LayoutSide): boolean => hasBorderOn(node, side)))

const isRasterMedia = (node: LayoutNode): boolean => node.media !== undefined && !node.media.isVector

const isControl = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  isDrawnByBrowser(node) ||
  (!node.isTableCell && (isBoxedLink(snapshot, node) || (node.control !== undefined && isDrawn(snapshot, node))))

const isShape = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  isRasterMedia(node) || (!node.isTableCell && node.textRects.length > 0 && isDrawn(snapshot, node))

const paintOf = (snapshot: LayoutSnapshot, node: LayoutNode): Paint | undefined => {
  if (isControl(snapshot, node)) {
    return 'control'
  }
  return isShape(snapshot, node) ? 'shape' : undefined
}

// What of an element a reader sees painted: its own text, and its box where it draws one.
const contentOf = (snapshot: LayoutSnapshot, node: LayoutNode): readonly CellContent[] => {
  const lineage: readonly LayoutNode[] = [node, ...ancestorsOf(snapshot, node)]
  const cells: readonly LayoutNode[] = lineage.filter((each: LayoutNode): boolean => each.isTableCell)
  if (
    cells.length === 0 ||
    !isRendered(snapshot, node) ||
    isInTransparent(snapshot, node) ||
    isInTurn(snapshot, node)
  ) {
    return []
  }
  const place: Pick<CellContent, 'cells' | 'layer' | 'node'> = {
    node,
    cells,
    layer: lineage.find((each: LayoutNode): boolean => LAYERED.has(each.position)),
  }
  const paint: Paint | undefined = paintOf(snapshot, node)
  return [
    ...(paint === undefined ? [] : [{ ...place, paint, rects: visibleRectsOf(snapshot, node, node.rects) }]),
    ...(isReadableText(snapshot, node)
      ? [{ ...place, paint: 'text' as const, rects: visibleLineBoxesOf(snapshot, node) }]
      : []),
  ]
}

const isPast = (rect: LayoutRect, box: LayoutRect): boolean =>
  rect.left < box.left - OVERLAP_TOLERANCE ||
  rect.right > box.right + OVERLAP_TOLERANCE ||
  rect.top < box.top - OVERLAP_TOLERANCE ||
  rect.bottom > box.bottom + OVERLAP_TOLERANCE

const isRunningOut = (content: CellContent): boolean =>
  content.cells.some((cell: LayoutNode): boolean => {
    const box: LayoutRect | undefined = outerBoxOf(cell)
    return box !== undefined && content.rects.some((rect: LayoutRect): boolean => isPast(rect, box))
  })

// The outermost cell that holds the one and not the other, which is where the two tables they lie in part.
const ownCellOf = (content: CellContent, other: CellContent): LayoutNode | undefined =>
  content.cells.findLast((cell: LayoutNode): boolean => !other.cells.includes(cell))

/** The content of one cell painted over the content of another. */
interface CellOverflow {
  readonly from: LayoutNode
  readonly over: LayoutNode
  readonly content: CellContent
  readonly beneath: CellContent
  /** How far across the two overlap, in CSS pixels. */
  readonly width: number
}

const overlapWithin = (content: CellContent, beneath: CellContent, cell: LayoutRect): LayoutRect | undefined =>
  content.rects
    .flatMap((rect: LayoutRect): readonly LayoutRect[] =>
      beneath.rects.map((other: LayoutRect): LayoutRect => intersectionOf(intersectionOf(rect, other), cell)),
    )
    .find(
      (shared: LayoutRect): boolean =>
        shared.right - shared.left > OVERLAP_TOLERANCE && shared.bottom - shared.top > OVERLAP_TOLERANCE,
    )

// What the ground of the other cell covers is out of sight on purpose. What a control or a badge in it covers is cut off.
const overflowOnto = (
  snapshot: LayoutSnapshot,
  content: CellContent,
  beneath: CellContent,
): readonly CellOverflow[] => {
  const from: LayoutNode | undefined = ownCellOf(content, beneath)
  const over: LayoutNode | undefined = ownCellOf(beneath, content)
  const cell: LayoutRect | undefined = over === undefined ? undefined : outerBoxOf(over)
  if (from === undefined || over === undefined || cell === undefined || content.layer !== beneath.layer) {
    return []
  }
  const shared: LayoutRect | undefined = overlapWithin(content, beneath, cell)
  return shared === undefined || isCoveredBy(snapshot, content.node, over, shared)
    ? []
    : [{ from, over, content, beneath, width: shared.right - shared.left }]
}

// Text and controls are what a neighbour can be hidden of, and a control that runs out is hidden itself by the badge or
// the photograph it meets, since the page paints the later cell last. Text beneath text is another rule's.
const isJudgedPair = (content: CellContent, beneath: CellContent): boolean =>
  content.paint === 'control' || beneath.paint === 'control' || (content.paint === 'shape' && beneath.paint === 'text')

const isTextOverlap = (snapshot: LayoutSnapshot, texts: readonly TextFinding[], overflow: CellOverflow): boolean => {
  const isIn = (cell: LayoutNode, node: LayoutNode): boolean => cell === node || isAncestorOf(snapshot, cell, node)
  return texts.some(
    ({ first, second }: TextFinding): boolean =>
      (isIn(overflow.from, first) && isIn(overflow.over, second)) ||
      (isIn(overflow.from, second) && isIn(overflow.over, first)),
  )
}

const isFirstOfItsCells = (overflow: CellOverflow, index: number, all: readonly CellOverflow[]): boolean =>
  all.findIndex((each: CellOverflow): boolean => each.from === overflow.from && each.over === overflow.over) === index

/**
 * Content of a table cell painted past the cell's edge over the text or a control of another cell, or a control that
 * meets a badge or a photograph there (rule `cell-overflow`). A pair of cells whose text overlaps is left to
 * `text-overlap`, which names the two texts.
 * @param snapshot the measured page.
 * @returns one candidate per pair of cells, naming what runs out and what it covers.
 */
export const findCellOverflow = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => {
  const contents: readonly CellContent[] = snapshot.nodes.some((node: LayoutNode): boolean => node.isTableCell)
    ? snapshot.nodes
        .flatMap((node: LayoutNode): readonly CellContent[] => contentOf(snapshot, node))
        .filter((content: CellContent): boolean => content.rects.some((rect: LayoutRect): boolean => hasArea(rect)))
    : []
  const overflows: readonly CellOverflow[] = contents
    .filter((content: CellContent): boolean => isRunningOut(content))
    .flatMap((content: CellContent): readonly CellOverflow[] =>
      contents
        .filter((beneath: CellContent): boolean => isJudgedPair(content, beneath))
        .flatMap((beneath: CellContent): readonly CellOverflow[] => overflowOnto(snapshot, content, beneath)),
    )
    .filter((overflow: CellOverflow, index: number, all: readonly CellOverflow[]): boolean =>
      isFirstOfItsCells(overflow, index, all),
    )
  const texts: readonly TextFinding[] = overflows.length === 0 ? [] : findOverlappingText(snapshot)
  return overflows
    .filter((overflow: CellOverflow): boolean => !isTextOverlap(snapshot, texts, overflow))
    .map(
      ({ content, beneath, width }: CellOverflow): CandidateFinding => ({
        rule: CELL_OVERFLOW_RULE,
        subjects: [content.node, beneath.node],
        message:
          `content of a table cell runs ${String(width)}px over what the next cell shows; widen the column, or let ` +
          `the table scroll sideways: ${content.node.label}  <->  ${beneath.node.label}`,
      }),
    )
}
