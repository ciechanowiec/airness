// The layout scan's measurement: what a page reports about its own geometry, and the call that judges it.
//
// Every rule lives in the pure policy modules, which judges a plain snapshot. This module is the one piece
// that has to run inside the browser, and the one place the harness's viewports and the project's
// stricter settings meet a page.
//
// WHY THE PAGE CODE IS ASSEMBLED FROM SOURCE TEXT. Playwright ships a page function to the browser as
// its own source, so it can reach nothing at module scope. One function holding the whole measurement
// would pass the callable cap several times over. Each step is therefore a top-level function of its
// own, and `IN_PAGE_SOURCE` joins their texts into one expression that hands each step the others as
// `tools`. A step names another only through that parameter, never directly, because in the page no
// other binding exists.
import type { Page } from '@playwright/test'
import type { Viewport } from '#src/browser/scan/browser-findings'
import { projectSettings } from '#src/project-settings'
import { controlOf } from './layout-controls.js'
import { layoutViewportsWith } from './layout-defects.js'
import { DESIGN_STEPS, NO_DESIGN_STEPS } from './layout-design.js'
import {
  isClosedDetails,
  isHiddenByDisclosure,
  isOutsideView,
  keyOfElement,
  measuredElements,
  openedDialogOf,
  textRectsOf,
} from './layout-elements.js'
import { fieldOf } from './layout-fields.js'
import { loadedSourceOf, mediaOf, weightOf } from './layout-media.js'
import { type NamedSubject, nameOf } from './layout-names.js'
import { overrideStyle } from './layout-override.js'
import type { LayoutTools, NodeContext, OwnText, PageElement, PageRange, PageRect, PageText } from './layout-page.js'
import { pendingSourceOf, placeholderOf, reservedBoxOf } from './layout-reserved.js'
import {
  type ElementPlace,
  type MeasuredPage,
  openedDialogScope,
  snapshotOf,
  type UnmeasuredElement,
  unmeasuredOf,
  wholePage,
} from './layout-scope.js'
import type { FontFaceFacts, LayoutNode, LayoutRect, LayoutSnapshot, LayoutWord, SplitWord } from './layout-snapshot.js'
import { SIZES_STEPS, type SourceSizes } from './layout-sources.js'
import { stuckOffsetOf } from './layout-stuck.js'
import {
  bordersOf,
  contentSizeOf,
  cornersOf,
  flowOf,
  isClippedToTextOf,
  lineHeightOf,
  type PageStyle,
  paintOrderOf,
  pinningOf,
} from './layout-style.js'
import { measuredBy } from './layout-transport.js'
import { adoptStyle } from './page-style.js'
import { startsWithBreak } from './tables/layout-breaks.js'
import { digitCellsOf } from './tables/layout-digits.js'
import { flowTextOf, textBeside, tokenAround } from './tables/layout-words.js'

/** The viewports every layout scan runs at, the harness's own first. */
export const LAYOUT_SCAN_VIEWPORTS: readonly Viewport[] = layoutViewportsWith(projectSettings.layoutViewports)

// The browser globals the page code reads, declared for the reason `settle.ts` records. These names resolve in the
// page at run time.
declare const document: {
  readonly body: PageElement
  readonly documentElement: PageElement
  readonly createRange: () => PageRange
  readonly fonts: Iterable<FontFaceFacts> | undefined
  readonly activeElement: PageElement | null
  readonly querySelector: (selectors: string) => PageElement | null
  readonly querySelectorAll: (selectors: string) => ArrayLike<PageElement>
}
declare const getComputedStyle: (element: PageElement) => PageStyle
declare const CSS: { readonly supports: (condition: string) => boolean }
declare const scrollX: number
declare const scrollY: number

/** An exemption on an element a finding names, or on one of its ancestors. */
interface TargetExemption {
  readonly key: string
  readonly label: string
  /** The raw attribute value: the rule names. */
  readonly rules: string
  readonly reason: string
}

/** One element a finding names, as the page describes it. */
export interface TargetFacts extends NamedSubject {
  readonly key: string
  /** Every exemption on it or an ancestor, nearest first. */
  readonly exemptions: readonly TargetExemption[]
}

