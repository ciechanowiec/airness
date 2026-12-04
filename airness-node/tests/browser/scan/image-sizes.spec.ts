import { describe, expect, it } from 'vitest'
import { type SizesGrammar, sizesEntriesOf, sizesPartsOf, sizesSlotOf } from '@/browser/layout/layout-sizes.js'
import type { LayoutSnapshot, MediaFacts } from '@/browser/layout/layout-snapshot.js'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions.js'
import { restingCandidates } from '@/browser/scan/browser-rules.js'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

// A phone 390px wide, whose root font size is 16px, answering the media conditions a `sizes` names in each of
// the syntaxes media queries allow, and resolving the lengths it names in the units it uses.
const VIEWPORT_WIDTH: number = 390
const REM: number = 16

// The environment `sizesSlotOf` asks of the page.
type SizesEnvironment = Parameters<typeof sizesSlotOf>[1]

const GRAMMAR: SizesGrammar = { sizesEntriesOf, sizesPartsOf }

const PHONE: SizesEnvironment = {
  matches: (condition: string): boolean =>
    ({
      '(min-width: 600px)': false,
      '(max-width: 600px)': true,
      '(width >= 600px)': false,
      '(width < 600px)': true,
      'not (min-width: 600px)': true,
      '(min-width: 300px) and (max-width: 600px)': true,
    })[condition] ?? false,
  widthOf: (length: string): number | undefined =>
    ({
      '100vw': VIEWPORT_WIDTH,
      '50vw': VIEWPORT_WIDTH / 2,
      '800px': 800,
      '200px': 200,
      '20rem': 20 * REM,
      'calc(100vw - 2rem)': VIEWPORT_WIDTH - 2 * REM,
      'min(100vw, 18rem)': Math.min(VIEWPORT_WIDTH, 18 * REM),
    })[length],
}

describe('the slot a sizes value gives an image', () => {
  it('takes the length of the first entry whose condition matches, in either media query syntax', () => {
    expect([
      sizesSlotOf('(min-width: 600px) 800px, 200px', PHONE, GRAMMAR),
      sizesSlotOf('(max-width: 600px) 200px, 800px', PHONE, GRAMMAR),
      sizesSlotOf('(width >= 600px) 800px, 50vw', PHONE, GRAMMAR),
      sizesSlotOf('(width < 600px) 50vw, 800px', PHONE, GRAMMAR),
      sizesSlotOf('not (min-width: 600px) 20rem, 800px', PHONE, GRAMMAR),
      sizesSlotOf('(min-width: 300px) and (max-width: 600px) 200px, 800px', PHONE, GRAMMAR),
    ]).toEqual([200, 200, VIEWPORT_WIDTH / 2, VIEWPORT_WIDTH / 2, 20 * REM, 200])
  })

  it('reads a function length whole, commas inside it included', () => {
    expect([
      sizesSlotOf('calc(100vw - 2rem)', PHONE, GRAMMAR),
      sizesSlotOf('(min-width: 600px) 800px, min(100vw, 18rem)', PHONE, GRAMMAR),
      sizesSlotOf('(max-width: 600px) min(100vw, 18rem), 800px', PHONE, GRAMMAR),
    ]).toEqual([VIEWPORT_WIDTH - 2 * REM, 18 * REM, 18 * REM])
  })

  it('skips an entry whose length is not one, or that names no length, as the browser does', () => {
    expect([
      sizesSlotOf('(max-width: 600px) 40%, 200px', PHONE, GRAMMAR),
      sizesSlotOf('(max-width: 600px), 200px', PHONE, GRAMMAR),
      sizesSlotOf('(unknown-feature) 800px, 200px', PHONE, GRAMMAR),
      sizesSlotOf('200px)', PHONE, GRAMMAR),
    ]).toEqual([200, 200, 200, VIEWPORT_WIDTH])
  })

  it('falls back to the width of the viewport when no entry applies, or there is none', () => {
    expect([
      sizesSlotOf('', PHONE, GRAMMAR),
      sizesSlotOf('(min-width: 600px) 800px', PHONE, GRAMMAR),
      sizesSlotOf(' , ', PHONE, GRAMMAR),
    ]).toEqual([VIEWPORT_WIDTH, VIEWPORT_WIDTH, VIEWPORT_WIDTH])
  })

  it('answers nothing for a leading auto, which sizes a lazy image to its own box, in any case', () => {
    expect([sizesSlotOf('auto', PHONE, GRAMMAR), sizesSlotOf('AUTO, 200px', PHONE, GRAMMAR)]).toEqual([
      undefined,
      undefined,
    ])
  })
})

