import { describe, expect, it } from 'vitest'
import {
  type DrawingFacts,
  type JudgedLine,
  type LineVerdict,
  lineProbePoints,
  requiredRatio,
  type TextColour,
  textContrastMessage,
  unjudgedReason,
  type ViewportPoint,
  worstLine,
} from '@/browser/scan/text-contrast-policy'

type LineShot = JudgedLine['shot']

// The contrast of one line: held to the highest ratio there is, every line falls short and reports what it measured.
const lineContrast = (shot: LineShot, colour: TextColour): number =>
  worstLine([{ shot, colour, required: 21 }])?.measured ?? Number.POSITIVE_INFINITY

// One background pixel as a line shot of its own.
const pixelOf = (rgb: Rgb): LineShot => ({ pixels: [...rgb, 255], width: 1, height: 1 })

const WHITE: TextColour = { red: 255, green: 255, blue: 255, alpha: 1 }

type Rgb = readonly [number, number, number]

// The height of every line shot, in device pixels.
const LINE_HEIGHT: number = 20

// A line shot whose every pixel is given by its column and row.
const shotOf = (width: number, colourAt: (column: number, row: number) => Rgb): LineShot => ({
  pixels: Array.from({ length: width * LINE_HEIGHT }, (_unused: unknown, index: number): readonly number[] => [
    ...colourAt(index % width, Math.floor(index / width)),
    255,
  ]).flat(),
  width,
  height: LINE_HEIGHT,
})

const NAVY: Rgb = [29, 42, 68]
const PALE: Rgb = [242, 244, 248]

// The colour a share of the way from pale to navy.
const shade = (share: number): Rgb => [
  Math.round(PALE[0] + (NAVY[0] - PALE[0]) * share),
  Math.round(PALE[1] + (NAVY[1] - PALE[1]) * share),
  Math.round(PALE[2] + (NAVY[2] - PALE[2]) * share),
]

describe('the contrast text must reach', () => {
  it('is 3:1 from 24px, or about 18.66px bold, as axe reads the point size', () => {
    expect([
      requiredRatio(24, '400', 'AA'),
      requiredRatio(23.9, '400', 'AA'),
      requiredRatio(18.67, '700', 'AA'),
      requiredRatio(18.67, 'bold', 'AA'),
      requiredRatio(18.5, '700', 'AA'),
      requiredRatio(20, '600', 'AA'),
    ]).toEqual([3, 4.5, 3, 3, 4.5, 4.5])
  })

  it('needs 3:1 and normal text 4.5:1 at AA, 4.5:1 and 7:1 at AAA', () => {
    expect([
      requiredRatio(24, '400', 'AA'),
      requiredRatio(16, '400', 'AA'),
      requiredRatio(24, '400', 'AAA'),
      requiredRatio(16, '400', 'AAA'),
    ]).toEqual([3, 4.5, 4.5, 7])
  })
})

describe('what is left unjudged', () => {
  const plain: DrawingFacts = {
    isBackgroundClipped: false,
    hasTextShadow: false,
    isBlendedOrFiltered: false,
    isOverMedia: false,
  }

  it('judges text drawn in its own colour', () => {
    expect(unjudgedReason(plain)).toBeUndefined()
  })

  it('names why each text that draws otherwise is left unjudged', () => {
    expect([
      unjudgedReason({ ...plain, isBackgroundClipped: true }),
      unjudgedReason({ ...plain, hasTextShadow: true }),
      unjudgedReason({ ...plain, isBlendedOrFiltered: true }),
      unjudgedReason({ ...plain, isOverMedia: true }),
    ]).toEqual([
      'its glyphs are filled with a background',
      'it casts a text shadow',
      'it is blended or filtered into what lies beneath',
      'it lies over a canvas or a video',
    ])
  })
})

describe('the contrast of the text with one pixel', () => {
  it('lays translucent text over the pixel before comparing', () => {
    const translucent: TextColour = { ...WHITE, alpha: 0.85 }
    const opaque: number = lineContrast(pixelOf(NAVY), WHITE)
    const faded: number = lineContrast(pixelOf(NAVY), translucent)
    expect([faded < opaque, faded > 9, lineContrast(pixelOf(PALE), translucent) < 1.2]).toEqual([true, true, true])
  })
})

