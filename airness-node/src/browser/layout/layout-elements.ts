// Which elements of a page the layout measurement lists, in document order, the key that names where one sits among
// them, and what it reads of the document to choose those it describes in full while a pass holds a dialog open
// (`layout-scope.ts`).
//
// The functions are handed to the page with the rest of the layout tools, by their source, so each reads nothing
// outside its own parameters, the browser globals declared below and the tools it is handed.
import type { ElementTools, PageElement } from './layout-page.js'
import type { ScopeElement, ScopeRect, ScopeText, ScopeTools } from './layout-scope.js'

/** A range over one text node. */
interface ScopeRange {
  readonly setStart: (node: ScopeText, offset: number) => void
  readonly setEnd: (node: ScopeText, offset: number) => void
  readonly getClientRects: () => ArrayLike<ScopeRect>
}

// The browser globals the page functions below read, declared for the reason `settle.ts` records.
declare const document: {
  readonly body: PageElement
  readonly querySelector: (selectors: string) => ScopeElement | null
  readonly querySelectorAll: (selectors: string) => ArrayLike<PageElement>
  readonly createRange: () => ScopeRange
}

/**
 * Whether the element is a closed disclosure.
 * @param element the element.
 * @returns true for a `<details>` without `open`.
 */
export const isClosedDetails = (element: PageElement): boolean =>
  element.tagName.toLowerCase() === 'details' && element.getAttribute('open') === null

// The first direct summary stays visible. Every other branch of a closed disclosure is unpainted,
// even when an inner disclosure is open or a browser reports nonempty rectangles for its text.
/**
 * Whether a closed disclosure around the element leaves it unpainted.
 * @param element the element.
 * @param tools the steps that read a disclosure.
 * @returns true for an element of a closed disclosure's hidden branch.
 */
export const isHiddenByDisclosure = (element: PageElement, tools: ElementTools): boolean => {
  const parent: PageElement | null = element.parentElement
  if (parent === null) {
    return false
  }
  const isClosedBody: boolean = tools.isClosedDetails(parent) && parent.querySelector(':scope > summary') !== element
  return isClosedBody || tools.isHiddenByDisclosure(parent, tools)
}

// Outside a marked view only the ancestors that hold it are measured; on a page with no mark, every
// element is. The attribute is spelt out because this runs in the page: `browser-scope.ts` sets it.
/**
 * Whether the element lies outside every marked view and holds none of them.
 * @param element the element.
 * @param roots the marked views, read once for every element of a measurement.
 * @returns true for an element the measurement leaves out.
 */
export const isOutsideView = (element: PageElement, roots: readonly PageElement[]): boolean =>
  roots.length > 0 && !roots.some((root: PageElement): boolean => root.contains(element) || element.contains(root))

// The element list in document order, from `<body>` down. An SVG's own drawing is not layout: the
// `<svg>` element is measured and what it draws inside is not. Shared by the measurement and by the
// outline a failure screenshot draws, so a node index names the same element in both.
/**
 * The elements the measurement lists.
 * @param tools the steps that leave out what is not painted or lies outside the view.
 * @returns them in document order.
 */
export const measuredElements = (tools: ElementTools): readonly PageElement[] => {
  const svgNamespace: string = 'http://www.w3.org/2000/svg'
  const roots: readonly PageElement[] = Array.from(document.querySelectorAll('[data-airness-view]'))
  return [document.body, ...Array.from(document.body.querySelectorAll('*'))].filter(
    (element: PageElement): boolean =>
      (element.namespaceURI !== svgNamespace || element.parentElement?.namespaceURI !== svgNamespace) &&
      !tools.isHiddenByDisclosure(element, tools) &&
      !tools.isOutsideView(element, roots),
  )
}

// Spelt as `keyOf` spells it in governance. The measured elements are listed once for the whole chain of
// ancestors, since listing them walks the page.
/**
 * Where an element sits among the measured elements: each ancestor's tag and position among its measured siblings.
 * @param element the element.
 * @param tools the step that lists the measured elements.
 * @returns its key.
 */
export const keyOfElement = (element: PageElement, tools: ElementTools): string => {
  const measured: ReadonlySet<PageElement> = new Set(tools.measuredElements(tools))
  const keyOf = (node: PageElement): string => {
    const parent: PageElement | null = node.parentElement
    const tag: string = node.tagName.toLowerCase()
    if (parent === null || node === document.body) {
      return tag
    }
    const siblings: readonly PageElement[] = Array.from(parent.children).filter((child: PageElement): boolean =>
      measured.has(child),
    )
    return `${keyOf(parent)}/${tag}:${String(siblings.indexOf(node))}`
  }
  return keyOf(element)
}

/**
 * The dialog the pass holds open, which `sweep-dialogs.ts` marks.
 * @returns the dialog, or null when none is marked.
 */
export const openedDialogOf = (): ScopeElement | null => document.querySelector('[data-airness-dialog]')

/**
 * The rects of the element's own text, one per line each of its text nodes is set on, relative to the viewport.
 * @param element the element.
 * @param tools the step that lists the element's own text.
 * @returns the rects, without those of empty boxes.
 */
export const textRectsOf = (element: ScopeElement, tools: ScopeTools): readonly ScopeRect[] => {
  const range: ScopeRange = document.createRange()
  return tools.ownText(element, tools).flatMap((text: ScopeText): readonly ScopeRect[] => {
    range.setStart(text, 0)
    range.setEnd(text, (text.textContent ?? '').length)
    return Array.from(range.getClientRects()).filter((rect: ScopeRect): boolean => rect.width > 0 && rect.height > 0)
  })
}
