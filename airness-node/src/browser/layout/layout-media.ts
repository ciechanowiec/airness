// The page-side steps of the media measurement: the box a replaced element shows its content in, and the source file it
// loaded.
//
// Each function is handed to the page with the rest of the layout tools, by its source, so it reads nothing outside
// its own parameters and the page's globals: one that needs another reaches it through the tools it is handed.
import type { LayoutTools, PageBox, PageElement } from './layout-page.js'
import type { MediaFacts } from './layout-snapshot.js'
import type { SourceSizes } from './layout-sources.js'
import type { PageStyle } from './layout-style.js'

// The browser global the page code reads, declared for the reason `settle.ts` records.
declare const performance: {
  readonly getEntriesByName: (name: string) => ArrayLike<{ readonly encodedBodySize?: number }>
}

// The weight of a source: the bytes Resource Timing says the browser received for it, or for a `data:` source
// the bytes its data encodes, three for every four characters of Base64.
/**
 * The weight of a source.
 * @param source its URL.
 * @returns the bytes received or encoded, or 0 where the page does not say.
 */
export const weightOf = (source: string): number => {
  const base64Bytes: number = 3
  const base64Characters: number = 4
  const header: string = source.slice(0, Math.max(source.indexOf(','), 0))
  const encoded: number = source.length - header.length - 1
  const inline: number = header.endsWith(';base64') ? Math.floor((encoded * base64Bytes) / base64Characters) : encoded
  return source.startsWith('data:') ? inline : (performance.getEntriesByName(source)[0]?.encodedBodySize ?? 0)
}

/**
 * The source an element shows.
 * @param element the replaced element.
 * @param sources the pixel size of each source file decoded alone, by its URL.
 * @param tools the step that weighs a source.
 * @returns its pixel size, the file's own where it was decoded alone, its weight, and whether it is a vector image.
 */
export const loadedSourceOf = (
  element: PageElement,
  sources: SourceSizes,
  tools: LayoutTools,
): Pick<MediaFacts, 'encodedBytes' | 'isVector' | 'naturalHeight' | 'naturalWidth'> => {
  const source: string = element.currentSrc ?? element.getAttribute('src') ?? ''
  const file: PageBox = sources.get(source) ?? {
    width: element.naturalWidth ?? 0,
    height: element.naturalHeight ?? 0,
  }
  return {
    isVector: /\.svg(?:[?#]|$)|^data:image\/svg/iu.test(source),
    naturalWidth: file.width,
    naturalHeight: file.height,
    encodedBytes: tools.weightOf(source),
  }
}

/**
 * What a replaced element reports about the content it shows.
 * @param element the element.
 * @param style its computed style.
 * @param sources the pixel size of each source file decoded alone, by its URL.
 * @param tools the steps that measure it.
 * @returns the facts, or undefined for an element that shows no media.
 */
export const mediaOf = (
  element: PageElement,
  style: PageStyle,
  sources: SourceSizes,
  tools: LayoutTools,
): MediaFacts | undefined => {
  const tag: string = element.tagName.toLowerCase()
  if (!['img', 'video', 'iframe', 'embed', 'object'].includes(tag)) {
    return undefined
  }
  const box: PageBox = element.getBoundingClientRect()
  const reserved: PageBox = tools.reservedBoxOf(element, tools)
  return {
    isComplete: tag !== 'img' || element.complete === true,
    ...tools.loadedSourceOf(element, sources, tools),
    ...tools.contentSizeOf(box, style),
    objectFit: style.getPropertyValue('object-fit'),
    reservedWidth: Math.round(reserved.width),
    reservedHeight: Math.round(reserved.height),
    ...(tag === 'img' && tools.slotOf(element, tools)),
  }
}
