// The rules that judge rendered media over values measured in the browser: an image that did not load, is
// distorted, enlarged, oversized, served for the wrong slot or heavy, and media that does not reserve its space.
// Each threshold is a fixed constant: a false positive is a defect of the rule and is repaired here, never by a
// project setting. browser-rules.ts runs them beside the text rules of the resting scan.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import {
  hasArea,
  isInAriaHidden,
  isInClip,
  type LayoutNode,
  type LayoutRect,
  type LayoutSnapshot,
  type MediaFacts,
} from './layout-snapshot.js'

/** The device pixel ratio every viewport is rendered at. */
export const DEVICE_SCALE_FACTOR: number = 1

/** The tolerance every geometric comparison allows, in CSS pixels. */
const GEOMETRY_TOLERANCE: number = 1

/** How far an image may be enlarged beyond its natural resolution before it is judged upscaled. */
const UPSCALE_ALLOWANCE: number = 0.1

const PERCENT: number = 100

// An image carrying more pixels than any screen draws is decoded whole and mostly thrown away, and on a phone
// the decoded bitmap is what fills memory: four bytes a pixel, whatever the file's compression. The densest
// screens in use draw three device pixels per CSS pixel, so a source denser than that is waste on every
// device a page can reach. A small icon served a little large wastes nothing worth a finding, so only a
// source that decodes at least a mebipixel beyond what the densest screen shows is judged.

/** The densest screen in use, in device pixels per CSS pixel. */
const MAXIMUM_DEVICE_PIXEL_RATIO: number = 3

/** How far beyond that density an image may go before it is judged oversized. */
const OVERSIZE_ALLOWANCE: number = 0.1

/** The decoded pixels beyond what the densest screen shows that make an oversized image a finding. */
const OVERSIZE_FLOOR_PIXELS: number = 1_048_576

const PIXELS_PER_MEGAPIXEL: number = 1_000_000

// A file's weight is its pixels times the bits each pixel costs, and image-oversized bounds the pixels, so a
// bound on the bits per pixel bounds the weight. A photograph encoded as AVIF or WebP costs about one bit a
// pixel and a good JPEG two or three, while the same photograph saved as PNG or as a JPEG at full quality
// costs five to sixteen, which is the waste this finds. An icon or a small screenshot costs too little to
// judge whatever it is saved as, so only a file of at least 100 KiB is.

/** The bits a pixel of a raster image may cost in its file before the image is judged heavy. */
const MAXIMUM_BITS_PER_PIXEL: number = 4

/** The bytes below which an image costs too little to be judged heavy. */
const HEAVY_FLOOR_BYTES: number = 102_400

const BITS_PER_BYTE: number = 8

const BYTES_PER_KIBIBYTE: number = 1024

// A `sizes` slot is what the browser picks a `srcset` candidate for, at every device pixel ratio alike: a slot wider
// than the image is drawn fetches a file larger than any screen shows, and a narrower one a file the screen
// enlarges. The slot is compared with the width the image is drawn at: its box, or for `object-fit: cover` the
// wider width its crop is drawn at, and anything between the two. A slot within a fifth of that, or within the
// width of a scrollbar, which `vw` counts and the box does not, is close enough: candidates are rarely spaced
// closer than that.

/** How far a `sizes` slot may differ from the width its image is drawn at, as a share of that width. */
const SIZES_ALLOWANCE: number = 0.2

/** How far a `sizes` slot may differ from the width its image is drawn at whatever that width, in CSS pixels. */
const SIZES_FLOOR_PX: number = 16

/**
 * Whether an element is drawn where a reader can see it: visible, with an area, and neither clipped away nor
 * hidden from assistive technology.
 * @param snapshot the measured page.
 * @param node the element.
 * @returns true when it is rendered.
 */
export const isRendered = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  node.visibility === 'visible' &&
  node.rects.some((rect: LayoutRect): boolean => hasArea(rect)) &&
  !isInClip(snapshot, node) &&
  !isInAriaHidden(snapshot, node)

interface MediaNode {
  readonly node: LayoutNode
  readonly media: MediaFacts
}

const renderedMedia = (snapshot: LayoutSnapshot): readonly MediaNode[] =>
  snapshot.nodes.flatMap((node: LayoutNode): readonly MediaNode[] =>
    node.media !== undefined && isRendered(snapshot, node) ? [{ node, media: node.media }] : [],
  )

const isImage = (node: LayoutNode): boolean => node.tag === 'img'

/**
 * Visible images that did not load (rule `image-load`).
 * @param snapshot the measured page.
 * @returns one candidate per incomplete or empty image.
 */
const findUnloadedImages = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  renderedMedia(snapshot)
    .filter(
      ({ node, media }: MediaNode): boolean =>
        isImage(node) && (!media.isComplete || (!media.isVector && media.naturalWidth === 0)),
    )
    .map(
      ({ node, media }: MediaNode): CandidateFinding => ({
        rule: 'image-load',
        subjects: [node],
        message:
          `image did not load (complete ${String(media.isComplete)}, ` +
          `natural width ${String(media.naturalWidth)}): ${node.label}`,
      }),
    )

