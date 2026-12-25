// What the measurement reads in full when a pass judges only the dialog it holds open.
//
// The dialog reflow pass measures a page at every width of the sweep with a dialog open, and keeps only the
// findings that name an element inside it (`isAboutOpenedDialog`). Every reflow rule judges an element by its own
// facts and its ancestors', and the overlap rule a pair of elements whose text meets: `ancestorsOf` and
// `isPaintedAfter` climb from the two, `isCoveredBy` asks whether one of them or an ancestor covers the other,
// and `keyOf` tells siblings apart by their index alone. A finding about the dialog can therefore name, or read,
// only these: the dialog and what it holds, every element whose own text reaches the region the dialog's text
// covers, since only such text can meet the dialog's, and the ancestors of both. The measurement describes those
// in full. Every other element is still listed in its place, so indices, parents and keys stay those of the
// whole page and a failure screenshot outlines the same elements, but it is described only by where it sits:
// on a page whose dialog is a small part of a large document, the measurement then costs in proportion to the
// dialog rather than to the document.
//
// The page functions are handed to the page with the rest of the layout tools, by their source, so each reads
// nothing outside its own parameters and the tools it is handed; the steps that read the document itself, the
// opened dialog and the rects of an element's text, are in `layout-elements.ts`.
import { isArray, isRecord } from '#src/json-shapes'
import type { LayoutNode, LayoutSnapshot } from './layout-snapshot.js'

/** A box relative to the viewport. */
interface ScopeBox {
  readonly left: number
  readonly top: number
  readonly right: number
  readonly bottom: number
}

/** A rect as the page reports it. */
export interface ScopeRect extends ScopeBox {
  readonly width: number
  readonly height: number
}

/** A text node, as far as its rects are read. */
export interface ScopeText {
  readonly textContent: string | null
}

/** An element, as far as the scope reads it. */
export interface ScopeElement {
  readonly tagName: string
  readonly parentElement: ScopeElement | null
  readonly contains: (other: ScopeElement) => boolean
  readonly getAttribute: (name: string) => string | null
}

/** The steps the scope uses, which the measurement hands it with the rest of its tools. */
export interface ScopeTools {
  readonly ownText: (element: ScopeElement, tools: ScopeTools) => readonly ScopeText[]
  readonly textRectsOf: (element: ScopeElement, tools: ScopeTools) => readonly ScopeRect[]
  readonly openedDialogOf: () => ScopeElement | null
}

/** Where an element sits among the measured elements. */
export interface ElementPlace {
  readonly index: number
  readonly parent: number
}

/** What the page reports of an element outside the scope: where it sits, its tag and any exemption it declares. */
export interface UnmeasuredElement extends ElementPlace {
  readonly tag: string
  readonly exemption: string | undefined
  readonly exemptionReason: string
  readonly isUnmeasured: true
}

/**
 * The elements the measurement describes in full while a pass holds a dialog open: the dialog and what it holds,
 * every element whose own text reaches the box around the dialog's text, and the ancestors of both.
 * @param elements the measured elements, in document order.
 * @param tools the steps that find the dialog and read an element's own text.
 * @returns the elements to describe, or undefined when no dialog is held open, which describes every element.
 */
export const openedDialogScope = (
  elements: readonly ScopeElement[],
  tools: ScopeTools,
): ReadonlySet<ScopeElement> | undefined => {
  const dialog: ScopeElement | null = tools.openedDialogOf()
  if (dialog === null) {
    return undefined
  }
  // A pixel either way of the box keeps the rounding of the rects the rules compare from leaving out a neighbour
  // whose text meets the dialog's by more than the overlap rule's tolerance.
  const margin: number = 2
  const inside: readonly ScopeElement[] = elements.filter((element: ScopeElement): boolean => dialog.contains(element))
  const rects: readonly ScopeRect[] = inside.flatMap((element: ScopeElement): readonly ScopeRect[] =>
    tools.textRectsOf(element, tools),
  )
  const reach: ScopeBox | undefined =
    rects.length === 0
      ? undefined
      : {
          left: Math.min(...rects.map((rect: ScopeRect): number => rect.left)) - margin,
          top: Math.min(...rects.map((rect: ScopeRect): number => rect.top)) - margin,
          right: Math.max(...rects.map((rect: ScopeRect): number => rect.right)) + margin,
          bottom: Math.max(...rects.map((rect: ScopeRect): number => rect.bottom)) + margin,
        }
  const neighbours: readonly ScopeElement[] =
    reach === undefined
      ? []
      : elements.filter(
          (element: ScopeElement): boolean =>
            !dialog.contains(element) &&
            tools
              .textRectsOf(element, tools)
              .some(
                (rect: ScopeRect): boolean =>
                  rect.left < reach.right &&
                  rect.right > reach.left &&
                  rect.top < reach.bottom &&
                  rect.bottom > reach.top,
              ),
        )
  const lineage = (element: ScopeElement | null): readonly ScopeElement[] =>
    element === null ? [] : [element, ...lineage(element.parentElement)]
  return new Set<ScopeElement>([
    ...lineage(dialog),
    ...inside,
    ...neighbours.flatMap((neighbour: ScopeElement): readonly ScopeElement[] => lineage(neighbour)),
  ])
}

/**
 * The scope of a measurement that judges the whole page: no scope, so every element is described.
 * @returns undefined.
 */