const roundRects = (rects: ArrayLike<PageRect>): readonly LayoutRect[] =>
  Array.from(
    rects,
    (rect: PageRect): LayoutRect => ({
      left: Math.round(rect.left + scrollX),
      top: Math.round(rect.top + scrollY),
      right: Math.round(rect.right + scrollX),
      bottom: Math.round(rect.bottom + scrollY),
    }),
  )

const ownText = (element: PageElement, tools: LayoutTools): readonly PageText[] => {
  if (tools.isClosedDetails(element)) {
    return []
  }
  const textNodeType: number = 3
  return Array.from(element.childNodes).filter(
    (child: PageText): boolean => child.nodeType === textNodeType && (child.textContent ?? '').trim().length > 0,
  )
}

// The table cell an element is or lies in.
const cellOf = (element: PageElement): PageElement | null =>
  element.closest('td, th, [role="cell"], [role="gridcell"], [role="columnheader"], [role="rowheader"]')

// Whether an element may draw one word over several lines in a way a rule judges: anywhere in a table cell, and elsewhere
// where the element is too narrow for a few letters. An inline element reports no width of its own, so it counts as narrow.
const canBreakWords = (element: PageElement, style: PageStyle, tools: LayoutTools): boolean => {
  const narrowEms: number = 4
  const fontSize: number = Number(style.getPropertyValue('font-size').replace('px', ''))
  return tools.cellOf(element) !== null || element.clientWidth <= narrowEms * fontSize
}

// The runs of letters the page draws in more than one box. A text node drawn in one box holds none, so its words are
// measured only where it takes several.
const splitWordsOf = (texts: readonly PageText[], hyphens: string, tools: LayoutTools): readonly SplitWord[] => {
  const range: PageRange = document.createRange()
  const boxesOf = (text: PageText, start: number, end: number): ArrayLike<PageRect> => {
    range.setStart(text, start)
    range.setEnd(text, end)
    return range.getClientRects()
  }
  return texts
    .filter((text: PageText): boolean => boxesOf(text, 0, (text.textContent ?? '').length).length > 1)
    .flatMap((text: PageText): readonly SplitWord[] =>
      Array.from((text.textContent ?? '').matchAll(/[\p{L}\p{M}]+/gu)).flatMap(
        (match: RegExpExecArray): readonly SplitWord[] => {
          const start: number = match.index
          const end: number = start + match[0].length
          const boxes: ArrayLike<PageRect> = boxesOf(text, start, end)
          return boxes.length > 1
            ? [
                {
                  word: match[0],
                  token: tools.tokenAround(text, { start, end }, tools),
                  rects: tools.roundRects(boxes),
                  hyphens,
                },
              ]
            : []
        },
      ),
    )
}

// Each word's rects, and the characters each draws: a word wrapped over two lines shares its characters
// between its rects by width, which is exact for a monospaced script such as Chinese and close for others.
// Beside them, the words of a table cell drawn in several boxes, the block's alignment, whether it keeps the author's own spaces and line breaks, and how it
// chooses its line breaks where the engine can set them evenly.
const textOf = (element: PageElement, style: PageStyle, tools: LayoutTools): OwnText => {
  const cjk: RegExp = /[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Hangul}]/gu
  const range: PageRange = document.createRange()
  // Preserved spaces can hang outside a wrapped line without hiding a glyph. Measure words so a
  // clipped blank space is not reported as lost text, including whitespace at soft line breaks.
  const texts: readonly PageText[] = tools.ownText(element, tools)
  const words: readonly LayoutWord[] = texts.flatMap((text: PageText): readonly LayoutWord[] =>
    Array.from((text.textContent ?? '').matchAll(/\S+/gu)).flatMap((match: RegExpExecArray): readonly LayoutWord[] => {
      range.setStart(text, match.index)
      range.setEnd(text, match.index + match[0].length)
      const rects: readonly LayoutRect[] = tools.roundRects(range.getClientRects())
      const widths: readonly number[] = rects.map((rect: LayoutRect): number => Math.max(0, rect.right - rect.left))
      const total: number = widths.reduce((sum: number, width: number): number => sum + width, 0)
      const characters: number = Array.from(match[0]).length
      const cjkCharacters: number = match[0].match(cjk)?.length ?? 0
      return rects.map((rect: LayoutRect, index: number): LayoutWord => {
        const share: number = total > 0 ? (widths[index] ?? 0) / total : 0
        return { rect, characters: characters * share, cjkCharacters: cjkCharacters * share }
      })
    }),
  )
  return {
    textRects: words.map((word: LayoutWord): LayoutRect => word.rect),
    words,
    splitWords: tools.canBreakWords(element, style, tools)
      ? tools.splitWordsOf(texts, style.getPropertyValue('hyphens') || style.getPropertyValue('-webkit-hyphens'), tools)
      : [],
    ownTexts: texts.map((text: PageText): string => (text.textContent ?? '').trim()),
    textAlign: style.getPropertyValue('text-align'),
    textAlignLast: style.getPropertyValue('text-align-last'),
    textTransform: style.getPropertyValue('text-transform'),
    whiteSpace: style.getPropertyValue('white-space'),
    startsWithBreak: tools.startsWithBreak(element, style.getPropertyValue('white-space')),
    textWrapStyle: CSS.supports('text-wrap-style: pretty') ? style.getPropertyValue('text-wrap-style') : '',
  }
}

