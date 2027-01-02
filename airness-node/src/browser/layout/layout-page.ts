// The browser surface the layout scan's page code touches, and the steps it hands itself as `tools`, declared
// rather than taken from lib.dom for the reason `settle.ts` records. layout.ts holds the steps themselves and joins
// their source into the page function; these are only the shapes they agree on.
import type { DesignTools } from './layout-design.js'
import type { DigitCell } from './layout-facts.js'
import type { fieldOf } from './layout-fields.js'
import type { nameOf } from './layout-names.js'
import type { overrideStyle, PageInlineStyle } from './layout-override.js'
import type { pendingSourceOf, placeholderOf } from './layout-reserved.js'
import type { ElementPlace, UnmeasuredElement } from './layout-scope.js'
import type {
  FontFaceFacts,
  LayoutBorders,
  LayoutControl,
  LayoutCorners,
  LayoutNode,
  LayoutRect,
  MediaFacts,
  SplitWord,
} from './layout-snapshot.js'
import type { SizesTools, SourceSizes } from './layout-sources.js'
import type { stuckOffsetOf } from './layout-stuck.js'
import type { flowOf, PageStyle } from './layout-style.js'
import type { startsWithBreak } from './tables/layout-breaks.js'
import type { BesideTools, FlowNode, tokenAround } from './tables/layout-words.js'

export interface PageRect {
  readonly left: number
  readonly top: number
  readonly right: number
  readonly bottom: number
}

export type PageText = FlowNode

export interface PageRange {
  readonly setStart: (node: PageText, offset: number) => void
  readonly setEnd: (node: PageText, offset: number) => void
  readonly getClientRects: () => ArrayLike<PageRect>
}

export interface PageBox {
  readonly width: number
  readonly height: number
}

export interface PageElement {
  readonly tagName: string
  readonly style: PageInlineStyle
  readonly id: string
  readonly namespaceURI: string | null
  readonly classList: ArrayLike<string>
  readonly parentElement: PageElement | null
  readonly childNodes: ArrayLike<PageText>
  readonly textContent: string | null
  readonly scrollWidth: number
  readonly clientWidth: number
  readonly scrollHeight: number
  readonly clientHeight: number
  readonly getAttribute: (name: string) => string | null
  readonly contains: (other: object) => boolean
  readonly matches: (selectors: string) => boolean
  readonly checkVisibility: (options: {
    readonly opacityProperty: boolean
    readonly visibilityProperty: boolean
  }) => boolean
  readonly closest: (selectors: string) => PageElement | null
  readonly getClientRects: () => ArrayLike<PageRect>
  readonly querySelector: (selectors: string) => PageElement | null
  readonly querySelectorAll: (selectors: string) => ArrayLike<PageElement>
  readonly children: ArrayLike<PageElement>
  readonly getBoundingClientRect: () => PageBox & { readonly top: number }
  readonly cloneNode: (isDeep: boolean) => PageElement
  readonly removeAttribute: (name: string) => void
  readonly setAttribute: (name: string, value: string) => void
  readonly before: (node: PageElement) => void
  readonly append: (node: PageElement) => void
  readonly remove: () => void
  readonly complete?: boolean
  readonly naturalWidth?: number
  readonly naturalHeight?: number
  readonly currentSrc?: string
}

/** Where an element sits among the measured elements, and the source sizes its media are judged by. */
export interface NodeContext {
  readonly index: number
  readonly parent: number
  readonly sources: SourceSizes
}

/** An element's own text, and how the block it is set in lays out its lines. */
export type OwnText = Pick<
  LayoutNode,
  | 'ownTexts'
  | 'splitWords'
  | 'startsWithBreak'
  | 'textAlign'
  | 'textAlignLast'
  | 'textRects'
  | 'textTransform'
  | 'textWrapStyle'
  | 'whiteSpace'
  | 'words'
>