export const wholePage = (): ReadonlySet<ScopeElement> | undefined => undefined

/**
 * What the page reports of an element outside the scope.
 * @param element the element.
 * @param place where it sits among the measured elements.
 * @returns its place, its tag and the exemption it declares.
 */
export const unmeasuredOf = (element: ScopeElement, place: ElementPlace): UnmeasuredElement => ({
  index: place.index,
  parent: place.parent,
  tag: element.tagName.toLowerCase(),
  exemption: element.getAttribute('data-airness-layout') ?? undefined,
  exemptionReason: (element.getAttribute('data-airness-layout-reason') ?? '').trim(),
  isUnmeasured: true,
})

const NO_BORDER: LayoutNode['borders']['top'] = { width: 0, style: 'none', color: 'rgba(0, 0, 0, 0)' }

/** The facts of an element that renders nothing, which every element outside the scope reports. */
const RENDERS_NOTHING: Omit<LayoutNode, 'exemption' | 'exemptionReason' | 'index' | 'label' | 'parent' | 'tag'> = {
  rects: [],
  textRects: [],
  words: [],
  ownTexts: [],
  splitWords: [],
  lineHeight: 0,
  text: '',
  display: 'none',
  visibility: 'hidden',
  opacity: 1,
  position: 'static',
  zIndex: 'auto',
  transform: 'none',
  rotate: 'none',
  backgroundColor: 'rgba(0, 0, 0, 0)',
  backgroundImage: 'none',
  backdropFilter: 'none',
  insets: { top: undefined, right: undefined, bottom: undefined, left: undefined },
  stuckOffset: { x: 0, y: 0 },
  isBackgroundClippedToText: false,
  boxShadow: 'none',
  borders: { top: NO_BORDER, right: NO_BORDER, bottom: NO_BORDER, left: NO_BORDER },
  corners: { topLeft: 0, topRight: 0, bottomRight: 0, bottomLeft: 0 },
  isTableCell: false,
  control: undefined,
  field: undefined,
  isAriaHidden: false,
  isInert: false,
  isInOpenedDialog: false,
  isClipped: false,
  overflowX: 'visible',
  overflowY: 'visible',
  textOverflow: 'clip',
  lineClamp: 'none',
  scrollWidth: 0,
  clientWidth: 0,
  scrollHeight: 0,
  clientHeight: 0,
  title: '',
  ariaLabel: '',
  fontSize: 0,
  fontFamily: '',
  textAlign: 'start',
  textAlignLast: 'auto',
  textTransform: 'none',
  whiteSpace: 'normal',
  textWrapStyle: '',
  media: undefined,
  flow: {
    order: '0',
    flexDirection: 'row',
    flexWrap: 'nowrap',
    gridAutoFlow: 'row',
    gridLines: ['auto', 'auto', 'auto', 'auto'],
    direction: 'ltr',
    writingMode: 'horizontal-tb',
  },
}

/**
 * The node a rule reads for an element outside the scope: one that renders nothing, so no rule judges it, and
 * that no element described in full lies inside, since the scope holds the ancestors of every element it holds.
 * @param element what the page reported of it.
 * @returns the node, in its place.
 */
const unmeasuredNode = (element: UnmeasuredElement): LayoutNode => ({
  ...RENDERS_NOTHING,
  index: element.index,
  parent: element.parent,
  label: element.tag,
  tag: element.tag,
  exemption: element.exemption,
  exemptionReason: element.exemptionReason,
})

/**
 * What the page code answers: a snapshot still waiting for the route it was taken on, whose elements outside the
 * measurement's scope are reported only by where they sit.
 */
export interface MeasuredPage extends Omit<LayoutSnapshot, 'nodes' | 'route'> {
  readonly nodes: readonly (LayoutNode | UnmeasuredElement)[]
}

const MEASURED_NUMBERS: readonly string[] = [
  'viewportWidth',
  'viewportHeight',
  'scrollWidth',
  'scrollHeight',
  'scrollX',
  'scrollY',
]

// Each element is read as the page code that wrote it describes it.
/**
 * Whether the page answered with a measurement: its numbers, the style of its root and the lists of its elements,
 * fonts and cells of digits.
 * @param value what the page answered.
 * @returns true for a measurement.
 */
export const isMeasuredPage = (value: unknown): value is MeasuredPage =>
  isRecord(value) &&
  MEASURED_NUMBERS.every((key: string): boolean => typeof value[key] === 'number') &&
  typeof value['rootBackground'] === 'string' &&
  typeof value['rootOverflowX'] === 'string' &&
  isArray(value['nodes']) &&
  isArray(value['fontFaces']) &&
  isArray(value['digitCells'])

/**
 * The snapshot the rules read of what the page answered: each element as the page described it, or, outside the
 * measurement's scope, as `unmeasuredNode` stands in for it.
 * @param measured what the page answered.
 * @param route the location to record the snapshot under.
 * @returns the snapshot.
 */
export const snapshotOf = (measured: MeasuredPage, route: string): LayoutSnapshot => ({
  ...measured,
  nodes: measured.nodes.map(
    (node: LayoutNode | UnmeasuredElement): LayoutNode => ('isUnmeasured' in node ? unmeasuredNode(node) : node),
  ),
  route,
})
