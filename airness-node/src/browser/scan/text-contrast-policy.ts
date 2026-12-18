// What text axe could not decide is held to (rule `text-contrast`): the contrast WCAG 1.4.3, or 1.4.6 at AAA, asks of
// text, measured on the pixels the browser draws beneath it. axe reads colours from styles, and leaves a text's
// contrast open whenever the ground is not one colour it can read: a gradient, an image, another box or a
// pseudo-element painted under the text, or a single character it will not judge alone, as text split into a span
// per letter for an animation is. Every such text passed unjudged. The browser shoots the page with the text hidden,
// so the shot holds what lies beneath the text and nothing of the text itself, and everything that decides a verdict
// is here.
//
// THE FOREGROUND. The text's colour comes from its computed style, as axe reads it, with its alpha multiplied by the
// opacity of the text and of every ancestor, then laid over each background pixel the way the browser blends it, in
// sRGB. White text at 85% opacity over a light pixel is a light grey there, and over a dark one almost white.
//
// THE VERDICT: A LOW PERCENTILE IN WINDOWS THE SIZE OF A LETTER. Each line the text sets is cut into square windows as
// tall as the line, about two letters wide, stepped by half a window, so a letter falls wholly in at least one of
// them. A window's contrast is that of its 10th-percentile pixel: nine pixels in ten beneath that part of the line
// reach it. The text's contrast is that of its worst window. Neither simpler reading holds:
// - The worst single pixel fails correct text on noise: a speck of a photograph, the antialiased edge of a shape in
//   the background, a 1px rule crossing the line. With the text hidden none of the text's own antialiasing is in the
//   shot, so what is left is that noise, and each kind covers well under a tenth of a window: a 1px rule across a
//   20px line is a twentieth of it.
// - One percentile over the whole line lets a long line hide a light patch under one word: a patch under a tenth of
//   a sixty-character line is six letters a reader cannot make out.
// A window the size of a letter fails the patch that hides a letter, and passes noise thinner than a tenth of one.
//
// WHAT IS NOT JUDGED. Some text draws differently from what its computed colour says, and a verdict on it would be a
// guess: text whose glyphs are filled with a background (`background-clip: text`), text with a shadow, which axe
// judges against the shadow's colour and which changes the colour around every glyph, text blended into what lies
// beneath (`mix-blend-mode`) or filtered (`filter`), on itself or an ancestor, and text over a canvas or a video,
// whose pixels change between the shots. These are left unjudged rather than given a verdict.
import type { AccessibilityLevel } from '#src/accessibility-levels'
import { contrastRatio, luminanceAt, RGBA_BYTES } from './pixel-contrast.js'

/** The rule's name. */
export const TEXT_CONTRAST_RULE: string = 'text-contrast'

/** The share of a window's pixels allowed below its contrast: its 10th-percentile pixel decides it. */
const WINDOW_PERCENTILE: number = 0.1

/** How far each window steps along a line, as a share of its width. */
const WINDOW_STEP_SHARE: number = 0.5

// axe's own boundary between normal and large text, which the scan mirrors so that the two never disagree on a
// text's threshold: 18pt, or 14pt bold, with the point size read as axe reads it from CSS pixels.
const LARGE_TEXT_PT: number = 18
const BOLD_LARGE_TEXT_PT: number = 14
const BOLD_WEIGHT: number = 700
const POINTS_PER_INCH: number = 72
const PIXELS_PER_INCH: number = 96

/** The ratios WCAG asks of normal and large text at each level. */
const RATIOS: Readonly<Record<AccessibilityLevel, { readonly normal: number; readonly large: number }>> = {
  AA: { normal: 4.5, large: 3 },
  AAA: { normal: 7, large: 4.5 },
}

const isBold = (fontWeight: string): boolean => fontWeight === 'bold' || Number(fontWeight) >= BOLD_WEIGHT

/**
 * Whether text is large in WCAG's sense: at least 18pt, or 14pt bold, which are 24 and about 18.66 CSS px.
 * @param fontSizePx its computed font size in CSS pixels.
 * @param fontWeight its computed font weight.
 * @returns true for large text.
 */
