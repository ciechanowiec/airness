// A thick edge on one side of a rounded box (rule `rounded-edge`).
//
// A box marked by one thick coloured side, such as a card or a select with a 4px stripe at its start, bends that
// stripe around its rounded corners into a bracket. It is the most worn mark of a generic interface, and the bend
// reads as a slip rather than a mark. A side is thick when it draws a border at least 2 CSS pixels wide and more than
// a pixel wider than the side across from it, or when an inset shadow with no blur and no spread is offset along one
// axis by at least 2 CSS pixels, which draws a stripe on the side it is offset from. The rule fails a rendered box
// with exactly one thick side whose two corners are rounded by more than a pixel. A box framed on every side, a box
// whose thick side meets square corners, and a stripe on two sides pass, as do a tab's underline or a table cell's
// mark, which meet no rounded corner. Mark a status or a kind by a dot, an icon or a tint of the whole box instead.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import {
  hasBorderOn,
  isVisibleColor,
  type LayoutCorners,
  type LayoutNode,
  type LayoutSide,
  type LayoutSnapshot,
} from './layout-snapshot.js'
import { isRendered } from './media-rules.js'

/** The rule a thick edge on one side of a rounded box is reported under. */
export const ROUNDED_EDGE_RULE: string = 'rounded-edge'

/** The narrowest edge, in CSS pixels, that reads as a stripe rather than a hairline. */
const THICK_EDGE: number = 2

/** The smallest radius, in CSS pixels, a corner bends a stripe at. */
const ROUNDED_CORNER: number = 2

const ACROSS: Readonly<Record<LayoutSide, LayoutSide>> = { top: 'bottom', right: 'left', bottom: 'top', left: 'right' }

const CORNERS: Readonly<Record<LayoutSide, readonly (keyof LayoutCorners)[]>> = {
  top: ['topLeft', 'topRight'],
  right: ['topRight', 'bottomRight'],
  bottom: ['bottomLeft', 'bottomRight'],
  left: ['topLeft', 'bottomLeft'],
}

const SIDES: readonly LayoutSide[] = ['top', 'right', 'bottom', 'left']

const widthOn = (node: LayoutNode, side: LayoutSide): number => (hasBorderOn(node, side) ? node.borders[side].width : 0)

const thickBorders = (node: LayoutNode): readonly LayoutSide[] =>
  SIDES.filter(
    (side: LayoutSide): boolean =>
      widthOn(node, side) >= THICK_EDGE && widthOn(node, side) > widthOn(node, ACROSS[side]) + 1,
  )

const PIXELS: string = 'px'
const INSET: string = 'inset'

// Whether a piece of a shadow list stops inside a colour's parentheses, so the comma after it belongs to the colour.
const isOpen = (text: string): boolean => text.split('(').length > text.split(')').length

// The shadows of a computed `box-shadow`, split at the commas between shadows and never at a colour's own.
const shadowsOf = (value: string): readonly string[] =>
  value
    .split(',')
    .reduce((shadows: readonly string[], piece: string): readonly string[] => {
      const last: string | undefined = shadows.at(-1)
      return last !== undefined && isOpen(last) ? [...shadows.slice(0, -1), `${last},${piece}`] : [...shadows, piece]
    }, [])
    .map((shadow: string): string => shadow.trim())

interface ShadowOffsets {
  readonly horizontal: number
  readonly vertical: number
  readonly blur: number
  readonly spread: number
}

// The words of a shadow: its lengths, the inset keyword, and the colour, whose own words hold no length.
const wordsOf = (shadow: string): readonly string[] => shadow.split(/\s+/u)

const isLength = (word: string): boolean => word.endsWith(PIXELS)

const offsetsOf = (shadow: string): ShadowOffsets => {
  const [horizontal = 0, vertical = 0, blur = 0, spread = 0]: readonly number[] = wordsOf(shadow)
    .filter((word: string): boolean => isLength(word))
    .map((word: string): number => Number(word.slice(0, -PIXELS.length)))
  return { horizontal, vertical, blur, spread }
}

// Whether an inset shadow draws a sharp stripe along one side: no blur, no spread, offset along one axis alone.
const isStripe = (offsets: ShadowOffsets): boolean =>
  offsets.blur === 0 &&
  offsets.spread === 0 &&
  (offsets.horizontal === 0) !== (offsets.vertical === 0) &&
  Math.abs(offsets.horizontal + offsets.vertical) >= THICK_EDGE

const sideOf = (offsets: ShadowOffsets): LayoutSide => {
  if (offsets.horizontal !== 0) {
    return offsets.horizontal > 0 ? 'left' : 'right'
  }
  return offsets.vertical > 0 ? 'top' : 'bottom'
}

// The side an inset shadow draws a stripe on, or undefined for a shadow that draws none or draws around the box.
// What is left of a shadow once the keyword and the lengths are gone is its colour, written first or last.
const stripeOf = (shadow: string): LayoutSide | undefined => {
  const words: readonly string[] = wordsOf(shadow)
  const offsets: ShadowOffsets = offsetsOf(shadow)
  const color: string = words.filter((word: string): boolean => word !== INSET && !isLength(word)).join(' ')
  return words.includes(INSET) && isVisibleColor(color) && isStripe(offsets) ? sideOf(offsets) : undefined
}

const thickSides = (node: LayoutNode): readonly LayoutSide[] => {
  const stripes: readonly LayoutSide[] =
    node.boxShadow === 'none'
      ? []
      : shadowsOf(node.boxShadow).flatMap((shadow: string): readonly LayoutSide[] => {
          const side: LayoutSide | undefined = stripeOf(shadow)
          return side === undefined ? [] : [side]
        })
  return [...new Set<LayoutSide>([...thickBorders(node), ...stripes])]
}

const isRoundedOn = (node: LayoutNode, side: LayoutSide): boolean =>
  CORNERS[side].every((corner: keyof LayoutCorners): boolean => node.corners[corner] >= ROUNDED_CORNER)

/**
 * Every rendered box with one thick side whose corners are rounded.
 * @param snapshot the measured page.
 * @returns one candidate per box, naming the side.
 */
export const findRoundedEdges = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  snapshot.nodes.flatMap((node: LayoutNode): readonly CandidateFinding[] => {
    const sides: readonly LayoutSide[] = thickSides(node)
    const [side] = sides
    return side === undefined || sides.length !== 1 || !isRoundedOn(node, side) || !isRendered(snapshot, node)
      ? []
      : [
          {
            rule: ROUNDED_EDGE_RULE,
            subjects: [node],
            message:
              `a thick ${side} edge bends around the rounded corners of its box into a bracket; ` +
              `mark it by a dot, an icon or a tint instead: ${node.label}`,
          },
        ]
  })