// A tag, then the id or the first two classes, then the element's own text: `a.button "Sign in"`.
const labelOf = (element: PageElement, tools: LayoutTools): string => {
  const maxClasses: number = 2
  const maxText: number = 40
  const tag: string = element.tagName.toLowerCase()
  const name: string =
    element.id.length > 0
      ? `#${element.id}`
      : Array.from(element.classList)
          .slice(0, maxClasses)
          .map((className: string): string => `.${className}`)
          .join('')
  const text: string = tools
    .ownText(element, tools)
    .map((node: PageText): string => node.textContent ?? '')
    .join(' ')
    .replaceAll(/\s+/gu, ' ')
    .trim()
  return text.length === 0 ? `${tag}${name}` : `${tag}${name} "${text.slice(0, maxText)}"`
}

// What an element is as a form control, and what it says it collects.
const formFactsOf = (element: PageElement, tools: LayoutTools): Pick<LayoutNode, 'control' | 'field'> => ({
  control: tools.controlOf(element),
  field: tools.fieldOf(element),
})

const describe = (element: PageElement, context: NodeContext, tools: LayoutTools): LayoutNode => {
  const style: PageStyle = getComputedStyle(element)
  const read = (property: string): string => style.getPropertyValue(property)
  const attribute = (name: string): string => element.getAttribute(name) ?? ''
  const isClipping: boolean = /hidden|clip/u.test(`${read('overflow-x')} ${read('overflow-y')}`)
  return {
    index: context.index,
    parent: context.parent,
    label: tools.labelOf(element, tools),
    tag: element.tagName.toLowerCase(),
    rects: tools.roundRects(element.getClientRects()),
    ...tools.textOf(element, style, tools),
    lineHeight: tools.lineHeightOf(style),
    text: isClipping ? (element.textContent ?? '').trim() : '',
    display: read('display'),
    visibility: read('visibility'),
    position: read('position'),
    ...tools.paintOrderOf(style),
    backgroundColor: read('background-color'),
    backgroundImage: read('background-image'),
    ...tools.pinningOf(style),
    stuckOffset: tools.stuckOffsetOf(element, read('position'), tools),
    isBackgroundClippedToText: tools.isClippedToTextOf(style),
    boxShadow: read('box-shadow'),
    borders: tools.bordersOf(style),
    corners: tools.cornersOf(style, element.getBoundingClientRect().width),
    isTableCell: tools.cellOf(element) === element,
    ...tools.formFactsOf(element, tools),
    isAriaHidden: element.getAttribute('aria-hidden') === 'true',
    isInert: element.getAttribute('inert') !== null,
    isInOpenedDialog: element.closest('[data-airness-dialog]') !== null,
    isClipped: read('clip-path') !== 'none' || !['auto', ''].includes(read('clip')),
    overflowX: read('overflow-x'),
    overflowY: read('overflow-y'),
    textOverflow: read('text-overflow'),
    lineClamp: read('-webkit-line-clamp'),
    scrollWidth: element.scrollWidth,
    clientWidth: element.clientWidth,
    scrollHeight: element.scrollHeight,
    clientHeight: element.clientHeight,
    title: attribute('title'),
    ariaLabel: attribute('aria-label'),
    exemption: element.getAttribute('data-airness-layout') ?? undefined,
    exemptionReason: attribute('data-airness-layout-reason').trim(),
    fontSize: Number(read('font-size').replace('px', '')) || 0,
    fontFamily: read('font-family'),
    media: tools.mediaOf(element, style, context.sources, tools),
    flow: tools.flowOf(style),
  }
}

