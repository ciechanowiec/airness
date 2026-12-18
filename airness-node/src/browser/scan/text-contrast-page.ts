// The page functions of the pixel measurement of text whose contrast axe left open (rule `text-contrast`): marking
// each text's block, reading what decides whether its pixels can be judged, where its lines lie and what lies at
// their middle, resolving its colours, and hiding its text for a shot. Each is self-contained: Playwright ships it to
// the page as text. `sweep-text-contrast` drives them.
import type { ComputedStyleOf, DomDocument, DomElement } from '#src/browser/sweep/sweep-records'
import type { UndecidedContrast } from './a11y-incomplete.js'
import type { DrawingFacts, ViewportPoint } from './text-contrast-policy.js'

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument
declare const getComputedStyle: ComputedStyleOf
declare const scrollX: number
declare const scrollY: number
declare const scrollTo: (options: { readonly left: number; readonly top: number; readonly behavior: 'instant' }) => void

/** A marked block: its index, axe's reason for leaving its text open, and whether every text in it counts. */
export interface MarkedBlock {
  readonly index: number
  readonly reason: string
  /** Whether the block is judged by every text in it, as a text split into a span per letter is. */
  readonly isGrouped: boolean
}

// Marks the block of each open text. A text axe would not judge for being one character, as a heading split into a
// span per letter is, is judged as the block that holds it, the nearest ancestor that is not laid out inline, so the
// heading is judged once rather than letter by letter.
export const markBlocksInPage = ([entries, attribute, cap]: readonly [
  readonly UndecidedContrast[],
  string,
  number,
]): readonly MarkedBlock[] => {
  const blockOf = (element: DomElement): DomElement => {
    const display: string = getComputedStyle(element).display
    const parent: DomElement | null = element.parentElement
    const isInline: boolean = display === 'contents' || display.startsWith('inline')
    return isInline && parent !== null ? blockOf(parent) : element
  }
  return entries.flatMap((entry: UndecidedContrast): readonly MarkedBlock[] => {
    const element: DomElement | null = document.querySelector(entry.target)
    const isGrouped: boolean = entry.reason === 'shortTextContent'
    const marked: number = document.querySelectorAll(`[${CSS.escape(attribute)}]`).length
    if (element === null || marked >= cap) {
      return []
    }
    const block: DomElement = isGrouped ? blockOf(element) : element
    if (block.hasAttribute(attribute)) {
      return []
    }
    block.setAttribute(attribute, String(marked))
    return [{ index: marked, reason: entry.reason, isGrouped }]
  })
}

/** A block whose text is read, and whether every text in it counts or only its own. */
export type BlockRead = readonly [number, boolean]

/** What the page reports of a block's text that decides whether its pixels can be judged, but for what lies beneath. */
export type BlockDrawing = Omit<DrawingFacts, 'isOverMedia'>

// Reads, for each marked block, whether the text it is judged by draws in its own colour: neither filled with a
// background, nor shadowed, nor blended or filtered on itself or an ancestor.
export const drawingInPage = ([attribute, blocks]: readonly [
  string,
  readonly BlockRead[],
]): readonly BlockDrawing[] => {
  const ancestry = (element: DomElement | null): readonly DomElement[] =>
    element === null ? [] : [element, ...ancestry(element.parentElement)]
  return blocks.map(([index, isGrouped]: BlockRead): BlockDrawing => {
    const block: DomElement | null = document.querySelector(`[${CSS.escape(attribute)}="${CSS.escape(String(index))}"]`)
    const holders: readonly DomElement[] = (
      block === null ? [] : [block, ...(isGrouped ? Array.from(block.querySelectorAll('*')) : [])]
    ).filter((holder: DomElement): boolean =>
      Array.from(holder.childNodes).some(
        (child: ChildNode): boolean => child.nodeType === Node.TEXT_NODE && (child.textContent ?? '').trim() !== '',
      ),
    )
    const above: readonly DomElement[] = [
      ...new Set<DomElement>(holders.flatMap((holder: DomElement): readonly DomElement[] => ancestry(holder))),
    ]
    return {
      isBackgroundClipped: above.some((node: DomElement): boolean =>
        ['background-clip', '-webkit-background-clip'].some(
          (property: string): boolean => getComputedStyle(node).getPropertyValue(property) === 'text',
        ),
      ),
      hasTextShadow: holders.some((holder: DomElement): boolean => getComputedStyle(holder).textShadow !== 'none'),
      isBlendedOrFiltered: above.some(
        (node: DomElement): boolean =>
          getComputedStyle(node).mixBlendMode !== 'normal' || getComputedStyle(node).filter !== 'none',
      ),
    }
  })
}

