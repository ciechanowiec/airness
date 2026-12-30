// A line break of the markup drawn as an empty line at the top of a table cell (rule `leading-break`).
//
// An element whose `white-space` keeps line breaks, as `pre-line` does for a note a person typed, keeps those of its own
// markup too. Where the markup sets its content on a line below the tag, the page draws that break first, so the text of
// one cell starts a line lower than that of its neighbours. The markup reads as it always does, and nothing overflows.

import { isInTransparent } from '#src/browser/layout/layout-clip'
import { hasArea, type LayoutNode, type LayoutRect, type LayoutSnapshot } from '#src/browser/layout/layout-snapshot'
import { ancestorsOf } from '#src/browser/layout/layout-text'
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'

/** The rule such a line break is reported under. */
export const LEADING_BREAK_RULE: string = 'leading-break'

const HIDDEN: ReadonlySet<string> = new Set<string>(['hidden', 'collapse'])

/** What the page step below reads of an element. */
interface HoldingElement {
  readonly childNodes: ArrayLike<{ readonly nodeType: number; readonly textContent: string | null }>
}

/**
 * Whether an element draws a line break before anything it holds. `pre` is left out, since code is set in it as written.
 * @param element the element.
 * @param whitespace its computed `white-space`.
 * @returns true where its first node is text that starts with a line break the style keeps.
 */
export const startsWithBreak = (element: HoldingElement, whitespace: string): boolean => {
  const textNode: number = 3
  const first: HoldingElement['childNodes'][number] | undefined = element.childNodes[0]
  return (
    ['pre-line', 'pre-wrap', 'break-spaces'].includes(whitespace) &&
    first?.nodeType === textNode &&
    /^[\t ]*\n/u.test(first.textContent ?? '')
  )
}

/**
 * Whether an element is a cell of a table or lies in one.
 * @param snapshot the measured page.
 * @param node the element.
 * @returns true for a cell and for everything it holds.
 */
export const isInCell = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  [node, ...ancestorsOf(snapshot, node)].some((each: LayoutNode): boolean => each.isTableCell)

const isDrawn = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  node.rects.some((rect: LayoutRect): boolean => hasArea(rect)) &&
  !HIDDEN.has(node.visibility) &&
  !isInTransparent(snapshot, node)

/**
 * Elements of a table cell that draw a line break of their markup as an empty line (rule `leading-break`).
 * @param snapshot the measured page.
 * @returns one candidate per element.
 */
export const findLeadingBreaks = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  snapshot.nodes
    .filter(
      (node: LayoutNode): boolean =>
        node.startsWithBreak === true && isInCell(snapshot, node) && isDrawn(snapshot, node),
    )
    .map(
      (node: LayoutNode): CandidateFinding => ({
        rule: LEADING_BREAK_RULE,
        subjects: [node],
        message:
          `an empty line above the content of a table cell, drawn for a line break of the markup under white-space ` +
          `${node.whiteSpace}; set the content right after the tag, or the style on the text alone: ${node.label}`,
      }),
    )
