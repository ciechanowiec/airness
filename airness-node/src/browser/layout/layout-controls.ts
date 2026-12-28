// A button beside a field that does not stand level with the field's box (rule `control-level`).
//
// A row of a form sets a button beside the field it acts on, as a search box beside its "Search" or a file input
// beside its "Upload". The two read as one line only when they line up: their tops, their bottoms or their middles
// level, within a pixel. A button a few pixels lower than the box beside it looks broken, and it is usually so for
// a reason no reader sees, such as padding a field's wrapper keeps under its box or a margin that guessed the height
// of the label above the box.
//
// A field's box is what the reader sees: the field itself where it paints one, or else the nearest of its two
// closest ancestors that paints one and holds no other control, as the label that draws a search box around its
// input does. A button is a control the page reports as one, or a link drawn as a box. The rule compares each
// button with the nearest field box on each side of it in the same line: beside it, apart from it, at most 48 CSS
// pixels away, and overlapping it from top to bottom. A field taller than any button, such as a text area with its
// button at its foot, passes where their bottoms level. Only controls of one layer are compared: an open dialog stands
// over the page, and a sticky or fixed box stays while the page scrolls beneath it, so a button in either and a field
// of the page only happen to share a line of the screen. Only controls a reader can see are compared: a button a scroll
// container holds past its edge, as a row scrolled up out of a long table, lies at the measured line of a field outside
// the container but stands beside nothing.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import { visibleRectsOf } from './layout-clip.js'
import type { PageElement } from './layout-page.js'
import {
  hasPaintedBox,
  type LayoutControl,
  type LayoutNode,
  type LayoutRect,
  type LayoutSnapshot,
} from './layout-snapshot.js'
import { ancestorsOf } from './layout-text.js'
import { isRendered } from './media-rules.js'

/** The rule a button not level with the field beside it is reported under. */
export const CONTROL_LEVEL_RULE: string = 'control-level'

/** How far, in CSS pixels, two edges may lie apart and still read as level. */
const LEVEL_TOLERANCE: number = 1

/** How far apart, in CSS pixels, a button and a field may stand and still be one row's neighbours. */
const NEIGHBOUR_GAP: number = 48

/** A middle is the sum of a box's two edges halved, so two middles are compared as twice the tolerance apart. */
const EDGES_OF_A_MIDDLE: number = 2

/** The positions that keep a box in place while the page scrolls beneath it. */
const PINNED_POSITIONS: ReadonlySet<string> = new Set<string>(['sticky', 'fixed'])

/** How many ancestors of a field are looked through for the box that draws it. */
const BOX_ANCESTORS: number = 2

/**
 * What a form control is to a reader. A field takes a value typed or chosen into a box: a select, a text area, and
 * every input but the hidden one and those that draw a mark or a slider rather than a box. A button is a `<button>`,
 * an input that submits, resets or is pressed, and any element with the role `button`. It runs in the page with the
 * other layout steps, so it reads nothing outside its parameter.
 * @param element the element measured.
 * @returns `field`, `button`, or undefined for an element that is no control.
 */
export const controlOf = (element: PageElement): LayoutControl | undefined => {
  if (element.getAttribute('role') === 'button') {
    return 'button'
  }
  const tag: string = element.tagName.toLowerCase()
  if (tag !== 'input') {
    const byTag: Readonly<Record<string, LayoutControl>> = { button: 'button', select: 'field', textarea: 'field' }
    return byTag[tag]
  }
  const byType: Readonly<Record<string, LayoutControl | undefined>> = {
    submit: 'button',
    reset: 'button',
    button: 'button',
    image: 'button',
    hidden: undefined,
    checkbox: undefined,
    radio: undefined,
    range: undefined,
    color: undefined,
  }
  const type: string = (element.getAttribute('type') ?? '').toLowerCase()
  return Object.hasOwn(byType, type) ? byType[type] : 'field'
}

interface Placed {
  readonly node: LayoutNode
  readonly rect: LayoutRect
  /** The dialog or the pinned box the control lies in, or undefined for a control of the page itself. */
  readonly layer: LayoutNode | undefined
}

// The nearest dialog, sticky or fixed box an element is or lies in, which is the layer it is seen in, or undefined on
// the page itself.
const layerOf = (snapshot: LayoutSnapshot, node: LayoutNode): LayoutNode | undefined =>
  [node, ...ancestorsOf(snapshot, node)].find(
    (candidate: LayoutNode): boolean => candidate.tag === 'dialog' || PINNED_POSITIONS.has(candidate.position),
  )

// The one rect of an element laid out in one piece, or undefined for one that wraps or draws nothing.
const rectOf = (node: LayoutNode): LayoutRect | undefined => (node.rects.length === 1 ? node.rects[0] : undefined)

const isButton = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  node.control === 'button' || (node.tag === 'a' && hasPaintedBox(snapshot, node))

