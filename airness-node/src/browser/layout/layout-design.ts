// The page code that reads what the rules on labels, placeholders, links and the colour scheme judge. Each step runs
// in the page, handed there by its source with the rest of the layout tools, so it reads nothing outside its own
// parameters and the browser's globals. The verdicts are in layout-labels.ts, layout-links.ts and layout-scheme.ts.
//
// Colours are read by drawing them: a computed colour may be spelt in any colour space, and a translucent one says
// nothing without what lies beneath it, so each layer is painted on one pixel, the lowest first, and the pixel read.
import type { ColorBytes, DesignFacts, EntryFacts, LinkFacts } from './layout-facts.js'

/** An element, as far as these steps read one. */
interface DesignElement {
  readonly tagName: string
  readonly parentElement: DesignElement | null
  readonly children: ArrayLike<DesignElement>
  readonly childNodes: ArrayLike<{
    readonly nodeType: number
    readonly textContent: string | null
  }>
  readonly getAttribute: (name: string) => string | null
  readonly matches: (selectors: string) => boolean
  readonly closest: (selectors: string) => DesignElement | null
  readonly contains: (other: object) => boolean
  readonly querySelector: (selectors: string) => DesignElement | null
  readonly querySelectorAll: (selectors: string) => ArrayLike<DesignElement>
  readonly getBoundingClientRect: () => {
    readonly top: number
    readonly width: number
    readonly height: number
  }
  readonly checkVisibility: (options: {
    readonly opacityProperty: boolean
    readonly visibilityProperty: boolean
  }) => boolean
}

/** One colour laid over what is beneath it. */
interface Layer {
  readonly color: string
  readonly opacity: number
}

interface DesignStyle {
  readonly getPropertyValue: (property: string) => string
}

/** Which boxes around an element cut it: each, only one a positioned element is placed in, or none. */
type HeldBy = 'flow' | 'positioned' | 'window'

/** A label, or a box around it, on the way out to what holds both it and its field. */
interface HeldLabel {
  readonly element: DesignElement
  readonly field: DesignElement
  readonly heldBy: HeldBy
}

/** The steps of this file, each handed the others. */
export interface DesignTools {
  readonly paintedOf: (layers: readonly Layer[]) => ColorBytes
  readonly groundOf: (element: DesignElement, tools: DesignTools) => readonly Layer[] | undefined
  readonly isClippedAway: (style: DesignStyle) => boolean
  readonly isSeen: (element: DesignElement, tools: DesignTools) => boolean
  readonly heldByAt: (element: DesignElement, heldBy: HeldBy) => HeldBy
  readonly isHolding: (box: DesignStyle, held: HeldBy) => boolean
  readonly isCuttingAway: (box: DesignElement) => boolean
  readonly isHiddenAround: (label: HeldLabel, tools: DesignTools) => boolean
  readonly hasSeenText: (element: DesignElement, field: DesignElement, tools: DesignTools) => boolean
  readonly isTypedInto: (element: DesignElement) => boolean
  readonly labelsOf: (element: DesignElement) => readonly DesignElement[]
  readonly entryOf: (element: DesignElement, node: number, tools: DesignTools) => EntryFacts | undefined
  readonly linkOf: (element: DesignElement, node: number) => LinkFacts | undefined
  readonly schemeOf: () => string
  readonly largestPaintOf: () => Promise<DesignElement | undefined>
  readonly isLazyMain: (largest: DesignElement) => boolean
  readonly designOf: (
    elements: readonly DesignElement[],
    largest: DesignElement | undefined,
    tools: DesignTools,
  ) => DesignFacts
}

/** A field, with what only a form control has. */
interface FieldElement extends DesignElement {
  readonly value?: string
  readonly placeholder?: string
  readonly labels?: ArrayLike<DesignElement> | null
}

interface PixelContext {
  readonly fillRect: (left: number, top: number, width: number, height: number) => void
  readonly getImageData: (
    left: number,
    top: number,
    width: number,
    height: number,
  ) => { readonly data: ArrayLike<number> }
}

declare const document: {
  readonly body: DesignElement
  readonly documentElement: DesignElement
  readonly createElement: (tag: 'canvas') => { readonly getContext: (kind: '2d') => PixelContext | null }
  readonly querySelector: (selectors: string) => DesignElement | null
  readonly querySelectorAll: (selectors: string) => ArrayLike<DesignElement>
}
/** The list a paint observer hands over. */
interface PaintList {
  readonly getEntries: () => readonly { readonly element?: DesignElement | null }[]
}