describe('the contrast of a line', () => {
  it('passes white text on navy', () => {
    expect(
      lineContrast(
        shotOf(80, (): Rgb => NAVY),
        WHITE,
      ),
    ).toBeGreaterThan(12)
  })

  it('passes a speck and a 1px rule thinner than a tenth of every window', () => {
    const speckled: LineShot = shotOf(
      80,
      (column: number, row: number): Rgb => (row === 10 || (column === 30 && row === 4) ? PALE : NAVY),
    )
    expect(lineContrast(speckled, WHITE)).toBeGreaterThan(12)
  })

  it('fails a light patch the size of a letter under one word of a long line', () => {
    const patched: LineShot = shotOf(400, (column: number): Rgb => (column >= 200 && column < 214 ? PALE : NAVY))
    expect(lineContrast(patched, WHITE)).toBeLessThan(1.2)
  })

  it('fails a light-to-dark gradient on its light end only', () => {
    const gradient: LineShot = shotOf(200, (column: number): Rgb => shade(column / 199))
    const darkEnd: LineShot = shotOf(100, (column: number): Rgb => shade(0.75 + column / 396))
    expect([lineContrast(gradient, WHITE) < 4.5, lineContrast(darkEnd, WHITE) >= 4.5]).toEqual([true, true])
  })

  it('judges a line shorter than its height as one window, and an empty one as no line', () => {
    expect([
      lineContrast(
        shotOf(8, (): Rgb => PALE),
        WHITE,
      ) < 1.2,
      lineContrast({ pixels: [], width: 0, height: 0 }, WHITE),
    ]).toEqual([true, Number.POSITIVE_INFINITY])
  })
})

describe('the worst line of a block', () => {
  const navy: LineShot = shotOf(40, (): Rgb => NAVY)
  const dark: TextColour = { red: 40, green: 40, blue: 40, alpha: 1 }

  it('passes a block whose every line reaches its contrast', () => {
    expect(worstLine([{ shot: navy, colour: WHITE, required: 4.5 }])).toBeUndefined()
  })

  it('judges each line in its own colour and names the one furthest short', () => {
    const grey: TextColour = { red: 120, green: 120, blue: 120, alpha: 1 }
    const verdict: LineVerdict | undefined = worstLine([
      { shot: navy, colour: WHITE, required: 4.5 },
      { shot: navy, colour: grey, required: 4.5 },
      { shot: navy, colour: dark, required: 3 },
    ])
    expect([verdict?.required, (verdict?.measured ?? 0) < 1.5]).toEqual([3, true])
  })

  it('holds a large line to its own lower contrast', () => {
    const mid: TextColour = { red: 120, green: 128, blue: 140, alpha: 1 }
    const ratio: number = lineContrast(navy, mid)
    expect([
      ratio > 3 && ratio < 4.5,
      worstLine([{ shot: navy, colour: mid, required: 3 }]),
      worstLine([{ shot: navy, colour: mid, required: 4.5 }])?.required,
    ]).toEqual([true, undefined, 4.5])
  })

  it('does not judge a line drawn fully transparent', () => {
    expect(worstLine([{ shot: navy, colour: { ...dark, alpha: 0 }, required: 4.5 }])).toBeUndefined()
  })

  it('passes a block with no lines', () => {
    expect(worstLine([])).toBeUndefined()
  })
})

// A pale first half and a navy second half, 80 device pixels wide: white text fails on the first and passes on the second.
const HALVES: LineShot = shotOf(80, (column: number): Rgb => (column < 40 ? PALE : NAVY))

// The same line with the text shown from a column on: every pixel before it as the background, each after it lighter.
const shownFrom = (shot: LineShot, from: number): LineShot =>
  shotOf(shot.width, (column: number, row: number): Rgb => {
    const offset: number = (row * shot.width + column) * 4
    const at: Rgb = [shot.pixels[offset] ?? 0, shot.pixels[offset + 1] ?? 0, shot.pixels[offset + 2] ?? 0]
    return column < from ? at : [Math.min(255, at[0] + 1), at[1], at[2]]
  })

