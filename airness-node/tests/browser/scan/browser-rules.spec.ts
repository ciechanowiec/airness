import { describe, expect, it } from 'vitest'
import type { FontFaceFacts, LayoutNode, LayoutSnapshot, MediaFacts } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import {
  type DisclosureProbe,
  disclosureDefects,
  type FocusArea,
  type FocusPosition,
  type FocusSample,
  focusSampleShares,
  hasContrastingFocus,
  hasVisibleFocus,
  instability,
  isFocusBackwards,
  obscuringContent,
  type PageFinding,
  requiredFocusArea,
  restingCandidates,
  restingPageFindings,
} from '@/browser/scan/browser-rules'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const messages = (candidates: readonly CandidateFinding[]): readonly string[] =>
  candidates.map((candidate: CandidateFinding): string => `${candidate.rule}: ${candidate.message}`)

// The candidates one rule of the resting scan finds on a page, read from every rule's candidates.
const candidatesOf = (rule: string, snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  restingCandidates(snapshot).filter((candidate: CandidateFinding): boolean => candidate.rule === rule)

const smallTextParagraph = (fontSize: number, fields: Partial<LayoutNode> = {}): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({
      index: 1,
      parent: 0,
      tag: 'p',
      label: 'p.note',
      rects: [rect(0, 0, 200, 20)],
      textRects: [rect(0, 0, 120, 14)],
      fontSize,
      ...fields,
    }),
  ])

describe('small text', () => {
  it('fails text below 12 px and passes text at 12 px', () => {
    expect([
      messages(candidatesOf('small-text', smallTextParagraph(11.5))),
      messages(candidatesOf('small-text', smallTextParagraph(12))),
    ]).toEqual([['small-text: text rendered at 11.5px, below 12px: p.note'], []])
  })

  it('ignores text nobody sees: visually hidden, hidden from assistive technology, or not rendered', () => {
    expect(
      [
        smallTextParagraph(8, { isClipped: true }),
        smallTextParagraph(8, { isAriaHidden: true }),
        smallTextParagraph(8, { visibility: 'hidden' }),
        smallTextParagraph(8, { textRects: [] }),
      ].flatMap((snapshot: LayoutSnapshot): readonly CandidateFinding[] => restingCandidates(snapshot)),
    ).toEqual([])
  })
})

const RASTER: MediaFacts = {
  isComplete: true,
  isVector: false,
  naturalWidth: 800,
  naturalHeight: 600,
  contentWidth: 400,
  contentHeight: 300,
  objectFit: 'fill',
  reservedWidth: 400,
  reservedHeight: 300,
  encodedBytes: 0,
}

const image = (media: Partial<MediaFacts>, fields: Partial<LayoutNode> = {}): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({
      index: 1,
      parent: 0,
      tag: 'img',
      label: 'img.hero',
      rects: [rect(0, 0, 400, 300)],
      media: { ...RASTER, ...media },
      ...fields,
    }),
  ])