// Whether an element holds a control other than the given one, which makes it a row rather than a field's box.
const containsOtherControl = (snapshot: LayoutSnapshot, holder: LayoutNode, field: LayoutNode): boolean =>
  snapshot.nodes.some(
    (node: LayoutNode): boolean =>
      node !== field &&
      (node.control !== undefined || isButton(snapshot, node)) &&
      ancestorsOf(snapshot, node).includes(holder),
  )

const boxOf = (snapshot: LayoutSnapshot, field: LayoutNode): LayoutNode => {
  if (hasPaintedBox(snapshot, field)) {
    return field
  }
  const drawn: LayoutNode | undefined = ancestorsOf(snapshot, field)
    .slice(0, BOX_ANCESTORS)
    .find((ancestor: LayoutNode): boolean => hasPaintedBox(snapshot, ancestor))
  return drawn === undefined || containsOtherControl(snapshot, drawn, field) ? field : drawn
}

// A control is placed where it lies in one piece and some of it shows past every ancestor that clips it.
const placed = (snapshot: LayoutSnapshot, node: LayoutNode, layer: LayoutNode | undefined): readonly Placed[] => {
  const rect: LayoutRect | undefined = rectOf(node)
  return rect === undefined || visibleRectsOf(snapshot, node, [rect]).length === 0 ? [] : [{ node, rect, layer }]
}

const isVerticalOverlap = (first: LayoutRect, second: LayoutRect): boolean =>
  Math.min(first.bottom, second.bottom) > Math.max(first.top, second.top)

const isInside = (inner: LayoutRect, outer: LayoutRect): boolean =>
  inner.left >= outer.left && inner.right <= outer.right && inner.top >= outer.top && inner.bottom <= outer.bottom

// The gap from a button to a field on its left (negative side) or right, or undefined where they overlap across.
const gapBetween = (button: LayoutRect, field: LayoutRect): number | undefined => {
  if (field.right <= button.left + LEVEL_TOLERANCE) {
    return button.left - field.right
  }
  return field.left >= button.right - LEVEL_TOLERANCE ? field.left - button.right : undefined
}

const nearestOnSide = (button: Placed, fields: readonly Placed[], isLeft: boolean): Placed | undefined =>
  fields
    .filter((field: Placed): boolean => {
      const gap: number | undefined = gapBetween(button.rect, field.rect)
      const isOnLeft: boolean = field.rect.right <= button.rect.left + LEVEL_TOLERANCE
      return (
        field.layer === button.layer &&
        gap !== undefined &&
        gap <= NEIGHBOUR_GAP &&
        isOnLeft === isLeft &&
        isVerticalOverlap(button.rect, field.rect) &&
        !isInside(button.rect, field.rect) &&
        !isInside(field.rect, button.rect)
      )
    })
    .sort(
      (first: Placed, second: Placed): number =>
        (gapBetween(button.rect, first.rect) ?? 0) - (gapBetween(button.rect, second.rect) ?? 0),
    )[0]

const isLevel = (first: LayoutRect, second: LayoutRect): boolean =>
  Math.abs(first.top - second.top) <= LEVEL_TOLERANCE ||
  Math.abs(first.bottom - second.bottom) <= LEVEL_TOLERANCE ||
  Math.abs(first.top + first.bottom - second.top - second.bottom) <= LEVEL_TOLERANCE * EDGES_OF_A_MIDDLE

const offset = (edge: string, distance: number): string => {
  const lower: string = distance > 0 ? 'lower' : 'higher'
  return distance === 0 ? `${edge} level` : `${edge} ${String(Math.abs(distance))}px ${lower}`
}

const findingOf = (button: Placed, field: Placed): CandidateFinding => ({
  rule: CONTROL_LEVEL_RULE,
  subjects: [button.node, field.node],
  message:
    `button not level with the field beside it (${offset('top', button.rect.top - field.rect.top)}, ` +
    `${offset('bottom', button.rect.bottom - field.rect.bottom)}): ${button.node.label}  <->  ${field.node.label}`,
})

/**
 * Every button that stands beside a field's box in one line without lining up with it.
 * @param snapshot the measured page.
 * @returns one candidate per button and field it is not level with, naming the button and the field's box.
 */
export const findUnlevelControls = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => {
  const rendered: readonly LayoutNode[] = snapshot.nodes.filter((node: LayoutNode): boolean =>
    isRendered(snapshot, node),
  )
  const fields: readonly Placed[] = rendered
    .filter((node: LayoutNode): boolean => node.control === 'field')
    .flatMap((node: LayoutNode): readonly Placed[] => placed(snapshot, boxOf(snapshot, node), layerOf(snapshot, node)))
  return rendered
    .filter((node: LayoutNode): boolean => isButton(snapshot, node))
    .flatMap((node: LayoutNode): readonly Placed[] => placed(snapshot, node, layerOf(snapshot, node)))
    .flatMap((button: Placed): readonly CandidateFinding[] =>
      [nearestOnSide(button, fields, true), nearestOnSide(button, fields, false)]
        .filter((field: Placed | undefined): field is Placed => field !== undefined)
        .filter((field: Placed): boolean => !isLevel(button.rect, field.rect))
        .map((field: Placed): CandidateFinding => findingOf(button, field)),
    )
}
