// What the rendering pass holds a page to: what it draws stays cheap to draw again as it moves. Three rules judge
// it, each from facts the browser reports rather than from a frame rate, which changes with the machine and
// the moment: a filter or mask redrawn on every frame (rule `filter-in-motion`), composited layers that hold
// more of the device's graphics memory than the page's content needs (rule `layer-area`), and a scroll that
// has the browser compute the style of the whole document again (rule `document-restyle`). The page is
// loaded with normal motion and nothing held still, at a phone's width and a desktop's, since a page may turn
// its effects off on a small screen; it is sampled still and across two scroll steps. Everything that decides
// a verdict is here.
//
// WHY A MOVING FILTER IS A DEFECT. A blur, a drop shadow, a backdrop filter or a mask is drawn from the pixels
// of everything under it. While those pixels stay put, the browser keeps the result and moves it whole; once
// anything inside the filtered element moves, or the filter itself is animated, it is computed again on every
// frame. A large blur that moves costs the same even with nothing inside it. On a slow graphics chip that
// work is what drops a page's frames and leaves a panel half drawn while it climbs over another.
//
// WHY LAYERS ARE COUNTED BY AREA. A layer of its own lets the compositor move an element without painting it
// again, and costs a texture the size of the element. A few small ones cost nothing a device notices; many, or
// one far larger than the screen, hold so much memory that a phone's browser may discard the page. Only the
// part of each layer within a viewport of what is shown counts, since a browser draws no further ahead; the
// document's own layer, its scrolling areas and the viewport are what every page has, and are not counted. Nor is
// a video or a canvas the browser composites only because it is one: that texture is the content itself, which no
// author choice short of removing it makes smaller, so only a promotion beyond it counts. Nor is a layer the browser
// gives an element only because it is drawn over another layer, which keeps the page painted in order: the layer
// under it, which the author promoted, is counted, and the one over it goes with it.
//
// WHY A MASK OVER WHAT SLIDES IS NOT A DEFECT. A mask is no more than an alpha the compositor multiplies what lies
// under it by, drawn once. While everything moving inside it, and the masked element itself, moves only by a
// transform or its opacity, which the compositor applies without painting again, the browser keeps the mask and
// the content as they are and blends them anew on each frame, as it does any two layers. A blur or a drop shadow
// spreads each pixel over its neighbours, so it is computed again whatever moves.
//
// WHY A WHOLE-DOCUMENT RESTYLE IS A DEFECT. A change to the style of one element has the browser compute again
// the style of that element and of whatever reads the change. A value every element inherits - a custom property
// set on the root, by a script or by a rule such as `:root:has(...)` - is read by all of them, so changing it
// while the page scrolls has the browser compute every element's style again in the middle of the scroll, which on
// a phone stalls the page and then lets it leap. The count is the browser's own: each style recalculation reports
// how many elements it computed again, which depends on the page and not on how fast the machine is. A class or an
// attribute on the root read only through descendant selectors is not such a change: the browser computes again
// only the elements those selectors match. Below a few hundred elements, a whole restyle costs nothing a device
// notices.
//
// The pass judges one rule more, whose verdict is decided in `text-resampling-policy`: text drawn through a
// transform that shows nothing but resamples it (rule `text-resampled`).

import type { Viewport } from '#src/browser/scan/browser-findings'
import { MOTION_MIN_AREA } from '#src/browser/sweep/interaction/reduced-motion-policy'
import { TEXT_RESAMPLED_RULE } from './text-resampling-policy.js'

/** The rules the rendering pass judges, on one route per template rather than on every route. */
export const RENDERING_RULES: readonly string[] = [
  'filter-in-motion',
  'layer-area',
  'document-restyle',
  TEXT_RESAMPLED_RULE,
]

// A filtered property animated by the element's own keyframes, as CSS names it.
const FILTERED_PROPERTY: RegExp = /(?:^|-)(?:filter|mask)/u