describe('image rules', () => {
  it('passes an image served at its size, in proportion, with its space reserved', () => {
    const valid: LayoutSnapshot = image({})
    expect(restingCandidates(valid)).toEqual([])
  })

  it('fails an image that did not load, but not a vector without an intrinsic size', () => {
    expect([
      messages(candidatesOf('image-load', image({ isComplete: false }))),
      messages(candidatesOf('image-load', image({ naturalWidth: 0 }))),
      messages(candidatesOf('image-load', image({ naturalWidth: 0, isVector: true }))),
    ]).toEqual([
      ['image-load: image did not load (complete false, natural width 800): img.hero'],
      ['image-load: image did not load (complete true, natural width 0): img.hero'],
      [],
    ])
  })

  it('fails a stretched image unless object-fit keeps its proportions', () => {
    expect([
      messages(candidatesOf('image-distorted', image({ contentHeight: 200 }))),
      messages(candidatesOf('image-distorted', image({ contentHeight: 200, objectFit: 'cover' }))),
      messages(candidatesOf('image-distorted', image({ contentHeight: 301 }))),
    ]).toEqual([
      ['image-distorted: image rendered at 400x200px from a 800x600px source, out of proportion: img.hero'],
      [],
      [],
    ])
  })

  it('fails an image enlarged by more than 10%, at the scale its object-fit displays it', () => {
    expect([
      messages(candidatesOf('image-upscaled', image({ naturalWidth: 300, naturalHeight: 225 }))),
      messages(candidatesOf('image-upscaled', image({ naturalWidth: 370, naturalHeight: 278 }))),
      messages(candidatesOf('image-upscaled', image({ naturalWidth: 400, naturalHeight: 100, objectFit: 'cover' })))
        .length,
      messages(
        candidatesOf(
          'image-upscaled',
          image({
            naturalWidth: 400,
            naturalHeight: 100,
            objectFit: 'contain',
          }),
        ),
      ).length,
      messages(candidatesOf('image-upscaled', image({ naturalWidth: 100, naturalHeight: 75, objectFit: 'none' })))
        .length,
      messages(
        candidatesOf(
          'image-upscaled',
          image({
            naturalWidth: 100,
            naturalHeight: 75,
            objectFit: 'scale-down',
          }),
        ),
      ).length,
    ]).toEqual([
      ['image-upscaled: image source 300x225px displayed at 133% in a 400x300px box; serve a larger source: img.hero'],
      [],
      1,
      0,
      0,
      0,
    ])
  })

  it('fails a source denser than any screen draws, at the scale its object-fit displays it', () => {
    expect(messages(candidatesOf('image-oversized', image({ naturalWidth: 4000, naturalHeight: 3000 })))).toEqual([
      'image-oversized: image source 4000x3000px fills a 400x300px box at 10.0 source pixels per CSS pixel, ' +
        'beyond the 3 any screen draws, so 10.9 megapixels are decoded and never shown; serve a smaller source, ' +
        'or a srcset whose sizes match the box: img.hero',
    ])
    expect(
      [
        image({ naturalWidth: 4000, naturalHeight: 1000, objectFit: 'contain' }),
        image({ naturalWidth: 4000, naturalHeight: 1000, objectFit: 'cover' }),
        image({ naturalWidth: 4000, naturalHeight: 3000, objectFit: 'none' }),
        image({ naturalWidth: 4000, naturalHeight: 3000, isVector: true }),
      ].map((snapshot: LayoutSnapshot): number => candidatesOf('image-oversized', snapshot).length),
    ).toEqual([1, 0, 0, 0])
  })

  it('passes a source the densest screen uses, and one whose surplus is under a mebipixel', () => {
    expect(
      [
        image({ naturalWidth: 1200, naturalHeight: 900 }),
        image({ naturalWidth: 1300, naturalHeight: 975 }),
        image({ naturalWidth: 1400, naturalHeight: 1050 }),
        image({ naturalWidth: 64, naturalHeight: 64, contentWidth: 16, contentHeight: 16 }),
      ].flatMap((snapshot: LayoutSnapshot): readonly CandidateFinding[] => candidatesOf('image-oversized', snapshot)),
    ).toEqual([])
  })

  it('fails a file that costs more bits per pixel than a well-compressed photograph', () => {
    expect(messages(candidatesOf('image-heavy', image({ encodedBytes: 960_000 })))).toEqual([
      'image-heavy: image source 800x600px weighs 938 KiB, 16.0 bits per pixel, beyond the 4 a well-compressed ' +
        'photograph needs; encode it as AVIF, WebP or a JPEG of moderate quality: img.hero',
    ])
  })

  it('judges the file a source set or a picture chose, by the pixels that file decodes to', () => {
    expect(
      [
        image({ naturalWidth: 1600, naturalHeight: 1200, encodedBytes: 1_200_000 }),
        image({ naturalWidth: 1600, naturalHeight: 1200, encodedBytes: 600_000 }),
      ].map((snapshot: LayoutSnapshot): number => candidatesOf('image-heavy', snapshot).length),
    ).toEqual([1, 0])
  })

  it('passes a file it cannot weigh, a vector, a file under 100 KiB and a well-compressed photograph', () => {
    expect(
      [
        image({ encodedBytes: 0 }),
        image({ encodedBytes: 960_000, isVector: true }),
        image({ naturalWidth: 100, naturalHeight: 100, encodedBytes: 102_399 }),
        image({ encodedBytes: 240_000 }),
        image({ encodedBytes: 960_000 }, { tag: 'video' }),
      ].flatMap((snapshot: LayoutSnapshot): readonly CandidateFinding[] => candidatesOf('image-heavy', snapshot)),
    ).toEqual([])
  })

  it('fails media that takes a different box once loaded, unless it is out of flow', () => {
    expect([
      messages(candidatesOf('media-space', image({ reservedWidth: 400, reservedHeight: 0 }))),
      messages(candidatesOf('media-space', image({ reservedHeight: 0 }, { position: 'absolute' }))),
    ]).toEqual([
      [
        'media-space: img reserves 400x0px before loading and takes 400x300px after; give it width and height ' +
          'attributes or an aspect-ratio: img.hero',
      ],
      [],
    ])
  })
})

