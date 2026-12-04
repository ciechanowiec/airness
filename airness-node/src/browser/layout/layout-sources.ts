// The page-side steps of the image measurement: the source files an image chose from its `srcset`, and the slot its
// `sizes` gives it, read with the page's own answers to media conditions and lengths.
//
// Each function is handed to the page with the rest of the layout tools, by its source, so it reads nothing outside
// its own parameters and the page's globals: one that needs another reaches it through the tools it is handed.
import type { PageInlineStyle } from './layout-reserved.js'
import { type SizesGrammar, sizesEntriesOf, sizesPartsOf, sizesSlotOf } from './layout-sizes.js'
import type { MediaFacts } from './layout-snapshot.js'

/** The element a width is measured on: written through the CSS object model, read, and removed. */
interface ProbeElement {
  readonly style: PageInlineStyle
  readonly getBoundingClientRect: () => { readonly width: number }
  readonly remove: () => void
}

// The browser surface the functions below touch, declared for the reason `settle.ts` records.
declare const document: {
  readonly createElement: (tag: string) => ProbeElement
  readonly body: {
    readonly append: (node: ProbeElement) => void
    readonly querySelectorAll: (selectors: string) => ArrayLike<SizableElement>
  }
  readonly baseURI: string
}
declare const Image: new () => {
  readonly setAttribute: (name: string, value: string) => void
  readonly naturalWidth: number
  readonly naturalHeight: number
  readonly decode: () => Promise<void>
}
declare const matchMedia: (query: string) => { readonly matches: boolean }
declare const URL: new (url: string, base: string) => { readonly href: string }

// The width a CSS length resolves to, read from a hidden element laid out with that width and removed again in the
// same task, so nothing is painted. Its style is written through the CSS object model, which a content security
// policy refusing inline style does not govern, and which rejects a value that is not a length. A percentage is
// not a length `sizes` accepts.
/**
 * The width a CSS length resolves to in the page.
 * @param length the length.
 * @returns its width in CSS pixels, or undefined when it is not a length `sizes` accepts.
 */
const cssWidthOf = (length: string): number | undefined => {
  if (length.includes('%')) {
    return undefined
  }
  const probe: ProbeElement = document.createElement('div')
  const declarations: Readonly<Record<string, string>> = {
    position: 'absolute',
    visibility: 'hidden',
    left: '0',
    top: '0',
    padding: '0',
    border: '0',
    width: length,
  }
  for (const [property, value] of Object.entries(declarations)) {
    probe.style.setProperty(property, value, 'important')
  }
  if (probe.style.getPropertyValue('width') === '') {
    return undefined
  }
  document.body.append(probe)
  const width: number = probe.getBoundingClientRect().width
  probe.remove()
  return width
}

/**
 * The URLs a `srcset` names, resolved against the document. A comma inside a URL splits it, which leaves that
 * source unmatched rather than matched wrongly.
 * @param srcset the attribute's value.
 * @returns every word of it that resolves, descriptors included, which match no source a page shows.
 */
const srcsetUrlsOf = (srcset: string): readonly string[] =>
  srcset
    .split(/[\s,]+/u)
    .filter((word: string): boolean => word.length > 0)
    .map((word: string): string => {
      try {
        return new URL(word, document.baseURI).href
      } catch {
        return ''
      }
    })

/** An image, or a source of its picture, as far as choosing its `sizes` reads it. */
interface SizableElement {
  readonly tagName: string
  readonly currentSrc?: string
  readonly parentElement: SizableElement | null
  readonly getAttribute: (name: string) => string | null
  readonly querySelectorAll: (selectors: string) => ArrayLike<SizableElement>
}

/** The steps `slotOf` reaches through the tools it is handed. */
interface SlotTools extends SizesGrammar {
  readonly sizesSlotOf: typeof sizesSlotOf
  readonly cssWidthOf: typeof cssWidthOf
  readonly srcsetUrlsOf: typeof srcsetUrlsOf
  readonly chosenSourceOf: (image: SizableElement, tools: SlotTools) => SizableElement | undefined
}