/** A box in the viewport, in CSS pixels. */
export interface LineBox {
  readonly left: number
  readonly top: number
  readonly right: number
  readonly bottom: number
}

/** One line of a block's text as the page lays it out now, and the text setting it. */
export interface LineReading {
  readonly key: string
  readonly block: number
  readonly box: LineBox
  /** The colour the text is filled with, as its computed style writes it. */
  readonly fill: string
  /** The opacity of the text's element and of every ancestor, multiplied. */
  readonly opacity: number
  readonly fontSize: number
  readonly fontWeight: string
}

// Reads every line of every marked block where it lies now, and the fill, opacity, size and weight of the text
// setting it. A grouped block reads every text inside it, any other block only its own.
export const linesInPage = ([attribute, blocks]: readonly [string, readonly BlockRead[]]): readonly LineReading[] => {
  const pixelUnit: number = 2
  const opacityOf = (element: DomElement | null): number =>
    element === null ? 1 : Number(getComputedStyle(element).opacity) * opacityOf(element.parentElement)
  const descendantsOf = (node: Node): readonly ChildNode[] =>
    Array.from(node.childNodes).flatMap((child: ChildNode): readonly ChildNode[] => [child, ...descendantsOf(child)])
  const textsUnder = (node: Node, isDeep: boolean): readonly Text[] =>
    (isDeep ? descendantsOf(node) : Array.from(node.childNodes)).filter(
      (child: ChildNode): child is Text =>
        child instanceof Text && child.data.trim() !== '' && child.parentElement?.checkVisibility() === true,
    )
  return blocks.flatMap(([index, isGrouped]: BlockRead): readonly LineReading[] => {
    const block: DomElement | null = document.querySelector(`[${CSS.escape(attribute)}="${CSS.escape(String(index))}"]`)
    return (block === null ? [] : textsUnder(block, isGrouped)).flatMap(
      (text: Text, textIndex: number): readonly LineReading[] => {
        const holder: DomElement | null = text.parentElement
        if (holder === null) {
          return []
        }
        const style: CSSStyleDeclaration = getComputedStyle(holder)
        const range: Range = document.createRange()
        range.selectNodeContents(text)
        return Array.from(range.getClientRects())
          .filter((rect: DOMRect): boolean => rect.width >= 1 && rect.height >= 1)
          .map(
            (rect: DOMRect, lineIndex: number): LineReading => ({
              key: `${String(index)}:${String(textIndex)}:${String(lineIndex)}`,
              block: index,
              box: {
                left: rect.left,
                top: rect.top,
                right: rect.right,
                bottom: rect.bottom,
              },
              fill: style.getPropertyValue('-webkit-text-fill-color') || style.color,
              opacity: opacityOf(holder),
              fontSize: Number(style.fontSize.slice(0, -pixelUnit)),
              fontWeight: style.fontWeight,
            }),
          )
      },
    )
  })
}

/** The points across a line, its middle first, and the block whose text sets the line. */
export interface LineProbe {
  readonly block: number
  readonly points: readonly ViewportPoint[]
}

/** What lies at a line's points. */
export interface LineHit {
  /**
   * Whether the line's own block, or what holds it, is what a reader sees at every point, rather than a box over
   * any part of the line.
   */
  readonly isUncovered: boolean
  /** Whether a canvas or a video lies beneath the line's middle. */
  readonly isOverMedia: boolean
}

export const hitsInPage = ([attribute, probes]: readonly [string, readonly LineProbe[]]): readonly LineHit[] =>
  probes.map((probe: LineProbe): LineHit => {
    const block: DomElement | null = document.querySelector(
      `[${CSS.escape(attribute)}="${CSS.escape(String(probe.block))}"]`,
    )
    const isUncoveredAt = ([across, down]: ViewportPoint): boolean => {
      const hit: Element | null = document.elementFromPoint(across, down)
      return block !== null && hit !== null && (block.contains(hit) || hit.contains(block))
    }
    const [middleX, middleY]: ViewportPoint = probe.points[0] ?? [0, 0]
    return {
      isUncovered:
        probe.points.length > 0 && probe.points.every((point: ViewportPoint): boolean => isUncoveredAt(point)),
      isOverMedia: document
        .elementsFromPoint(middleX, middleY)
        .some((element: Element): boolean => ['VIDEO', 'CANVAS'].includes(element.tagName)),
    }
  })