interface PaintObserver {
  readonly observe: (options: { readonly type: string; readonly buffered: boolean }) => void
  readonly disconnect: () => void
}

declare const PerformanceObserver: {
  readonly supportedEntryTypes: readonly string[]
  new (callback: (list: PaintList) => void): PaintObserver
}
declare const CSS: { readonly escape: (text: string) => string }
declare const scrollY: number
declare const innerHeight: number
declare const innerWidth: number
declare const getComputedStyle: (element: DesignElement, pseudo?: string) => DesignStyle

const paintedOf = (layers: readonly Layer[]): ColorBytes => {
  const context: PixelContext | null = document.createElement('canvas').getContext('2d')
  if (context === null) {
    return [0, 0, 0, 0]
  }
  for (const layer of layers) {
    Reflect.set(context, 'globalAlpha', layer.opacity)
    Reflect.set(context, 'fillStyle', layer.color)
    context.fillRect(0, 0, 1, 1)
  }
  const [red = 0, green = 0, blue = 0, alpha = 0]: readonly number[] = Array.from(context.getImageData(0, 0, 1, 1).data)
  return [red, green, blue, alpha]
}

// The colours beneath an element's text, the lowest first, or undefined where a picture or a gradient is among them,
// or where nothing opaque is and the page may be dark, so the browser's own canvas shows.
const groundOf = (element: DesignElement, tools: DesignTools): readonly Layer[] | undefined => {
  const style: DesignStyle = getComputedStyle(element)
  if (style.getPropertyValue('background-image') !== 'none') {
    return undefined
  }
  const opaque: number = 255
  const alphaAt: number = 3
  const own: Layer = { color: style.getPropertyValue('background-color'), opacity: 1 }
  if (tools.paintedOf([own])[alphaAt] === opaque) {
    return [own]
  }
  if (element.parentElement === null) {
    return tools.schemeOf().includes('dark') ? undefined : [{ color: 'white', opacity: 1 }, own]
  }
  const beneath: readonly Layer[] | undefined = tools.groundOf(element.parentElement, tools)
  return beneath === undefined ? undefined : [...beneath, own]
}