/**
 * The element whose `srcset` the image's shown source was chosen from by its declared width: a `<source>` of its
 * `<picture>` whose `srcset` holds the URL shown, or the image itself.
 * @param image the image.
 * @param tools the steps it reaches.
 * @returns that element, or undefined when no `srcset` with `w` descriptors holds the URL shown.
 */
const chosenSourceOf = (image: SizableElement, tools: SlotTools): SizableElement | undefined => {
  const shown: string = image.currentSrc ?? ''
  const parent: SizableElement | null = image.parentElement
  const sources: readonly SizableElement[] =
    parent?.tagName.toLowerCase() === 'picture' ? Array.from(parent.querySelectorAll(':scope > source')) : []
  const chosen: SizableElement | undefined = [...sources, image].find((candidate: SizableElement): boolean =>
    tools.srcsetUrlsOf(candidate.getAttribute('srcset') ?? '').includes(shown),
  )
  return shown !== '' && /\s\d+w\s*(?:,|$)/u.test(chosen?.getAttribute('srcset') ?? '') ? chosen : undefined
}

/**
 * The `sizes` of the source an image shows and the slot it gives now. A source without `sizes` gets the browser's
 * default, the viewport's width.
 * @param image the image.
 * @param tools the steps it reaches.
 * @returns the declared `sizes` and the slot, or nothing for an image not chosen by width or sized `auto`.
 */
const slotOf = (image: SizableElement, tools: SlotTools): Pick<MediaFacts, 'sizes' | 'slotWidth'> => {
  const chosen: SizableElement | undefined = tools.chosenSourceOf(image, tools)
  if (chosen === undefined) {
    return {}
  }
  const sizes: string = (chosen.getAttribute('sizes') ?? '').trim()
  const slot: number | undefined = tools.sizesSlotOf(
    sizes,
    { matches: (condition: string): boolean => matchMedia(condition).matches, widthOf: tools.cssWidthOf },
    tools,
  )
  return slot === undefined ? {} : { sizes, slotWidth: Math.round(slot) }
}

/** The pixel size of a source file. */
interface SourceBox {
  readonly width: number
  readonly height: number
}

/** The pixel size of each source file an image shows through a `srcset`, by its URL. */
export type SourceSizes = ReadonlyMap<string, SourceBox>

// An image chosen from a `srcset` reports its natural size divided by the density the browser assigned
// the candidate, which is the candidate's declared width over the slot `sizes` gives it. A server that
// will not enlarge a small original sends fewer pixels than the declared width, so that size understates
// the file. The same URL decoded by an image of its own, with no `srcset`, reports the file's pixels.
const sourceSizesOf = async (): Promise<SourceSizes> => {
  const sources: readonly string[] = [
    ...new Set(
      Array.from(document.body.querySelectorAll('img'))
        .filter(
          (image: SizableElement): boolean =>
            image.getAttribute('srcset') !== null || image.parentElement?.tagName.toLowerCase() === 'picture',
        )
        .map((image: SizableElement): string => image.currentSrc ?? '')
        .filter((source: string): boolean => source.length > 0),
    ),
  ]
  const sized: readonly (readonly [string, SourceBox] | undefined)[] = await Promise.all(
    sources.map(async (source: string): Promise<readonly [string, SourceBox] | undefined> => {
      const probe: InstanceType<typeof Image> = new Image()
      probe.setAttribute('src', source)
      try {
        await probe.decode()
        return [source, { width: probe.naturalWidth, height: probe.naturalHeight }]
      } catch {
        return undefined
      }
    }),
  )
  return new Map(
    sized.filter(
      (entry: readonly [string, SourceBox] | undefined): entry is readonly [string, SourceBox] => entry !== undefined,
    ),
  )
}

/** The steps of this module, which the layout measurement hands the page with its own. */
export interface SizesTools extends SlotTools {
  readonly slotOf: typeof slotOf
  readonly sourceSizesOf: typeof sourceSizesOf
}

/** Every step of this module, by the name the page code reaches it under. */
export const SIZES_STEPS: SizesTools = {
  sizesEntriesOf,
  sizesPartsOf,
  sizesSlotOf,
  cssWidthOf,
  srcsetUrlsOf,
  chosenSourceOf,
  slotOf,
  sourceSizesOf,
}