const isLargeText = (fontSizePx: number, fontWeight: string): boolean => {
  const points: number = Math.ceil(fontSizePx * POINTS_PER_INCH) / PIXELS_PER_INCH
  return points >= (isBold(fontWeight) ? BOLD_LARGE_TEXT_PT : LARGE_TEXT_PT)
}

/**
 * The contrast text must reach.
 * @param fontSizePx its computed font size in CSS pixels.
 * @param fontWeight its computed font weight.
 * @param level the level the project holds text to.
 * @returns 4.5 or 3 at AA, 7 or 4.5 at AAA.
 */
export const requiredRatio = (fontSizePx: number, fontWeight: string, level: AccessibilityLevel): number =>
  isLargeText(fontSizePx, fontWeight) ? RATIOS[level].large : RATIOS[level].normal

/** What the page reports of a text that decides whether its pixels can be judged. */
export interface DrawingFacts {
  /** Whether its glyphs are filled with a background: `background-clip: text` on it or an ancestor. */
  readonly isBackgroundClipped: boolean
  /** Whether it, or an ancestor it inherits one from, casts a `text-shadow`. */
  readonly hasTextShadow: boolean
  /** Whether it or an ancestor sets a `mix-blend-mode` other than `normal`, or a `filter`. */
  readonly isBlendedOrFiltered: boolean
  /** Whether a canvas or a video is painted beneath it. */
  readonly isOverMedia: boolean
}

/**
 * Why a text's pixels cannot be judged, or nothing when they can.
 * @param facts what the page reports of it.
 * @returns the reason it is left unjudged, or undefined.
 */
export const unjudgedReason = (facts: DrawingFacts): string | undefined => {
  if (facts.isBackgroundClipped) {
    return 'its glyphs are filled with a background'
  }
  if (facts.hasTextShadow) {
    return 'it casts a text shadow'
  }
  if (facts.isBlendedOrFiltered) {
    return 'it is blended or filtered into what lies beneath'
  }
  return facts.isOverMedia ? 'it lies over a canvas or a video' : undefined
}

/** A text's colour as the page resolves it to sRGB, and the alpha it is drawn with. */
export interface TextColour {
  readonly red: number
  readonly green: number
  readonly blue: number
  /** The colour's own alpha times the opacity of the text and of every ancestor, from 0 to 1. */
  readonly alpha: number
}

/** One line of a text as a shot holds it, in device pixels. */
interface LineShot {
  /** RGBA bytes, row by row. */
  readonly pixels: ArrayLike<number>
  readonly width: number
  readonly height: number
}

// Where a pixel's blue byte sits after its red one.
const BLUE_OFFSET: number = 2

const blend = (foreground: number, alpha: number, background: number): number =>
  Math.round(alpha * foreground + (1 - alpha) * background)

/**
 * The contrast of the text with one background pixel: the text's colour laid over the pixel with its alpha, against
 * the pixel.
 * @param colour the text's colour.
 * @param pixels the shot's RGBA bytes.
 * @param offset the index of the pixel's red byte.
 * @returns the ratio, from 1 to 21.
 */
const textContrastAt = (colour: TextColour, pixels: ArrayLike<number>, offset: number): number => {
  const red: number = pixels[offset] ?? 0
  const green: number = pixels[offset + 1] ?? 0
  const blue: number = pixels[offset + BLUE_OFFSET] ?? 0
  const drawn: readonly number[] = [
    blend(colour.red, colour.alpha, red),
    blend(colour.green, colour.alpha, green),
    blend(colour.blue, colour.alpha, blue),
  ]
  return contrastRatio(luminanceAt(drawn, 0), luminanceAt(pixels, offset))
}

const percentileOf = (ratios: readonly number[]): number => {
  const sorted: readonly number[] = ratios.toSorted((left: number, right: number): number => left - right)
  return sorted[Math.floor(WINDOW_PERCENTILE * (sorted.length - 1))] ?? Number.POSITIVE_INFINITY
}