/** What the browser reports about an element drawn through a filter, a backdrop filter or a mask. */
export interface FilterFacts {
  /** Its border box, in CSS pixels. */
  readonly width: number
  readonly height: number
  /** Whether its `filter` blurs or casts a drop shadow. */
  readonly hasBlur: boolean
  /** Whether it filters what lies behind it (`backdrop-filter`). */
  readonly hasBackdrop: boolean
  /** Whether it is masked (`mask-image`, or its prefixed name). */
  readonly hasMask: boolean
  /** Whether it was animated, or its placement changed, while the page was sampled. */
  readonly isMoving: boolean
  /** Whether an element inside it was animated, or its placement changed, while the page was sampled. */
  readonly hasMovingInside: boolean
  /**
   * Whether everything that moved, it and what is inside it, moved only by a transform or its opacity, which the
   * compositor applies without painting again.
   */
  readonly hasOnlyCompositedMotion: boolean
  /**
   * Whether its own `filter` is set and it is, or holds, content that paints frames of its own: a canvas, or a
   * video that is playing. A backdrop filter reads what lies behind the element, and the compositor applies a mask
   * to what it is handed, so neither is drawn again for such content.
   */
  readonly hasRepaintingMedia: boolean
  /** The CSS properties its own running animations change. */
  readonly animatedProperties: readonly string[]
}

const REPAIR: string = 'draw the effect once, as an image or a still gradient, or keep what moves outside it'

// The filter and mask properties the element's own animations change.
const animatedFilters = (facts: FilterFacts): readonly string[] =>
  facts.animatedProperties.filter((property: string): boolean => FILTERED_PROPERTY.test(property))

// How a finding names the effects an element is drawn through.
const effectsOf = (facts: FilterFacts): string =>
  [
    { name: 'filter', isSet: facts.hasBlur },
    { name: 'backdrop filter', isSet: facts.hasBackdrop },
    { name: 'mask', isSet: facts.hasMask },
  ]
    .filter((effect: { readonly name: string; readonly isSet: boolean }): boolean => effect.isSet)
    .map((effect: { readonly name: string; readonly isSet: boolean }): string => effect.name)
    .join(' and ') || 'filter'

// Whether the element is only masked and everything that moves, inside it or itself, slides or fades, which the
// compositor blends with the mask kept as it was drawn.
const isMaskOverSliding = (facts: FilterFacts): boolean =>
  facts.hasMask && !facts.hasBlur && !facts.hasBackdrop && facts.hasOnlyCompositedMotion

// How many viewports a moving blur covers, or zero when it is no larger than one, does not blur or stays put.
const movingBlurViewports = (facts: FilterFacts, viewport: Viewport): number => {
  const screens: number = (facts.width * facts.height) / (viewport.width * viewport.height)
  return (facts.hasBlur || facts.hasBackdrop) && facts.isMoving && screens > 1 ? screens : 0
}

/**
 * What is wrong with an element drawn through a filter or a mask (rule `filter-in-motion`): its own animation
 * changes the filter or the mask; its filter is drawn over a canvas or a playing video, whose every new frame
 * computes it again; something inside it moves, so the filter is computed again on every frame; or it blurs over
 * more than the viewport and itself moves. Moving includes a clip path a script changes, which paints again. An element smaller than a fingertip target is not
 * judged, nor one that stays still with everything inside it, nor a mask over what only slides or fades.
 * @param label the element, as a finding names it.
 * @param facts what the browser reports about it.
 * @param viewport the viewport it was sampled at.
 * @returns the message, or undefined when nothing about it is redrawn each frame.
 */
export const filterInMotionMessage = (label: string, facts: FilterFacts, viewport: Viewport): string | undefined => {
  if (facts.width * facts.height < MOTION_MIN_AREA) {
    return undefined
  }
  const animated: readonly string[] = animatedFilters(facts)
  if (animated.length > 0) {
    return `${label} animates its own ${animated.join(', ')}, which is computed again on every frame; ${REPAIR}`
  }
  if (facts.hasRepaintingMedia) {
    return (
      `${label} is drawn through a filter over a canvas or a playing video, whose every new frame computes the ` +
      `filter again; ${REPAIR}`
    )
  }
  if (facts.hasMovingInside && !isMaskOverSliding(facts)) {
    return (
      `${label} is drawn through a ${effectsOf(facts)} over content that moves, so the effect is computed again ` +
      `on every frame; ${REPAIR}`
    )
  }
  const screens: number = movingBlurViewports(facts, viewport)
  return screens > 0
    ? `${label} blurs over ${String(Math.round(screens))} viewports and moves, so the blur is computed again on ` +
        `every frame; ${REPAIR}`
    : undefined
}