// A photograph of 800 by 600 drawn in a 200 by 150 box, then the same chosen from `w` descriptors.
const PHOTOGRAPH: MediaFacts = {
  isComplete: true,
  isVector: false,
  naturalWidth: 800,
  naturalHeight: 600,
  contentWidth: 200,
  contentHeight: 150,
  objectFit: 'fill',
  reservedWidth: 200,
  reservedHeight: 150,
  encodedBytes: 0,
}

const PICTURE: MediaFacts = { ...PHOTOGRAPH, sizes: '200px', slotWidth: 200 }

const pictureOf = (media: Partial<MediaFacts>, base: MediaFacts = PICTURE): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({
      index: 1,
      parent: 0,
      tag: 'img',
      label: 'img.portrait',
      rects: [rect(0, 0, 200, 150)],
      media: { ...base, ...media },
    }),
  ])

const sizesFindings = (snapshot: LayoutSnapshot): readonly string[] =>
  restingCandidates(snapshot)
    .filter((candidate: CandidateFinding): boolean => candidate.rule === 'image-sizes')
    .map((candidate: CandidateFinding): string => candidate.message)

describe('an image whose sizes misstates the width it is drawn at', () => {
  it('fails a slot of the whole viewport for an image drawn in a narrow box', () => {
    expect(sizesFindings(pictureOf({ sizes: '(min-width: 600px) 800px, 100vw', slotWidth: 390 }))).toEqual([
      'image sizes gives a 390px slot to an image drawn 200px wide in a 200px box ' +
        '(sizes="(min-width: 600px) 800px, 100vw"), so the browser picks its source for the wrong width; make ' +
        'sizes match the width the image is drawn at, or give a lazy image sizes="auto": img.portrait',
    ])
  })

  it('fails a slot narrower than the image is drawn at, and names a source declaring no sizes', () => {
    expect(sizesFindings(pictureOf({ slotWidth: 120 }))).toHaveLength(1)
    expect(sizesFindings(pictureOf({ sizes: '', slotWidth: 390 }))[0]).toContain('(no sizes)')
  })

  it('accepts a slot within a fifth of the width, or within the width of a scrollbar', () => {
    expect(
      [
        pictureOf({ slotWidth: 240 }),
        pictureOf({ slotWidth: 160 }),
        pictureOf({ slotWidth: 40, contentWidth: 50, naturalWidth: 200, naturalHeight: 150, contentHeight: 37.5 }),
      ].flatMap((snapshot: LayoutSnapshot): readonly string[] => sizesFindings(snapshot)),
    ).toEqual([])
  })

  it('accepts a slot as wide as a cropped cover image is drawn, and as narrow as its box', () => {
    const cropped: Partial<MediaFacts> = { objectFit: 'cover', contentWidth: 200, contentHeight: 300 }
    expect(
      [400, 200].flatMap((slotWidth: number): readonly string[] => sizesFindings(pictureOf({ ...cropped, slotWidth }))),
    ).toEqual([])
    expect(sizesFindings(pictureOf({ ...cropped, slotWidth: 600 }))).toHaveLength(1)
  })

  it('does not judge an image without a slot, a vector, or one that did not load', () => {
    expect(
      [
        pictureOf({}, PHOTOGRAPH),
        pictureOf({ isVector: true, slotWidth: 390 }),
        pictureOf({ naturalWidth: 0, slotWidth: 390 }),
      ].flatMap((snapshot: LayoutSnapshot): readonly string[] => sizesFindings(snapshot)),
    ).toEqual([])
  })
})