describe('the stretches of a line its text shows in', () => {
  it('does not judge a line whose text changes no pixel, as a box drawn over it hides it', () => {
    expect(worstLine([{ shot: HALVES, ink: HALVES, colour: WHITE, required: 4.5 }])).toBeUndefined()
  })

  it('judges only the windows where the text shows', () => {
    expect([
      worstLine([{ shot: HALVES, ink: shownFrom(HALVES, 60), colour: WHITE, required: 4.5 }]),
      worstLine([{ shot: HALVES, ink: shownFrom(HALVES, 0), colour: WHITE, required: 4.5 }])?.required,
    ]).toEqual([undefined, 4.5])
  })

  it('still judges text a single step away from the colour beneath it', () => {
    const navy: LineShot = shotOf(40, (): Rgb => NAVY)
    const barely: TextColour = { red: NAVY[0] + 1, green: NAVY[1], blue: NAVY[2], alpha: 1 }
    expect(worstLine([{ shot: navy, ink: shownFrom(navy, 0), colour: barely, required: 3 }])?.required).toBe(3)
  })

  it('judges every window of a line shot only without its text', () => {
    expect(worstLine([{ shot: HALVES, colour: WHITE, required: 4.5 }])?.required).toBe(4.5)
  })
})

describe('text contrast', () => {
  it('passes text that reaches its contrast', () => {
    expect(textContrastMessage('p.lead', 4.5, 4.5, 'bgGradient')).toBeUndefined()
  })

  it('names the text, its worst contrast, what lies beneath it and the contrast it needs', () => {
    expect([
      textContrastMessage('p.lead', 2.314, 4.5, 'bgGradient'),
      textContrastMessage('h2.title', 1.2, 3, 'shortTextContent'),
    ]).toEqual([
      'p.lead sets text whose least legible part contrasts 2.31:1 with the gradient beneath it, below 4.5:1; ' +
        'darken or lighten the ground under every part of the text, or lay an opaque colour beneath it',
      'h2.title sets text whose least legible part contrasts 1.20:1 with what lies beneath it, below 3:1; ' +
        'darken or lighten the ground under every part of the text, or lay an opaque colour beneath it',
    ])
  })
})

// A label 122 pixels wide on a line 20 pixels tall, as a pill under an open menu is.
const LABEL: Parameters<typeof lineProbePoints>[0] = { left: 100, top: 286, right: 222, bottom: 306 }

const acrossOf = (points: readonly ViewportPoint[]): readonly number[] => [
  ...new Set(points.slice(1).map(([across]: ViewportPoint): number => across)),
]

describe('the points a line is probed at for a box over it', () => {
  it('starts at the middle of the line', () => {
    expect(lineProbePoints(LABEL)[0]).toEqual([161, 296])
  })

  it('probes within a twentieth of the top and the bottom, so a box over a tenth of the height covers a point', () => {
    const rows: ReadonlySet<number> = new Set(lineProbePoints(LABEL).map(([, down]: ViewportPoint): number => down))
    expect([...rows].toSorted((lower: number, higher: number): number => lower - higher)).toEqual([287, 296, 305])
  })

  it('places columns from near the start to near the end, no farther apart than one line height', () => {
    expect(acrossOf(lineProbePoints(LABEL))).toEqual([101, 121, 141, 161, 181, 201, 221])
  })

  it('probes a line narrower than it is tall near both its ends', () => {
    expect(acrossOf(lineProbePoints({ left: 0, top: 0, right: 10, bottom: 20 }))).toEqual([1, 9])
  })

  it('probes a line no wider than its insets at its middle column', () => {
    expect(acrossOf(lineProbePoints({ left: 0, top: 0, right: 1, bottom: 20 }))).toEqual([0.5])
  })

  it('bounds the columns of a very long line', () => {
    expect(acrossOf(lineProbePoints({ left: 0, top: 0, right: 4000, bottom: 10 }))).toHaveLength(32)
  })
})