const fontPage = (
  faces: readonly FontFaceFacts[],
  fontFamily: string = '"Inter", "Inter Fallback", sans-serif',
): LayoutSnapshot => ({
  ...snapshotOf([
    BODY,
    nodeOf({
      index: 1,
      parent: 0,
      textRects: [rect(0, 0, 10, 10)],
      fontFamily,
    }),
  ]),
  fontFaces: faces,
})

const fontFace = (family: string, status: string): FontFaceFacts => ({
  family,
  status,
  weight: '400',
  style: 'normal',
})

const unloadedFonts = (snapshot: LayoutSnapshot): readonly string[] =>
  restingPageFindings(snapshot)
    .filter((finding: PageFinding): boolean => finding.rule === 'font-load')
    .map((finding: PageFinding): string => finding.message)

describe('font loading', () => {
  it('passes a used family with a loaded face, and a fallback face the browser never needed', () => {
    expect(
      unloadedFonts(
        fontPage([fontFace('Inter', 'loaded'), fontFace('Inter', 'unloaded'), fontFace('Inter Fallback', 'unloaded')]),
      ),
    ).toEqual([])
  })

  it('fails a used face that errored or is still loading, and a used family with no face loaded', () => {
    expect([
      unloadedFonts(fontPage([fontFace('Inter', 'loaded'), fontFace('Inter', 'error')])),
      unloadedFonts(fontPage([fontFace('Inter', 'unloaded')])),
      unloadedFonts(fontPage([fontFace('Inter', 'loading')], 'Georgia, Inter')),
    ]).toEqual([
      ['@font-face "Inter" 400 normal is error after the page settled'],
      ['@font-face "inter" is used by the page\'s text and none of its faces loaded'],
      ['@font-face "Inter" 400 normal is loading after the page settled'],
    ])
  })

  it('ignores a family no text uses', () => {
    expect(unloadedFonts(fontPage([fontFace('Display', 'error')], 'system-ui'))).toEqual([])
  })
})

const placed = (top: number, left: number, changes: Partial<FocusPosition> = {}): FocusPosition => ({
  top,
  bottom: top + 40,
  left,
  right: left + 100,
  landmark: 'main',
  isUnplaced: false,
  isRightToLeft: false,
  ...changes,
})

// Whether one pixel changing from `unfocused` to `focused` is a contrasting focus change.
const isContrastingChange = (unfocused: readonly number[], focused: readonly number[]): boolean =>
  hasContrastingFocus({ unfocused, focused, scale: 1, required: 1 })

const pixels = (count: number, colour: readonly number[]): readonly number[] =>
  Array.from({ length: count }, (): readonly number[] => colour).flat()

// Points of a focused element: under the site header, under a cookie bar, and showing.
const SITE_HEADER: FocusSample = { isCovered: true, coveredBy: 'header.site' }
const COOKIE_BAR: FocusSample = { isCovered: true, coveredBy: 'div#cookies' }
const SHOWN: FocusSample = { isCovered: false, coveredBy: '' }