const HALF: number = 0.5

/**
 * How far in from the line's edges its outermost probes lie, as a share of its height: half the share of a window's
 * pixels allowed below its contrast. A box over a strip of the line no deeper than that covers too few pixels of any
 * window to decide its percentile, and a deeper one covers a probe.
 */
const EDGE_SHARE: number = WINDOW_PERCENTILE * HALF

/** The heights at which a line is probed for a box over it, as shares of the line's height, after its middle. */
const PROBE_ROWS: readonly number[] = [EDGE_SHARE, HALF, 1 - EDGE_SHARE]

/** The most columns a line is probed in, so a very long line costs a bounded number of hit tests. */
const MAX_PROBE_COLUMNS: number = 32

/** A point in the viewport, in CSS pixels: its x, then its y. */
export type ViewportPoint = readonly [number, number]

/**
 * The points at which a line is probed for a box that covers it, where a reader sees that box rather than the text.
 * The first is the line's middle. The rest lie near its top, at its middle and near its bottom, in columns from near
 * its start to near its end no farther apart than one line height. A box over enough of the line's top or bottom to
 * decide a window, as an open menu's edge over the top of a label is, covers a probe in each row it reaches, and so
 * does one over its start or its end. A box narrower than a line height inside the line, touching neither edge, can
 * fall between the columns.
 * @param box the line's box in the viewport.
 * @param box.left its left edge.
 * @param box.top its top edge.
 * @param box.right its right edge.
 * @param box.bottom its bottom edge.
 * @returns the line's middle, then the points across it.
 */
export const lineProbePoints = (box: {
  readonly left: number
  readonly top: number
  readonly right: number
  readonly bottom: number
}): readonly ViewportPoint[] => {
  const width: number = box.right - box.left
  const height: number = box.bottom - box.top
  const inset: number = height * EDGE_SHARE
  const span: number = Math.max(0, width - inset - inset)
  const gaps: number = Math.min(MAX_PROBE_COLUMNS - 1, Math.ceil(span / Math.max(height, 1)))
  const columns: readonly number[] =
    gaps === 0
      ? [box.left + width * HALF]
      : Array.from(
          { length: gaps + 1 },
          (_unused: unknown, index: number): number => box.left + inset + (span * index) / gaps,
        )
  const middle: ViewportPoint = [box.left + width * HALF, box.top + height * HALF]
  return [
    middle,
    ...PROBE_ROWS.flatMap((row: number): readonly ViewportPoint[] =>
      columns.map((across: number): ViewportPoint => [across, box.top + height * row]),
    ),
  ]
}

// The left edges of the windows along a line: stepped by half a window, the last one flush with the line's end.
const windowStarts = (width: number, size: number): readonly number[] => {
  if (width <= size) {
    return [0]
  }
  const step: number = Math.max(1, Math.round(size * WINDOW_STEP_SHARE))
  const count: number = Math.ceil((width - size) / step)
  return [...Array.from({ length: count }, (_unused: unknown, index: number): number => index * step), width - size]
}

// Whether any pixel of a window differs between the line shot with its text and without it: where none does, no ink of
// the text reaches the screen, because something opaque is drawn over it.
const carriesInk = (shots: { readonly shot: LineShot; readonly ink: LineShot }, left: number, size: number): boolean =>
  Array.from({ length: shots.shot.height }, (_unused: unknown, row: number): number => row).some(
    (row: number): boolean => {
      const start: number = (row * shots.shot.width + left) * RGBA_BYTES
      const end: number = start + size * RGBA_BYTES
      return Array.from({ length: end - start }, (_unused: unknown, offset: number): number => start + offset).some(
        (index: number): boolean => shots.shot.pixels[index] !== shots.ink.pixels[index],
      )
    },
  )

/**
 * The contrast of one line of text: that of its worst window, each window judged by its 10th-percentile pixel.
 * @param shot the line's background with the text hidden.
 * @param colour the text's colour.
 * @returns the ratio, or infinity for a line with no pixels.
 */