// The width sweep measures only geometry, so it skips the media placeholders, the split words, the font set and the
// widths of digits.
const noMedia = (): undefined => undefined

const noSplitWords = (): readonly SplitWord[] => []

const noSourceSizes = (): Promise<SourceSizes> => Promise.resolve(new Map())

const none = (): readonly never[] => []

const fontFacesOf = (): readonly FontFaceFacts[] =>
  Array.from(
    document.fonts ?? [],
    (face: FontFaceFacts): FontFaceFacts => ({
      family: face.family,
      status: face.status,
      weight: face.weight,
      style: face.style,
    }),
  )

const measureDocument = async (tools: LayoutTools): Promise<MeasuredPage> => {
  // Decoded first, so the measurement below runs in one task with nothing awaited inside it.
  const [sources, largest] = await Promise.all([tools.sourceSizesOf(), tools.largestPaintOf()])
  const elements: readonly PageElement[] = tools.measuredElements(tools)
  const positions: ReadonlyMap<PageElement, number> = new Map(
    elements.map((element: PageElement, index: number): readonly [PageElement, number] => [element, index]),
  )
  const scope: ReadonlySet<unknown> | undefined = tools.scopeOf(elements, tools)
  const root: PageElement = document.documentElement
  return {
    viewportWidth: root.clientWidth,
    viewportHeight: root.clientHeight,
    scrollWidth: root.scrollWidth,
    scrollHeight: root.scrollHeight,
    scrollX,
    scrollY,
    rootBackground: getComputedStyle(root).getPropertyValue('background-color'),
    rootOverflowX: getComputedStyle(root).getPropertyValue('overflow-x'),
    nodes: elements.map((element: PageElement, index: number): LayoutNode | UnmeasuredElement => {
      const parent: PageElement | null = element.parentElement
      const parentIndex: number = parent === null ? -1 : (positions.get(parent) ?? -1)
      const place: ElementPlace = { index, parent: index === 0 ? -1 : parentIndex }
      return scope === undefined || scope.has(element)
        ? tools.describe(element, { ...place, sources }, tools)
        : tools.unmeasuredOf(element, place)
    }),
    fontFaces: tools.fontFacesOf(),
    digitCells: tools.digitCellsOf(elements),
    design: tools.designOf(elements, largest, tools),
  }
}

// One element named for a finding: its label, its name, its box, its key, and every exemption on it or an ancestor,
// nearest first. The focused element when no selector is given.
const describeTarget = (tools: LayoutTools, selector: string | null): TargetFacts | undefined => {
  const target: PageElement | null = selector === null ? document.activeElement : document.querySelector(selector)
  if (target === null || target === document.body) {
    return undefined
  }
  const chain = (element: PageElement | null): readonly TargetExemption[] => {
    if (element === null) {
      return []
    }
    const rules: string | null = element.getAttribute('data-airness-layout')
    const own: readonly TargetExemption[] =
      rules === null
        ? []
        : [
            {
              key: tools.keyOfElement(element, tools),
              label: tools.labelOf(element, tools),
              rules,
              reason: (element.getAttribute('data-airness-layout-reason') ?? '').trim(),
            },
          ]
    return [...own, ...chain(element.parentElement)]
  }
  return {
    label: tools.labelOf(target, tools),
    name: tools.nameOf(target),
    box: tools.roundRects(target.getClientRects())[0],
    key: tools.keyOfElement(target, tools),
    exemptions: chain(target),
  }
}

// Marks the measured elements a failure names, for the screenshot that shows them.
const outlineDocument = (tools: LayoutTools, indices: readonly number[]): void => {
  const marker: string = 'data-airness-outline'
  const elements: readonly PageElement[] = tools.measuredElements(tools)
  for (const index of indices) {
    elements[index]?.setAttribute(marker, '')
  }
}

type Step = (...parameters: never[]) => unknown