describe('focus and disclosures', () => {
  it('reports at AAA a focused element any part of which is covered, and whether all of it is', () => {
    expect([
      obscuringContent([SITE_HEADER, SITE_HEADER], 'AAA'),
      obscuringContent([SITE_HEADER, SHOWN, COOKIE_BAR], 'AAA'),
      obscuringContent([SHOWN, SHOWN], 'AAA'),
      obscuringContent([], 'AAA'),
    ]).toEqual([
      { coveredBy: 'header.site', isEntire: true },
      { coveredBy: 'header.site, div#cookies', isEntire: false },
      undefined,
      undefined,
    ])
  })

  it('reports at AA only a focused element covered whole, as WCAG 2.4.11 asks', () => {
    expect([obscuringContent([SITE_HEADER, SHOWN], 'AA'), obscuringContent([SITE_HEADER, COOKIE_BAR], 'AA')]).toEqual([
      undefined,
      { coveredBy: 'header.site, div#cookies', isEntire: true },
    ])
  })

  it('lays the points to ask about over the part of a focused box in view, as shares of the box', () => {
    expect([
      focusSampleShares([10, 20, 34, 44], { width: 100, height: 100 }),
      focusSampleShares([-20, 0, 20, 10], { width: 100, height: 100 }),
      focusSampleShares([0, 200, 10, 210], { width: 100, height: 100 }),
    ]).toEqual([
      [2, 12, 22].flatMap((pointY: number): readonly (readonly [number, number])[] =>
        [2, 12, 22].map((pointX: number): readonly [number, number] => [pointX / 24, pointY / 24]),
      ),
      [2, 8].flatMap((pointY: number): readonly (readonly [number, number])[] =>
        [22, 30, 38].map((pointX: number): readonly [number, number] => [pointX / 40, pointY / 10]),
      ),
      [],
    ])
  })

  it('reads a focus indicator from any differing pixel', () => {
    expect([
      hasVisibleFocus(Uint8Array.of(1, 2, 3), Uint8Array.of(1, 2, 3)),
      hasVisibleFocus(Uint8Array.of(1, 2, 3), Uint8Array.of(1, 9, 3)),
      hasVisibleFocus(Uint8Array.of(1, 2), Uint8Array.of(1, 2, 3)),
    ]).toEqual([false, true, true])
  })

  it('takes a byte one step off for the same thing drawn again, and two steps for a change', () => {
    expect([
      hasVisibleFocus(Uint8Array.of(208, 208, 211), Uint8Array.of(208, 208, 210)),
      hasVisibleFocus(Uint8Array.of(208, 208, 210), Uint8Array.of(208, 208, 211)),
      hasVisibleFocus(Uint8Array.of(208, 208, 210), Uint8Array.of(208, 208, 212)),
    ]).toEqual([false, false, true])
  })

  it('measures the WCAG contrast ratio from either side, and needs at least 3:1', () => {
    const white: readonly number[] = [255, 255, 255, 255]
    const black: readonly number[] = [0, 0, 0, 255]
    // A grey of 148 contrasts 3.03:1 with white, and one of 149 contrasts 2.99:1.
    const passingGrey: readonly number[] = [148, 148, 148, 255]
    const failingGrey: readonly number[] = [149, 149, 149, 255]
    expect([
      isContrastingChange(white, black),
      isContrastingChange(black, white),
      isContrastingChange(white, white),
      isContrastingChange(white, passingGrey),
      isContrastingChange(passingGrey, white),
      isContrastingChange(white, failingGrey),
    ]).toEqual([true, true, false, true, true, false])
  })

  it('accepts a focus change whose contrasting pixels cover the required area, counted in CSS pixels', () => {
    const white: readonly number[] = [255, 255, 255, 255]
    const unfocused: readonly number[] = pixels(20, white)
    // Ten of twenty pixels turn dark blue (contrast 8.6:1), the rest stay white.
    const ring: readonly number[] = [...pixels(10, [29, 78, 216, 255]), ...pixels(10, white)]
    // Every pixel turns a pale grey (contrast 1.1:1).
    const tint: readonly number[] = pixels(20, [243, 244, 246, 255])
    expect([
      hasContrastingFocus({ unfocused, focused: ring, scale: 1, required: 10 }),
      hasContrastingFocus({ unfocused, focused: ring, scale: 1, required: 10.5 }),
      hasContrastingFocus({ unfocused, focused: ring, scale: 2, required: 10 }),
      hasContrastingFocus({ unfocused, focused: tint, scale: 1, required: 1 }),
    ]).toEqual([true, false, false, false])
  })

  it("asks an author's indicator for the 2px perimeter, and the browser's own ring for a line along half a side", () => {
    const area: FocusArea = { perimeter: 624, extent: 120 }
    expect([
      requiredFocusArea(area, 'solid'),
      requiredFocusArea(area, 'none'),
      requiredFocusArea(area, 'dashed'),
      requiredFocusArea(area, 'auto'),
    ]).toEqual([624, 624, 624, 60])
  })

  it('reports focus moving entirely above the previous element in the same landmark', () => {
    expect([
      // The next row, and the next control on the same row.
      isFocusBackwards(placed(100, 0), placed(200, 0)),
      isFocusBackwards(placed(100, 0), placed(100, 120)),
      // Back up the page, beside or behind the previous control.
      isFocusBackwards(placed(200, 0), placed(100, 0)),
      isFocusBackwards(placed(200, 120), placed(100, 50)),
      // Overlapping rows are not entirely above.
      isFocusBackwards(placed(200, 0), placed(170, 0)),
    ]).toEqual([false, false, true, true, false])
  })

  it('lets focus climb to the head of the next column, in either direction of text', () => {
    expect([
      isFocusBackwards(placed(400, 0), placed(100, 120)),
      isFocusBackwards(placed(400, 200, { isRightToLeft: true }), placed(100, 50, { isRightToLeft: true })),
      isFocusBackwards(placed(400, 0, { isRightToLeft: true }), placed(100, 120, { isRightToLeft: true })),
    ]).toEqual([false, false, true])
  })

  it('compares positions only within one landmark and only where they mean an order', () => {
    expect([
      isFocusBackwards(placed(900, 0, { landmark: 'footer' }), placed(100, 0)),
      isFocusBackwards(placed(200, 0), placed(100, 0, { isUnplaced: true })),
      isFocusBackwards(placed(200, 0, { isUnplaced: true }), placed(100, 0)),
    ]).toEqual([false, false, false])
  })

  it('holds a popup to Escape and focus return, and an accordion to neither', () => {
    const probe: DisclosureProbe = {
      wasOpened: true,
      isPopup: true,
      closedOnEscape: true,
      focusReturned: true,
    }
    expect([
      disclosureDefects(probe),
      disclosureDefects({ ...probe, closedOnEscape: false }),
      disclosureDefects({ ...probe, focusReturned: false }),
      disclosureDefects({ ...probe, isPopup: false, closedOnEscape: false, focusReturned: false }),
      disclosureDefects({ ...probe, wasOpened: false }),
    ]).toEqual([
      [],
      ['Escape does not close it'],
      ['focus does not return to its control after Escape'],
      [],
      ['activation did not open the disclosure'],
    ])
  })
})