/** What the browser reports about one composited layer. */
export interface CompositedLayer {
  /** The layer's size, in CSS pixels. */
  readonly width: number
  readonly height: number
  /** The centre of the element it draws, in CSS pixels of the viewport; undefined for a layer of no element. */
  readonly centreX: number | undefined
  readonly centreY: number | undefined
  /** Whether it draws content of its own, which is what takes a texture. */
  readonly drawsContent: boolean
  /** Why the browser gave it a layer of its own, as Chromium names its reasons. */
  readonly reasons: readonly string[]
  /** Whether it draws the document itself. */
  readonly isDocument: boolean
  /** The element it draws, as a finding names it. */
  readonly label: string
}

// The reasons every page's own layers carry: the document's scrolling, a scrolling area's, the viewport's and
// their scrollbars'. A layer with nothing beyond these is not one the author promoted.
const STRUCTURAL_REASONS: ReadonlySet<string> = new Set<string>([
  'Root',
  'RootScroller',
  'OverflowScrolling',
  'Viewport',
  'Scrollbar',
  'ScrollbarLayer',
  'ViewportScrollbar',
])

// The reasons a video or a canvas carries for being one, which the content needs rather than the author chose.
const MEDIA_REASONS: ReadonlySet<string> = new Set<string>(['Video', 'Canvas'])

// The reasons the browser gives an element for being drawn over another layer, which keeps the page painted in
// order rather than being any choice of the author's.
const FORCED_REASONS: ReadonlySet<string> = new Set<string>(['Overlap', 'AssumedOverlap'])

const isPromoted = (layer: CompositedLayer): boolean =>
  layer.drawsContent &&
  !layer.isDocument &&
  layer.centreX !== undefined &&
  layer.reasons.some(
    (reason: string): boolean =>
      !(STRUCTURAL_REASONS.has(reason) || MEDIA_REASONS.has(reason) || FORCED_REASONS.has(reason)),
  )

// The part of a layer that lies within a viewport of what is shown on every side.
const nearArea = (layer: CompositedLayer, viewport: Viewport): number => {
  const halves: number = 2
  const centreX: number = layer.centreX ?? 0
  const centreY: number = layer.centreY ?? 0
  const left: number = Math.max(-viewport.width, centreX - layer.width / halves)
  const right: number = Math.min(viewport.width * halves, centreX + layer.width / halves)
  const top: number = Math.max(-viewport.height, centreY - layer.height / halves)
  const bottom: number = Math.min(viewport.height * halves, centreY + layer.height / halves)
  return Math.max(0, right - left) * Math.max(0, bottom - top)
}

/** One promoted layer and how many viewports of it count. */
export interface LayerShare {
  readonly label: string
  readonly viewports: number
}

/** How many viewports' worth of promoted layers a page keeps near what it shows. */
export interface LayerMeasure {
  readonly viewports: number
  /** The largest layers, largest first. */
  readonly largest: readonly LayerShare[]
}

// How many of the largest layers a finding names: enough to point at the cause, few enough to read.
const NAMED_LAYERS: number = 3

/**
 * How many viewports' worth of composited layers the author promoted, counting only what lies within a
 * viewport of what is shown.
 * @param layers every layer the browser composited.
 * @param viewport the viewport.
 * @returns the measure.
 */
