import { describe, expect, it } from 'vitest'
import type { ColorBytes, EntryFacts } from '@/browser/layout/layout-facts'
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const WHITE: ColorBytes = [255, 255, 255, 255]
const GREY: ColorBytes = [130, 130, 130, 255]
const PALE: ColorBytes = [192, 196, 204, 255]

const page = (entry: Partial<EntryFacts>, fields: Partial<LayoutNode> = {}): LayoutSnapshot => ({
  ...snapshotOf([
    BODY,
    nodeOf({ index: 1, parent: 0, label: 'input#club', tag: 'input', rects: [rect(10, 10, 300, 50)], ...fields }),
  ]),
  design: {
    entries: [{ node: 1, placeholder: '', isLabelled: true, colors: undefined, ...entry }],
    links: [],
    ground: undefined,
    colorScheme: 'normal',
    lazyLargest: -1,
  },
})

const shown = (snapshot: LayoutSnapshot): readonly string[] =>
  restingCandidates(snapshot).map((candidate: CandidateFinding): string => `[${candidate.rule}] ${candidate.message}`)

describe('a field no visible text names', () => {
  it('is reported, and told apart from one only its placeholder names', () => {
    expect(shown(page({ isLabelled: false }))).toEqual([
      '[field-label] nothing a reader sees says what this field is for; give it a visible label: input#club',
    ])
    expect(shown(page({ isLabelled: false, placeholder: 'Club' }))).toEqual([
      '[field-label] only the placeholder "Club" says what this field is for, and it goes as they type; ' +
        'give it a visible label: input#club',
    ])
  })

  it('is not judged where it is not rendered, nor once it is labelled', () => {
    expect(shown(page({ isLabelled: false }, { visibility: 'hidden' }))).toEqual([])
    expect(shown(page({ isLabelled: false, node: 9 }))).toEqual([])
    expect(shown(page({ placeholder: 'Rovers' }))).toEqual([])
  })
})

describe('a placeholder', () => {
  it('is reported below the contrast text needs', () => {
    expect(shown(page({ placeholder: 'Leeds', colors: [PALE, WHITE] }))).toEqual([
      '[placeholder-contrast] the placeholder "Leeds" contrasts 1.75:1 with its field, below 4.5:1: input#club',
    ])
  })

  it('needs less where it is large', () => {
    const colors: readonly [ColorBytes, ColorBytes] = [GREY, WHITE]
    expect(shown(page({ placeholder: 'Leeds', colors }))).toHaveLength(1)
    expect(shown(page({ placeholder: 'Leeds', colors }, { fontSize: 24 }))).toEqual([])
  })
})
