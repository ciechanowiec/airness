import { describe, expect, it } from 'vitest'
import { findPlaceholderText } from '@/browser/layout/layout-placeholder'
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

// A paragraph setting the given text nodes of its own, inside the given wrapping element when one is named.
const paragraph = (texts: readonly string[], fields: Partial<LayoutNode> = {}, wrapper?: string): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({ index: 1, parent: 0, tag: wrapper ?? 'div', rects: [rect(0, 0, 300, 40)] }),
    nodeOf({
      index: 2,
      parent: 1,
      tag: 'p',
      label: 'p.total',
      rects: [rect(0, 0, 300, 20)],
      textRects: [rect(0, 0, 200, 16)],
      ownTexts: texts,
      fontSize: 16,
      ...fields,
    }),
  ])

const shown = (snapshot: LayoutSnapshot): readonly string[] =>
  findPlaceholderText(snapshot).map((candidate: CandidateFinding): string => candidate.message)

describe('placeholder text', () => {
  it.each([
    [['Total:', 'undefined', 'EUR'], 'undefined'],
    [['null'], 'null'],
    [['NaN'], 'NaN'],
    [['Total: NaN EUR'], 'NaN'],
    [['Ordered on Invalid Date'], 'Invalid Date'],
    [['Customer: [object Object]'], '[object Object]'],
    [['{{count}} items in the basket'], '{{count}}'],
    [['Hello, {{ name }}'], '{{ name }}'],
    [['??checkout.summary.title_en_US??'], '??checkout.summary.title_en_US??'],
  ])('reports %j as showing %s', (texts: readonly string[], placeholder: string) => {
    expect(shown(paragraph(texts))).toEqual([`text shows "${placeholder}", a value that never reached it: p.total`])
  })

  it.each(['Lorem ipsum dolor sit amet', 'LOREM IPSUM', 'About us: lorem  ipsum dolor'])(
    'reports the filler in "%s"',
    (text: string) => {
      const filler: string = /lorem\s+ipsum/iu.exec(text)?.[0] ?? ''
      expect(shown(paragraph([text]))).toEqual([
        `text shows "${filler}", filler nobody replaced with the page's own words: p.total`,
      ])
    },
  )

  it.each([
    [['Total: 5 EUR']],
    [['Lorem is a tree in the park']],
    [['The word lorem and the word ipsum']],
    [['A null result means the search found nothing.']],
    [['The value is undefined until the form is sent.']],
    [['Nancy', 'Nantes']],
    [['Use { and } to group terms']],
    [['Is it ready?? Not yet??']],
    [[]],
  ])('passes %j', (texts: readonly string[]) => {
    expect(shown(paragraph(texts))).toEqual([])
  })

  it.each(['code', 'pre', 'kbd', 'samp', 'var'])('passes a placeholder shown as code inside %s', (tag: string) => {
    expect(shown(paragraph(['null'], {}, tag))).toEqual([])
    expect(shown(paragraph(['{{name}}'], { tag }))).toEqual([])
  })

  it('passes a placeholder no reader sees', () => {
    expect(
      [
        paragraph(['undefined'], { isAriaHidden: true }),
        paragraph(['undefined'], { visibility: 'hidden' }),
        paragraph(['undefined'], { textRects: [] }),
      ].flatMap((snapshot: LayoutSnapshot): readonly string[] => shown(snapshot)),
    ).toEqual([])
  })

  it('is one of the resting element rules', () => {
    expect(
      restingCandidates(paragraph(['NaN'])).filter(
        (candidate: CandidateFinding): boolean => candidate.rule === 'placeholder-text',
      ),
    ).toHaveLength(1)
  })
})