export const layerMeasure = (layers: readonly CompositedLayer[], viewport: Viewport): LayerMeasure => {
  const screen: number = viewport.width * viewport.height
  const shares: readonly LayerShare[] = layers
    .filter((layer: CompositedLayer): boolean => isPromoted(layer))
    .map(
      (layer: CompositedLayer): LayerShare => ({ label: layer.label, viewports: nearArea(layer, viewport) / screen }),
    )
    .filter((share: LayerShare): boolean => share.viewports > 0)
  return {
    viewports: shares.reduce((sum: number, share: LayerShare): number => sum + share.viewports, 0),
    largest: shares
      .toSorted((first: LayerShare, second: LayerShare): number => second.viewports - first.viewports)
      .slice(0, NAMED_LAYERS),
  }
}

const HUNDREDTHS: number = 100

const viewportsOf = (count: number): string => String(Math.round(count * HUNDREDTHS) / HUNDREDTHS)

/**
 * What is wrong with a page whose promoted layers exceed the budget (rule `layer-area`).
 * @param measure the page's largest measure across its samples.
 * @param budget how many viewports' worth it may keep.
 * @returns the message, or undefined within the budget.
 */
export const layerAreaMessage = (measure: LayerMeasure, budget: number): string | undefined =>
  measure.viewports <= budget
    ? undefined
    : `composited layers cover ${viewportsOf(measure.viewports)} viewports near what is shown, beyond the ` +
      `budget of ${String(budget)}; the largest: ` +
      measure.largest
        .map((share: LayerShare): string => `${share.label} (${viewportsOf(share.viewports)})`)
        .join(', ') +
      '; drop will-change and promoting transforms from what does not move, and keep layers no larger than they show'

/** The arguments of a trace event, as far as a style recalculation's are read. */
interface TraceArguments {
  /** The frame whose document a style recalculation began in. */
  readonly beginData?: { readonly frame?: string }
  /** How many elements a style recalculation computed again. */
  readonly elementCount?: number
}

/** One event of a Chromium trace, as far as the rendering pass reads it. */
export interface TraceEvent {
  readonly name: string
  /** The phase: `X` for a complete event, `B` and `E` for the begin and end of one on the same thread. */
  readonly ph: string
  readonly tid: number
  readonly args?: TraceArguments
}

const fieldOf = (value: unknown, name: string): unknown =>
  typeof value === 'object' && value !== null ? Reflect.get(value, name) : undefined

// One raw event's arguments, as far as a style recalculation's are read.
const argumentsOf = (raw: unknown): TraceArguments => {
  const given: unknown = fieldOf(raw, 'args')
  const frame: unknown = fieldOf(fieldOf(given, 'beginData'), 'frame')
  const elementCount: unknown = fieldOf(given, 'elementCount')
  return {
    ...(typeof frame === 'string' && { beginData: { frame } }),
    ...(typeof elementCount === 'number' && { elementCount }),
  }
}

/**
 * The events of a trace as the protocol hands them over, each read as far as the pass reads one; an event
 * without a name, a phase or a thread is left out.
 * @param raw the events, as untyped objects.
 * @returns the events read.
 */
export const traceEventsOf = (raw: readonly unknown[]): readonly TraceEvent[] =>
  raw.flatMap((event: unknown): readonly TraceEvent[] => {
    const name: unknown = fieldOf(event, 'name')
    const ph: unknown = fieldOf(event, 'ph')
    const tid: unknown = fieldOf(event, 'tid')
    return typeof name === 'string' && typeof ph === 'string' && typeof tid === 'number'
      ? [{ name, ph, tid, args: argumentsOf(event) }]
      : []
  })

// The trace event of one style recalculation, which reports how many elements it computed again.
const STYLE_RECALCULATION: string = 'UpdateLayoutTree'

// The event that closes a recalculation begun at the given index: the next end on the same thread.
const endOf = (recalculations: readonly TraceEvent[], index: number): TraceEvent | undefined => {
  const begun: TraceEvent | undefined = recalculations[index]
  return recalculations
    .slice(index + 1)
    .find((later: TraceEvent): boolean => later.ph === 'E' && later.tid === begun?.tid)
}