// Resolves each colour through a canvas, which turns any colour syntax a style may compute, `oklch()` included, into
// sRGB bytes with their alpha.
export const coloursInPage = (colours: readonly string[]): readonly (readonly number[])[] => {
  const context: OffscreenCanvasRenderingContext2D | null = new OffscreenCanvas(1, 1).getContext('2d', {
    willReadFrequently: true,
  })
  return colours.map((colour: string): readonly number[] => {
    if (context === null) {
      return []
    }
    context.clearRect(0, 0, 1, 1)
    // A canvas takes its colour only through this property; a colour it cannot parse leaves the black before it.
    Reflect.set(context, 'fillStyle', '#000')
    Reflect.set(context, 'fillStyle', colour)
    context.fillRect(0, 0, 1, 1)
    return Array.from(context.getImageData(0, 0, 1, 1).data)
  })
}

export const toggleHiddenInPage = ([attribute, hidden, blocks, isOn]: readonly [
  string,
  string,
  readonly number[],
  boolean,
]): void => {
  for (const index of blocks) {
    document.querySelector(`[${CSS.escape(attribute)}="${CSS.escape(String(index))}"]`)?.toggleAttribute(hidden, isOn)
  }
}

// Brings the block into the middle of the viewport, as a reader scrolling to it would see it. `scrollIntoView` also
// scrolls every box around the block that has more content than room, a box that hides its overflow among them, which
// no reader can scroll: such a box is put back at once along that axis. Each box the call leaves moved keeps its first
// offsets in `kept`, for `restoreScrollInPage` to put back.
export const centreBlockInPage = ([attribute, index, kept]: readonly [string, number, string]): void => {
  const block: DomElement | null = document.querySelector(`[${CSS.escape(attribute)}="${CSS.escape(String(index))}"]`)
  const boxesAround = (element: DomElement | null): readonly DomElement[] =>
    element === null ? [] : [element, ...boxesAround(element.parentElement)]
  const boxes: readonly DomElement[] = boxesAround(block?.parentElement ?? null)
  const before: readonly (readonly [number, number])[] = boxes.map((box: DomElement): readonly [number, number] => [
    box.scrollLeft,
    box.scrollTop,
  ])
  block?.scrollIntoView({
    block: 'center',
    inline: 'nearest',
    behavior: 'instant',
  })
  // The overflow values that leave a box no reader can scroll.
  const unscrollable: ReadonlySet<string> = new Set(['hidden', 'clip'])
  const putBack = (box: DomElement, [left, top]: readonly [number, number]): void => {
    const style: CSSStyleDeclaration = getComputedStyle(box)
    box.scrollTo({
      left: unscrollable.has(style.overflowX) ? left : box.scrollLeft,
      top: unscrollable.has(style.overflowY) ? top : box.scrollTop,
      behavior: 'instant',
    })
    if (!box.hasAttribute(kept)) {
      box.setAttribute(kept, `${String(left)} ${String(top)}`)
    }
  }
  for (const [position, box] of boxes.entries()) {
    const offsets: readonly [number, number] | undefined = before[position]
    if (offsets !== undefined && (box.scrollLeft !== offsets[0] || box.scrollTop !== offsets[1])) {
      putBack(box, offsets)
    }
  }
}

export const scrollPositionInPage = (): readonly [number, number] => [scrollX, scrollY]

// Puts the page back where the measurement found it: every box a centring moved, then the window.
export const restoreScrollInPage = ([left, top, kept]: readonly [number, number, string]): void => {
  for (const box of document.querySelectorAll(`[${CSS.escape(kept)}]`)) {
    const [boxLeft, boxTop]: readonly number[] = (box.getAttribute(kept) ?? '').split(' ').map(Number)
    box.scrollTo({ left: boxLeft ?? 0, top: boxTop ?? 0, behavior: 'instant' })
    box.removeAttribute(kept)
  }
  scrollTo({ left, top, behavior: 'instant' })
}

export const unmarkInPage = (names: readonly string[]): void => {
  for (const name of names) {
    const marked: readonly Element[] = Array.from(document.querySelectorAll(`[${CSS.escape(name)}]`))
    for (const element of marked) {
      element.removeAttribute(name)
    }
  }
}