const lineContrast = (shot: LineShot, colour: TextColour, ink?: LineShot): number => {
  if (shot.width <= 0 || shot.height <= 0) {
    return Number.POSITIVE_INFINITY
  }
  const ratios: readonly number[] = Array.from(
    { length: shot.width * shot.height },
    (_unused: unknown, index: number) => textContrastAt(colour, shot.pixels, index * RGBA_BYTES),
  )
  const size: number = Math.min(shot.width, shot.height)
  const inked: readonly number[] = windowStarts(shot.width, size).filter(
    (left: number): boolean => ink === undefined || carriesInk({ shot, ink }, left, size),
  )
  return Math.min(
    ...inked.map((left: number): number =>
      percentileOf(
        Array.from({ length: shot.height }, (_unused: unknown, row: number): readonly number[] =>
          ratios.slice(row * shot.width + left, row * shot.width + left + size),
        ).flat(),
      ),
    ),
  )
}

/** One line of a block's text, with the colour it is set in and the contrast its size asks of it. */
export interface JudgedLine {
  /** The line's background with the text hidden, in device pixels: RGBA bytes, row by row. */
  readonly shot: LineShot
  /**
   * The same region with the text shown. A window where it matches the background pixel for pixel shows none of the
   * text, which something opaque covers there, and is not judged; a line with no such window is not judged at all.
   */
  readonly ink?: LineShot
  readonly colour: TextColour
  readonly required: number
}

/** How far a block of text falls short: the contrast of its worst line, and what that line must reach. */
export interface LineVerdict {
  readonly measured: number
  readonly required: number
}

/**
 * The line of a block that falls furthest short of its contrast. A block set in several colours or sizes, as text
 * split into a span per letter may be, judges each line in the colour and at the size of the text that sets it. A
 * line drawn fully transparent shows nothing to read, as axe takes it too, and is not judged.
 * @param lines every line of the block's text.
 * @returns the worst line's contrast and requirement, or undefined when every line reaches its contrast.
 */
export const worstLine = (lines: readonly JudgedLine[]): LineVerdict | undefined =>
  lines
    .filter((line: JudgedLine): boolean => line.colour.alpha > 0)
    .map(
      (line: JudgedLine): LineVerdict => ({
        measured: lineContrast(line.shot, line.colour, line.ink),
        required: line.required,
      }),
    )
    .filter((verdict: LineVerdict): boolean => verdict.measured < verdict.required)
    .reduce<LineVerdict | undefined>(
      (worst: LineVerdict | undefined, verdict: LineVerdict): LineVerdict =>
        worst === undefined || verdict.measured / verdict.required < worst.measured / worst.required ? verdict : worst,
      undefined,
    )

// What lies beneath a text, as axe's reason for leaving it open names it.
const GROUNDS: Readonly<Record<string, string>> = {
  bgGradient: 'the gradient beneath it',
  bgImage: 'the image beneath it',
  imgNode: 'the image beneath it',
  bgOverlap: 'the content painted beneath it',
  elmPartiallyObscuring: 'the content painted beneath it',
  pseudoContent: 'the pseudo-element painted beneath it',
}

const RATIO_DIGITS: number = 2

/**
 * What is wrong with text whose pixels contrast too little with what lies beneath them (rule `text-contrast`).
 * @param label the text's element, as the layout measurement labels it.
 * @param measured the contrast of its worst window.
 * @param required the contrast it must reach.
 * @param reason why axe left it open, its `messageKey`.
 * @returns the message, or undefined when the text reaches the contrast.
 */
export const textContrastMessage = (
  label: string,
  measured: number,
  required: number,
  reason: string,
): string | undefined =>
  measured >= required
    ? undefined
    : `${label} sets text whose least legible part contrasts ${measured.toFixed(RATIO_DIGITS)}:1 with ` +
      `${GROUNDS[reason] ?? 'what lies beneath it'}, below ${String(required)}:1; darken or lighten the ground ` +
      'under every part of the text, or lay an opaque colour beneath it'