// The event that carries a recalculation's count: a complete one itself, a begun one its end, any other none.
const closingOf = (recalculations: readonly TraceEvent[], index: number): TraceEvent | undefined => {
  const event: TraceEvent | undefined = recalculations[index]
  if (event?.ph === 'X') {
    return event
  }
  return event?.ph === 'B' ? endOf(recalculations, index) : undefined
}

// The element counts of the style recalculations of one frame. A complete event carries the frame and the
// count together; a begun event carries the frame and its end, the next on the same thread, the count.
const recalculationCounts = (events: readonly TraceEvent[], frame: string): readonly number[] => {
  const recalculations: readonly TraceEvent[] = events.filter(
    (event: TraceEvent): boolean => event.name === STYLE_RECALCULATION,
  )
  return recalculations.flatMap((event: TraceEvent, index: number): readonly number[] => {
    if (event.args?.beginData?.frame !== frame) {
      return []
    }
    const closing: TraceEvent | undefined = closingOf(recalculations, index)
    return closing === undefined ? [] : [closing.args?.elementCount ?? 0]
  })
}

/**
 * The most elements any one style recalculation of a frame computed again.
 * @param events the trace recorded while the page was sampled.
 * @param frame the frame whose document is judged, as the trace names it.
 * @returns the largest count, or zero when the frame recalculated no style.
 */
export const largestRecalculation = (events: readonly TraceEvent[], frame: string): number =>
  Math.max(0, ...recalculationCounts(events, frame))

/** An attribute of the root or of the body that changed while the page was sampled. */
export interface RootAttributeChange {
  readonly element: 'html' | 'body'
  readonly attribute: string
}

/** What the browser reports about the style recalculations of a page while it scrolled. */
export interface RestyleFacts {
  /** The most elements one style recalculation computed again. */
  readonly restyled: number
  /** How many elements the document holds. */
  readonly elements: number
  /** The attributes of the root and of the body that changed meanwhile, each once. */
  readonly rootChanges: readonly RootAttributeChange[]
}

/** The share of the document one recalculation may compute again before it is the whole document's. */
const RESTYLE_SHARE: number = 0.5

/** The fewest elements a recalculation must compute again to be judged: below it, a whole restyle is cheap. */
const RESTYLE_MIN_ELEMENTS: number = 300

const PERCENT: number = 100

// How a finding names what changed on the root and the body: each element with its attributes, in order.
const rootChangesOf = (changes: readonly RootAttributeChange[]): string =>
  (['html', 'body'] as const)
    .map((element: 'html' | 'body'): string => {
      const attributes: readonly string[] = changes
        .filter((change: RootAttributeChange): boolean => change.element === element)
        .map((change: RootAttributeChange): string => change.attribute)
      return attributes.length === 0 ? '' : `${element} changed ${attributes.join(', ')}`
    })
    .filter((text: string): boolean => text !== '')
    .join(' and ')

/**
 * What is wrong with a page whose scroll has the browser compute the style of most of its document again (rule
 * `document-restyle`): one recalculation computed again at least half of its elements, and at least a few hundred.
 * @param facts what the browser reports about the page while it scrolled.
 * @returns the message, or undefined when no recalculation reached the whole document.
 */
export const documentRestyleMessage = (facts: RestyleFacts): string | undefined => {
  // A document read after the scroll may hold fewer elements than a recalculation during it computed.
  const total: number = Math.max(facts.elements, facts.restyled)
  if (facts.restyled < RESTYLE_MIN_ELEMENTS || facts.restyled < total * RESTYLE_SHARE) {
    return undefined
  }
  const share: number = Math.round((facts.restyled / total) * PERCENT)
  const changed: string = rootChangesOf(facts.rootChanges)
  return (
    `a style recalculation while the page scrolled computed again ${String(facts.restyled)} of its ` +
    `${String(total)} elements (${String(share)}%)` +
    (changed === '' ? '' : `, while ${changed}`) +
    '; keep state that changes as the page scrolls off the root and the body, on the element it belongs to, and ' +
    'let what reads it reach it through a sibling or a descendant selector rather than an inherited custom ' +
    'property or :root:has()'
  )
}