const isClippedAway = (style: DesignStyle): boolean =>
  /^inset\((?:50|100)%/u.test(style.getPropertyValue('clip-path')) ||
  /^rect\((?:0px|1px)[ ,]/u.test(style.getPropertyValue('clip'))

// Whether a reader sees an element: drawn, larger than the pixel a visually hidden one is cut to, and not clipped away.
const isSeen = (element: DesignElement, tools: DesignTools): boolean => {
  const hiddenSize: number = 2
  const { width, height }: { readonly width: number; readonly height: number } = element.getBoundingClientRect()
  return (
    element.checkVisibility({ opacityProperty: true, visibilityProperty: true }) &&
    width > hiddenSize &&
    height > hiddenSize &&
    !tools.isClippedAway(getComputedStyle(element))
  )
}

// How a label is held by the boxes around it once its own position, or that of the box it was reached through, counts.
const heldByAt = (element: DesignElement, heldBy: HeldBy): HeldBy => {
  const position: string = getComputedStyle(element).getPropertyValue('position')
  if (position === 'fixed') {
    return 'window'
  }
  return position === 'absolute' ? 'positioned' : heldBy
}

// Whether an element held so is placed in a box, which can then cut it.
const isHolding = (box: DesignStyle, held: HeldBy): boolean =>
  held === 'flow' || (held === 'positioned' && box.getPropertyValue('position') !== 'static')

// Whether a box cuts what it holds to a pixel or to nothing. Neither an inline box nor one without a box cuts anything.
const isCuttingAway = (box: DesignElement): boolean => {
  const hiddenSize: number = 2
  const style: DesignStyle = getComputedStyle(box)
  const { width, height }: { readonly width: number; readonly height: number } = box.getBoundingClientRect()
  return (
    !['inline', 'contents'].includes(style.getPropertyValue('display')) &&
    ((width <= hiddenSize && style.getPropertyValue('overflow-x') !== 'visible') ||
      (height <= hiddenSize && style.getPropertyValue('overflow-y') !== 'visible'))
  )
}

// Whether a box around a label hides it: the box is clipped away, or cuts what it holds to nothing, as a visually hidden
// wrapper does while the text inside keeps its own size. A box that holds the field as well hides both or neither, as a
// closed panel does, so the walk ends there. A box cuts only what is placed in it: a label positioned against something
// further out, or against the window, escapes it.
const isHiddenAround = ({ element, field, heldBy }: HeldLabel, tools: DesignTools): boolean => {
  const box: DesignElement | null = element.parentElement
  if (box === null || box.contains(field)) {
    return false
  }
  const style: DesignStyle = getComputedStyle(box)
  const held: HeldBy = tools.heldByAt(element, heldBy)
  const isPlaced: boolean = tools.isHolding(style, held)
  return (
    tools.isClippedAway(style) ||
    (isPlaced && tools.isCuttingAway(box)) ||
    tools.isHiddenAround({ element: box, field, heldBy: isPlaced ? 'flow' : held }, tools)
  )
}

const hasSeenText = (element: DesignElement, field: DesignElement, tools: DesignTools): boolean => {
  const textNodeType: number = 3
  const hasOwn: boolean = Array.from(element.childNodes).some(
    (child: { readonly nodeType: number; readonly textContent: string | null }): boolean =>
      child.nodeType === textNodeType && (child.textContent ?? '').trim() !== '',
  )
  return (
    (hasOwn && tools.isSeen(element, tools) && !tools.isHiddenAround({ element, field, heldBy: 'flow' }, tools)) ||
    Array.from(element.children).some((child: DesignElement): boolean => tools.hasSeenText(child, field, tools))
  )
}

// A field a reader types into and would have to be told about: not a search box, whose button and place say what it
// is and which its role, its name or its own words tell, one a script alone fills, a cell of a table, whose headers name it, or one box of a code split over several.
const isTypedInto = (element: DesignElement): boolean => {
  const types: string =
    'textarea, input:not([type]), input:is([type="text" i], [type="email" i], [type="tel" i], [type="url" i], ' +
    '[type="password" i], [type="number" i], [type="date" i], [type="time" i], [type="datetime-local" i], ' +
    '[type="month" i], [type="week" i])'
  const told: string =
    ':disabled, [readonly], [aria-disabled="true"], [tabindex="-1"], [maxlength="1"], [role="searchbox"], ' +
    '[inputmode="search"], [enterkeyhint="search"], [name="q"], [name*="search" i], [id*="search" i], ' +
    '[class*="search" i], [aria-label*="search" i], [placeholder^="search" i]'
  const places: string = '[role="search"], search, td, th, [role="gridcell"], [role="cell"]'
  return element.matches(types) && !element.matches(told) && element.closest(places) === null
}

// What names a field on the page: its labels, what `aria-labelledby` points at, and the legend of a group that holds
// no other field.
const labelsOf = (element: DesignElement): readonly DesignElement[] => {
  const pointed: readonly DesignElement[] = (element.getAttribute('aria-labelledby') ?? '')
    .split(/\s+/u)
    .filter((id: string): boolean => id !== '')
    .flatMap((id: string): readonly DesignElement[] => {
      const named: DesignElement | null = document.querySelector(`[id="${CSS.escape(id)}"]`)
      return named === null ? [] : [named]
    })
  const group: DesignElement | null = element.closest('fieldset')
  const legend: DesignElement | null =
    group?.querySelectorAll('input:not([type="hidden"]), select, textarea').length === 1
      ? group.querySelector('legend')
      : null
  const field: FieldElement = element
  return [...Array.from(field.labels ?? []), ...pointed, ...(legend === null ? [] : [legend])]
}

const entryOf = (element: DesignElement, node: number, tools: DesignTools): EntryFacts | undefined => {
  if (!tools.isTypedInto(element)) {
    return undefined
  }
  const field: FieldElement = element
  const placeholder: string = (field.placeholder ?? '').trim()
  const ground: readonly Layer[] | undefined =
    placeholder === '' || (field.value ?? '') !== '' ? undefined : tools.groundOf(element, tools)
  const style: DesignStyle = getComputedStyle(element, '::placeholder')
  const drawn: Layer = {
    color: style.getPropertyValue('color'),
    opacity: Number(style.getPropertyValue('opacity') || '1'),
  }
  return {
    node,
    placeholder,
    isLabelled: tools
      .labelsOf(element)
      .some((label: DesignElement): boolean => tools.hasSeenText(label, element, tools)),
    colors: ground === undefined ? undefined : [tools.paintedOf([...ground, drawn]), tools.paintedOf(ground)],
  }
}

// A link and whether the section it names is on the page. A route a script keeps after the hash names none.
const linkOf = (element: DesignElement, node: number): LinkFacts | undefined => {
  const href: string | null = element.tagName.toLowerCase() === 'a' ? element.getAttribute('href') : null
  if (href === null) {
    return undefined
  }
  const address: string = href.trim()
  const section: string = /^#(?!$|top$|[/!]|:~:)/iu.test(address) ? address.slice(1) : ''
  const spelt = (): string => {
    try {
      return decodeURIComponent(section)
    } catch {
      return section
    }
  }
  const names: string = [section, spelt()]
    .map((name: string): string => `"${CSS.escape(name)}"`)
    .map((name: string): string => `[id=${name}], [name=${name}]`)
    .join(', ')
  return { node, address, isMissing: section !== '' && document.querySelector(names) === null }
}

const schemeOf = (): string => {
  const meta: string = document.querySelector('meta[name="color-scheme" i]')?.getAttribute('content') ?? ''
  return `${getComputedStyle(document.documentElement).getPropertyValue('color-scheme')} ${meta}`.toLowerCase()
}

// The element of the largest thing the page has painted so far, before a reader touched it, where the engine says so.
const largestPaintOf = async (): Promise<DesignElement | undefined> => {
  const kind: string = 'largest-contentful-paint'
  if (!PerformanceObserver.supportedEntryTypes.includes(kind)) {
    return undefined
  }
  const waitMs: number = 100
  return await new Promise<DesignElement | undefined>((resolve: (element: DesignElement | undefined) => void): void => {
    const observer: PaintObserver = new PerformanceObserver((list: PaintList): void => {
      observer.disconnect()
      resolve(list.getEntries().at(-1)?.element ?? undefined)
    })
    observer.observe({ type: kind, buffered: true })
    setTimeout((): void => {
      observer.disconnect()
      resolve(undefined)
    }, waitMs)
  })
}

// Whether the largest thing painted is a picture loaded lazily on the screen the page opened with, with no picture about as large loaded at once beside it:
// among equal pictures of a grid, the one the engine names is whichever was painted first. A story shows a component
// and no page, so nothing in it is the main picture of one.
const isLazyMain = (largest: DesignElement): boolean => {
  if (
    largest.tagName.toLowerCase() !== 'img' ||
    largest.getAttribute('data-airness-lazy') !== [innerWidth, innerHeight].join('x') ||
    largest.getBoundingClientRect().top + scrollY >= innerHeight ||
    Reflect.get(globalThis, '__STORYBOOK_PREVIEW__') !== undefined
  ) {
    return false
  }
  const alike: number = 0.9
  const areaOf = (element: DesignElement): number => {
    const { width, height }: { readonly width: number; readonly height: number } = element.getBoundingClientRect()
    return width * height
  }
  const area: number = areaOf(largest)
  return !Array.from(document.querySelectorAll('img:not([data-airness-lazy])')).some(
    (image: DesignElement): boolean =>
      areaOf(image) >= area * alike && image.getBoundingClientRect().top + scrollY < innerHeight,
  )
}

const designOf = (
  elements: readonly DesignElement[],
  largest: DesignElement | undefined,
  tools: DesignTools,
): DesignFacts => {
  const ground: readonly Layer[] | undefined = tools.groundOf(document.body, tools)
  return {
    entries: elements.flatMap((element: DesignElement, node: number): readonly EntryFacts[] => {
      const entry: EntryFacts | undefined = tools.entryOf(element, node, tools)
      return entry === undefined ? [] : [entry]
    }),
    links: elements.flatMap((element: DesignElement, node: number): readonly LinkFacts[] => {
      const link: LinkFacts | undefined = tools.linkOf(element, node)
      return link === undefined ? [] : [link]
    }),
    ground: ground === undefined ? undefined : tools.paintedOf(ground),
    colorScheme: tools.schemeOf(),
    lazyLargest: largest !== undefined && tools.isLazyMain(largest) ? elements.indexOf(largest) : -1,
  }
}

/** The steps, by the names the page hands them to each other under. */
export const DESIGN_STEPS: DesignTools = {
  paintedOf,
  groundOf,
  isClippedAway,
  isSeen,
  heldByAt,
  isHolding,
  isCuttingAway,
  isHiddenAround,
  hasSeenText,
  isTypedInto,
  labelsOf,
  entryOf,
  linkOf,
  schemeOf,
  largestPaintOf,
  isLazyMain,
  designOf,
}

/** The steps of a measurement of geometry alone, which judges none of these rules. */
export const NO_DESIGN_STEPS: Pick<DesignTools, 'designOf' | 'largestPaintOf'> = {
  largestPaintOf: (): Promise<undefined> => Promise.resolve(undefined),
  designOf: (): DesignFacts => ({ entries: [], links: [], ground: undefined, colorScheme: '', lazyLargest: -1 }),
}
