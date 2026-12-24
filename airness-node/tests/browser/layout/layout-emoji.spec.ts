import { describe, expect, it } from 'vitest'
import type { LayoutNode } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { restingCandidates } from '@/browser/scan/browser-rules'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const shownAs = (index: number, tag: string, text: string, fields: Partial<LayoutNode> = {}): LayoutNode =>
  nodeOf({
    index,
    parent: 0,
    tag,
    label: tag,
    ownTexts: text === '' ? [] : [text],
    rects: [rect(10, 10, 60, 40)],
    textRects: text === '' ? [] : [rect(12, 12, 58, 38)],
    ...fields,
  })

const iconsOn = (nodes: readonly LayoutNode[]): readonly string[] =>
  restingCandidates(snapshotOf([BODY, ...nodes]))
    .filter((candidate: CandidateFinding): boolean => candidate.rule === 'emoji-icon')
    .map((candidate: CandidateFinding): string => candidate.message.replace(/ uses .*$/u, ''))

describe('an emoji used as an icon', () => {
  it.each([
    ['button', '\u{1F5D1}\u{FE0F}'],
    ['a', '\u{1F680} Get started'],
    ['h2', 'Fast \u{26A1}'],
    ['summary', '\u{2699}\u{FE0F} Settings'],
    ['button', '\u{1F469}\u{1F3FD}\u{200D}\u{1F4BB} Profile'],
  ])('is reported in a %s that shows %s', (tag: string, text: string) => {
    expect(iconsOn([shownAs(1, tag, text)])).toEqual([`"${text}"`])
  })

  it.each([
    ['a', 'What is the \u{1F41E}(n) of your code'],
    ['h2', 'Brand\u{2122} \u{00A9} 2026 \u{2192}'],
    ['button', '\u{2713} Saved'],
    ['button', '\u{26A1}\u{FE0E} Fast'],
    ['a', '\u{1F1F5}\u{1F1F1} Polski'],
    ['p', '\u{1F600} Hello'],
    ['a', `\u{1F680} ${'A story told at some length '.repeat(2)}`],
  ])('is not seen in a %s that shows %s', (tag: string, text: string) => {
    expect(iconsOn([shownAs(1, tag, text)])).toEqual([])
  })

  it('is found in an element of its own, and once where a heading holds the link', () => {
    expect(
      iconsOn([
        shownAs(1, 'h3', ''),
        shownAs(2, 'a', 'Reports', { parent: 1 }),
        shownAs(3, 'span', '\u{1F4CA}', { parent: 2 }),
        shownAs(4, 'span', '\u{1F4C8}', { visibility: 'hidden' }),
      ]),
    ).toEqual(['"Reports \u{1F4CA}"'])
  })

  it('is what a picker of six offers, and an icon in a toolbar of three', () => {
    const emoji: readonly string[] = ['\u{1F600}', '\u{1F680}', '\u{1F389}', '\u{1F440}', '\u{1F44D}', '\u{1F41E}']
    const buttons = (count: number): readonly LayoutNode[] => [
      shownAs(1, 'div', ''),
      ...emoji
        .slice(0, count)
        .map((one: string, at: number): LayoutNode => shownAs(at + 2, 'button', one, { parent: 1 })),
    ]
    expect(iconsOn(buttons(6))).toEqual([])
    expect(iconsOn(buttons(3))).toHaveLength(3)
  })
})