/** The steps that list the measured elements of a page and name where one sits among them. */
export interface ElementTools {
  readonly isClosedDetails: (element: PageElement) => boolean
  readonly isHiddenByDisclosure: (element: PageElement, tools: ElementTools) => boolean
  readonly isOutsideView: (element: PageElement, roots: readonly PageElement[]) => boolean
  readonly measuredElements: (tools: ElementTools) => readonly PageElement[]
  readonly keyOfElement: (element: PageElement, tools: ElementTools) => string
}

/** The steps of the page code, each handed the others. */
export interface LayoutTools extends SizesTools, ElementTools, DesignTools, BesideTools {
  readonly roundRects: (rects: ArrayLike<PageRect>) => readonly LayoutRect[]
  readonly ownText: (element: PageElement, tools: LayoutTools) => readonly PageText[]
  readonly textOf: (element: PageElement, style: PageStyle, tools: LayoutTools) => OwnText
  readonly cellOf: (element: PageElement) => PageElement | null
  readonly canBreakWords: (element: PageElement, style: PageStyle, tools: LayoutTools) => boolean
  readonly startsWithBreak: typeof startsWithBreak
  readonly splitWordsOf: (texts: readonly PageText[], hyphens: string, tools: LayoutTools) => readonly SplitWord[]
  readonly tokenAround: typeof tokenAround
  readonly bordersOf: (style: PageStyle) => LayoutBorders
  readonly cornersOf: (style: PageStyle, width: number) => LayoutCorners
  readonly controlOf: (element: PageElement) => LayoutControl | undefined
  readonly fieldOf: typeof fieldOf
  readonly formFactsOf: (element: PageElement, tools: LayoutTools) => Pick<LayoutNode, 'control' | 'field'>
  readonly digitCellsOf: (elements: readonly PageElement[]) => readonly DigitCell[]
  readonly lineHeightOf: (style: PageStyle) => number
  readonly nameOf: typeof nameOf
  readonly labelOf: (element: PageElement, tools: LayoutTools) => string
  readonly paintOrderOf: (style: PageStyle) => Pick<LayoutNode, 'opacity' | 'rotate' | 'transform' | 'zIndex'>
  readonly isClippedToTextOf: (style: PageStyle) => boolean
  readonly pinningOf: (style: PageStyle) => Pick<LayoutNode, 'backdropFilter' | 'insets'>
  readonly flowOf: typeof flowOf
  readonly overrideStyle: typeof overrideStyle
  readonly stuckOffsetOf: typeof stuckOffsetOf
  readonly describe: (element: PageElement, context: NodeContext, tools: LayoutTools) => LayoutNode
  readonly pendingSourceOf: typeof pendingSourceOf
  readonly placeholderOf: typeof placeholderOf
  readonly reservedBoxOf: (element: PageElement, tools: LayoutTools) => PageBox
  readonly contentSizeOf: (box: PageBox, style: PageStyle) => Pick<MediaFacts, 'contentHeight' | 'contentWidth'>
  readonly weightOf: (source: string) => number
  readonly loadedSourceOf: (
    element: PageElement,
    sources: SourceSizes,
    tools: LayoutTools,
  ) => Pick<MediaFacts, 'encodedBytes' | 'isVector' | 'naturalHeight' | 'naturalWidth'>
  readonly mediaOf: (
    element: PageElement,
    style: PageStyle,
    sources: SourceSizes,
    tools: LayoutTools,
  ) => MediaFacts | undefined
  /** The elements to describe in full, or undefined for every one. */
  readonly scopeOf: (elements: readonly PageElement[], tools: LayoutTools) => ReadonlySet<unknown> | undefined
  readonly textRectsOf: (element: PageElement, tools: LayoutTools) => readonly PageRect[]
  readonly openedDialogOf: () => PageElement | null
  readonly unmeasuredOf: (element: PageElement, place: ElementPlace) => UnmeasuredElement
  readonly fontFacesOf: () => readonly FontFaceFacts[]
}