const STEPS: Readonly<Record<keyof LayoutTools, Step>> = {
  isClosedDetails,
  isHiddenByDisclosure,
  isOutsideView,
  roundRects,
  ownText,
  textOf,
  cellOf,
  canBreakWords,
  startsWithBreak,
  splitWordsOf,
  flowTextOf,
  textBeside,
  tokenAround,
  bordersOf,
  cornersOf,
  controlOf,
  fieldOf,
  formFactsOf,
  digitCellsOf,
  lineHeightOf,
  labelOf,
  nameOf,
  paintOrderOf,
  isClippedToTextOf,
  pinningOf,
  flowOf,
  overrideStyle,
  stuckOffsetOf,
  describe,
  pendingSourceOf,
  placeholderOf,
  reservedBoxOf,
  contentSizeOf,
  ...SIZES_STEPS,
  ...DESIGN_STEPS,
  weightOf,
  loadedSourceOf,
  mediaOf,
  measuredElements,
  scopeOf: wholePage,
  openedDialogOf,
  textRectsOf,
  unmeasuredOf,
  fontFacesOf,
  keyOfElement,
}

const toolsSource = (steps: Readonly<Record<keyof LayoutTools, Step>>): string =>
  `{${Object.entries(steps)
    .map(([name, step]: readonly [string, unknown]): string => `${name}: ${String(step)}`)
    .join(', ')}}`

const IN_PAGE_SOURCE: string = `(${String(measureDocument)})(${toolsSource(STEPS)})`

const GEOMETRY_STEPS: Readonly<Record<keyof LayoutTools, Step>> = {
  ...STEPS,
  mediaOf: noMedia,
  splitWordsOf: noSplitWords,
  sourceSizesOf: noSourceSizes,
  fontFacesOf: none,
  digitCellsOf: none,
  ...NO_DESIGN_STEPS,
}

const MINIMAL_SOURCE: string = `(${String(measureDocument)})(${toolsSource(GEOMETRY_STEPS)})`

const OPENED_DIALOG_SOURCE: string = `(${String(measureDocument)})(${toolsSource({
  ...GEOMETRY_STEPS,
  scopeOf: openedDialogScope,
})})`

const OUTLINE_STYLE: string =
  '[data-airness-outline] { outline: 3px solid #e00 !important; outline-offset: 1px !important; }'

/**
 * Measure the page as it stands, at its current viewport.
 * @param page the page, settled on the route and in the state to measure.
 * @param route the location to record the snapshot under.
 * @param isMinimal whether to measure geometry alone, without media and fonts.
 * @returns the snapshot.
 */
export const measurePage = async (page: Page, route: string, isMinimal: boolean = false): Promise<LayoutSnapshot> =>
  snapshotOf(await measuredBy(page, isMinimal ? MINIMAL_SOURCE : IN_PAGE_SOURCE), route)

/**
 * Measure the geometry of a page holding open the dialog a pass marked, describing in full only what a finding about
 * the dialog can name or read, as `layout-scope.ts` sets out. Without a marked dialog, the whole page is measured.
 * @param page the page, settled with the dialog open.
 * @param route the location to record the snapshot under.
 * @returns the snapshot.
 */
export const measureOpenedDialog = async (page: Page, route: string): Promise<LayoutSnapshot> =>
  snapshotOf(await measuredBy(page, OPENED_DIALOG_SOURCE), route)

/**
 * Outline the measured elements a failure names, for the screenshot that shows them.
 * @param page the page, unchanged since it was measured.
 * @param indices the measured-node indices.
 */
export const outlineElements = async (page: Page, indices: readonly number[]): Promise<void> => {
  await adoptStyle(page, OUTLINE_STYLE)
  await page.evaluate(`(${String(outlineDocument)})(${toolsSource(STEPS)}, ${JSON.stringify(indices)})`)
}

/**
 * Describe one element for a finding: the focused element, or the first matching a selector.
 * @param page the page.
 * @param selector the element to describe, or null for the focused element.
 * @returns its label, name, box, key and exemptions, or undefined when there is no such element.
 */
export const targetFacts = async (page: Page, selector: string | null): Promise<TargetFacts | undefined> =>
  await page.evaluate<TargetFacts | undefined>(
    `(${String(describeTarget)})(${toolsSource(STEPS)}, ${JSON.stringify(selector)})`,
  )