const bannerPage = (top: number, extra: readonly LayoutNode[] = []): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({
      index: 1,
      parent: 0,
      label: 'div.banner',
      rects: [rect(0, top, 100, top + 50)],
    }),
    ...extra,
  ])

describe('stability', () => {
  it('ignores cleanup of hidden streaming markers without masking visible changes', () => {
    const marker: LayoutNode = nodeOf({ index: 1, parent: 0, label: 'template.pending', rects: [], textRects: [] })
    const content: LayoutNode = nodeOf({ index: 2, parent: 0, label: 'p.content', rects: [rect(0, 10, 100, 30)] })
    const before: LayoutSnapshot = snapshotOf([BODY, marker, content])
    expect(instability(before, snapshotOf([BODY, { ...content, index: 1 }]))).toBeUndefined()
    expect(instability(before, snapshotOf([BODY, { ...content, index: 1, rects: [rect(0, 20, 100, 40)] }]))).toBe(
      'p.content moved between two measurements',
    )
  })

  it('still detects content appearing and text without an element box', () => {
    const hidden: LayoutNode = nodeOf({ index: 2, parent: 0, rects: [], textRects: [] })
    const before: LayoutSnapshot = bannerPage(10, [hidden])
    expect(instability(before, bannerPage(10, [{ ...hidden, rects: [rect(0, 70, 100, 90)] }]))).toBe(
      'the element count changed from 2 to 3',
    )
    expect(instability(before, bannerPage(10, [{ ...hidden, textRects: [rect(0, 70, 100, 90)] }]))).toBe(
      'the element count changed from 2 to 3',
    )
  })

  it('accepts geometry that moved by at most one pixel', () => {
    expect(instability(bannerPage(10), bannerPage(11))).toBeUndefined()
  })

  it('names what moved or what appeared', () => {
    expect([
      instability(bannerPage(10), bannerPage(12)),
      instability(bannerPage(10), bannerPage(10, [nodeOf({ index: 2, parent: 0, rects: [rect(0, 70, 100, 90)] })])),
    ]).toEqual(['div.banner moved between two measurements', 'the element count changed from 2 to 3'])
  })
})