const hasRaster = (media: MediaFacts): boolean =>
  !media.isVector && media.naturalWidth > 0 && media.naturalHeight > 0 && media.contentWidth > 0

/**
 * Images stretched out of their natural aspect ratio (rule `image-distorted`).
 * @param snapshot the measured page.
 * @returns one candidate per image whose `object-fit: fill` rendering changes its proportions.
 */
const findDistortedImages = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  renderedMedia(snapshot).flatMap(({ node, media }: MediaNode): readonly CandidateFinding[] => {
    if (!(isImage(node) && hasRaster(media)) || media.objectFit !== 'fill') {
      return []
    }
    const expectedHeight: number = (media.contentWidth * media.naturalHeight) / media.naturalWidth
    return Math.abs(expectedHeight - media.contentHeight) > GEOMETRY_TOLERANCE
      ? [
          {
            rule: 'image-distorted',
            subjects: [node],
            message:
              `image rendered at ${String(media.contentWidth)}x${String(media.contentHeight)}px from a ` +
              `${String(media.naturalWidth)}x${String(media.naturalHeight)}px source, out of proportion: ${node.label}`,
          },
        ]
      : []
  })

const displayedScale = (media: MediaFacts): number => {
  const horizontal: number = media.contentWidth / media.naturalWidth
  const vertical: number = media.contentHeight / media.naturalHeight
  switch (media.objectFit) {
    case 'cover': {
      return Math.max(horizontal, vertical)
    }
    case 'contain': {
      return Math.min(horizontal, vertical)
    }
    case 'none': {
      return 1
    }
    case 'scale-down': {
      return Math.min(1, horizontal, vertical)
    }
    default: {
      return Math.max(horizontal, vertical)
    }
  }
}

/**
 * Images displayed larger than their source resolution allows (rule `image-upscaled`).
 * @param snapshot the measured page.
 * @returns one candidate per raster image enlarged by more than 10%.
 */
const findUpscaledImages = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  renderedMedia(snapshot).flatMap(({ node, media }: MediaNode): readonly CandidateFinding[] => {
    if (!(isImage(node) && hasRaster(media))) {
      return []
    }
    const scale: number = displayedScale(media) * DEVICE_SCALE_FACTOR
    return scale > 1 + UPSCALE_ALLOWANCE
      ? [
          {
            rule: 'image-upscaled',
            subjects: [node],
            message:
              `image source ${String(media.naturalWidth)}x${String(media.naturalHeight)}px displayed at ` +
              `${String(Math.round(scale * PERCENT))}% in a ` +
              `${String(media.contentWidth)}x${String(media.contentHeight)}px ` +
              `box; serve a larger source: ${node.label}`,
          },
        ]
      : []
  })

/**
 * Images whose source carries more pixels than the densest screen draws in their box (rule `image-oversized`).
 * @param snapshot the measured page.
 * @returns one candidate per raster image denser than three source pixels per CSS pixel by more than 10%,
 * whose surplus over that density is at least a mebipixel.
 */
const findOversizedImages = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  renderedMedia(snapshot).flatMap(({ node, media }: MediaNode): readonly CandidateFinding[] => {
    if (!(isImage(node) && hasRaster(media))) {
      return []
    }
    const density: number = 1 / displayedScale(media)
    const pixels: number = media.naturalWidth * media.naturalHeight
    const shown: number = MAXIMUM_DEVICE_PIXEL_RATIO / density
    const surplus: number = pixels * (1 - shown * shown)
    return density > MAXIMUM_DEVICE_PIXEL_RATIO * (1 + OVERSIZE_ALLOWANCE) && surplus >= OVERSIZE_FLOOR_PIXELS
      ? [
          {
            rule: 'image-oversized',
            subjects: [node],
            message:
              `image source ${String(media.naturalWidth)}x${String(media.naturalHeight)}px fills a ` +
              `${String(media.contentWidth)}x${String(media.contentHeight)}px box at ` +
              `${density.toFixed(1)} source pixels per CSS pixel, beyond the ` +
              `${String(MAXIMUM_DEVICE_PIXEL_RATIO)} any screen draws, so ` +
              `${(surplus / PIXELS_PER_MEGAPIXEL).toFixed(1)} megapixels are decoded and never shown; serve a ` +
              `smaller source, or a srcset whose sizes match the box: ${node.label}`,
          },
        ]
      : []
  })

// The widths an image may be given by `sizes`: from the narrower to the wider of its box and the width its
// source is drawn at inside it, each widened by the allowance.
const slotRangeOf = (media: MediaFacts): readonly [number, number] => {
  const drawn: number = Math.round(media.naturalWidth * displayedScale(media))
  const narrowest: number = Math.min(media.contentWidth, drawn)
  const widest: number = Math.max(media.contentWidth, drawn)
  return [
    narrowest - Math.max(SIZES_FLOOR_PX, narrowest * SIZES_ALLOWANCE),
    widest + Math.max(SIZES_FLOOR_PX, widest * SIZES_ALLOWANCE),
  ]
}

