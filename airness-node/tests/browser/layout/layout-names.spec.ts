import { describe, expect, it } from 'vitest'
import { judgeLayout } from '@/browser/layout/layout-defects'
import { nodeSubject, subjectText } from '@/browser/layout/layout-names'
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { BrowserFinding } from '@/browser/scan/browser-findings'
import { LAYOUT_MINIMUM_GAP } from '@/settings'
import { BODY, nodeOf, rect, snapshotOf, TINT } from '../../helpers/layout-fixture.js'

const BOX: ReturnType<typeof rect> = rect(294, 290, 326, 322)

describe('an element named beside its label', () => {
  it('gives the name and the box of an element whose label has no text', () => {
    expect(subjectText({ label: 'a.btn.btn-sm', name: 'Next month', box: BOX })).toBe(
      'a.btn.btn-sm "Next month" at 294,290 32x32',
    )
  })

  it('sets the name in place of the text of the label, and keeps that text where there is no name', () => {
    expect(subjectText({ label: 'a.btn "Next"', name: 'Next month', box: BOX })).toBe(
      'a.btn "Next month" at 294,290 32x32',
    )
    expect(subjectText({ label: 'a.btn "Next "one""', name: '', box: BOX })).toBe('a.btn "Next "one"" at 294,290 32x32')
  })

  it('writes a name on one line and shortens a long one', () => {
    expect(subjectText({ label: 'a', name: '  Next\n   month ', box: BOX })).toBe('a "Next month" at 294,290 32x32')
    expect(subjectText({ label: 'a', name: 'x'.repeat(41), box: BOX })).toBe(
      `a "${'x'.repeat(40)}..." at 294,290 32x32`,
    )
  })

  it('leaves out what the element does not have, and rounds its box', () => {
    expect(subjectText({ label: 'button.close', name: ' ', box: undefined })).toBe('button.close')
    expect(subjectText({ label: 'i', name: '', box: rect(1.4, 2.6, 10.2, 12.6) })).toBe('i at 1,3 9x10')
  })
})

// A link holding a hidden name in a span of its own, beside a link of the same label.
const pager = (fields: Partial<LayoutNode> = {}): LayoutSnapshot =>
  snapshotOf([
    BODY,
    nodeOf({ index: 1, parent: 0, tag: 'a', label: 'a.btn', rects: [BOX], backgroundColor: TINT, ...fields }),
    nodeOf({ index: 2, parent: 1, tag: 'span', ownTexts: ['Next month'] }),
    nodeOf({ index: 3, parent: 0, tag: 'a', label: 'a.btn', rects: [rect(326, 290, 358, 322)], backgroundColor: TINT }),
  ])

const subjectOf = (snapshot: LayoutSnapshot): string => nodeSubject(snapshot, snapshot.nodes[1] ?? BODY)

describe('a measured element named beside its label', () => {
  it('reads its accessible label, the text it holds, or its title', () => {
    expect(subjectOf(pager())).toBe('a.btn "Next month" at 294,290 32x32')
    expect(subjectOf(pager({ ariaLabel: 'Later' }))).toBe('a.btn "Later" at 294,290 32x32')
    const untitled: LayoutSnapshot = pager({ title: 'Forward' })
    const nodes: readonly LayoutNode[] = untitled.nodes.map(
      (node: LayoutNode): LayoutNode => ({ ...node, ownTexts: [] }),
    )
    expect(subjectOf({ ...untitled, nodes })).toBe('a.btn "Forward" at 294,290 32x32')
  })

  it('stands beside a layout finding whose message keeps the label alone', () => {
    const findings: readonly BrowserFinding[] = judgeLayout(
      pager(),
      { location: '/calendar', state: 'resting', engine: 'chromium', viewport: undefined },
      { minimumGap: LAYOUT_MINIMUM_GAP },
    ).findings
    expect(findings).toEqual([
      {
        location: '/calendar',
        state: 'resting',
        engine: 'chromium',
        viewport: undefined,
        rule: 'attached',
        message: 'touching boxes (gap 0px): a.btn  <->  a.btn',
        elements: [1, 3],
        subjects: ['a.btn "Next month" at 294,290 32x32', 'a.btn at 326,290 32x32'],
      },
    ])
  })
})