// Whether a slot lies outside the widths the image may be given.
const isMisSized = (media: MediaFacts, slot: number): boolean => {
  const [lowest, highest]: readonly [number, number] = slotRangeOf(media)
  return slot < lowest || slot > highest
}

// The `sizes` a finding quotes, or that the source declares none.
const declaredSizesOf = (media: MediaFacts): string =>
  media.sizes === undefined || media.sizes === '' ? 'no sizes' : `sizes="${media.sizes}"`

/**
 * Images whose `sizes` gives them a slot other than the width they are drawn at (rule `image-sizes`).
 * @param snapshot the measured page.
 * @returns one candidate per image chosen from `w` descriptors whose slot lies outside the width it is drawn at,
 * widened by a fifth or 16 CSS pixels.
 */
const findMisSizedImages = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  renderedMedia(snapshot).flatMap(({ node, media }: MediaNode): readonly CandidateFinding[] => {
    const slot: number | undefined = media.slotWidth
    if (slot === undefined || !(isImage(node) && hasRaster(media))) {
      return []
    }
    const drawn: number = Math.round(media.naturalWidth * displayedScale(media))
    return isMisSized(media, slot)
      ? [
          {
            rule: 'image-sizes',
            subjects: [node],
            message:
              `image sizes gives a ${String(slot)}px slot to an image drawn ` +
              `${String(drawn)}px wide in a ${String(media.contentWidth)}px box ` +
              `(${declaredSizesOf(media)}), so the browser picks its source for the wrong width; make sizes match the width ` +
              `the image is drawn at, or give a lazy image sizes="auto": ${node.label}`,
          },
        ]
      : []
  })

/**
 * Images whose file costs more bits per pixel than a well-compressed photograph does (rule `image-heavy`).
 * @param snapshot the measured page.
 * @returns one candidate per raster image of at least 100 KiB whose file costs more than four bits a pixel.
 */
const findHeavyImages = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  renderedMedia(snapshot).flatMap(({ node, media }: MediaNode): readonly CandidateFinding[] => {
    if (!(isImage(node) && hasRaster(media)) || media.encodedBytes < HEAVY_FLOOR_BYTES) {
      return []
    }
    const bits: number = (media.encodedBytes * BITS_PER_BYTE) / (media.naturalWidth * media.naturalHeight)
    return bits > MAXIMUM_BITS_PER_PIXEL
      ? [
          {
            rule: 'image-heavy',
            subjects: [node],
            message:
              `image source ${String(media.naturalWidth)}x${String(media.naturalHeight)}px weighs ` +
              `${String(Math.round(media.encodedBytes / BYTES_PER_KIBIBYTE))} KiB, ${bits.toFixed(1)} bits per ` +
              `pixel, beyond the ${String(MAXIMUM_BITS_PER_PIXEL)} a well-compressed photograph needs; ` +
              `encode it as AVIF, WebP or a JPEG of moderate quality: ${node.label}`,
          },
        ]
      : []
  })

const OUT_OF_FLOW: ReadonlySet<string> = new Set<string>(['absolute', 'fixed'])

/**
 * Media whose box changes once its source loads, shifting what follows it (rule `media-space`).
 * @param snapshot the measured page.
 * @returns one candidate per in-flow element that does not reserve its rendered size.
 */
const findUnreservedMedia = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  renderedMedia(snapshot).flatMap(({ node, media }: MediaNode): readonly CandidateFinding[] => {
    if (OUT_OF_FLOW.has(node.position)) {
      return []
    }
    const rendered: LayoutRect | undefined = node.rects[0]
    if (rendered === undefined) {
      return []
    }
    const width: number = rendered.right - rendered.left
    const height: number = rendered.bottom - rendered.top
    return Math.abs(media.reservedWidth - width) > GEOMETRY_TOLERANCE ||
      Math.abs(media.reservedHeight - height) > GEOMETRY_TOLERANCE
      ? [
          {
            rule: 'media-space',
            subjects: [node],
            message:
              `${node.tag} reserves ${String(media.reservedWidth)}x${String(media.reservedHeight)}px before loading ` +
              `and takes ${String(width)}x${String(height)}px after; give it width and height attributes or an ` +
              `aspect-ratio: ${node.label}`,
          },
        ]
      : []
  })

/**
 * Every media candidate of the resting scan, in the order its rules are listed.
 * @param snapshot the measured page.
 * @returns the candidates of M1 to M5, `image-heavy` and `media-space`.
 */
export const mediaCandidates = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => [
  ...findUnloadedImages(snapshot),
  ...findDistortedImages(snapshot),
  ...findUpscaledImages(snapshot),
  ...findOversizedImages(snapshot),
  ...findMisSizedImages(snapshot),
  ...findHeavyImages(snapshot),
  ...findUnreservedMedia(snapshot),
]
