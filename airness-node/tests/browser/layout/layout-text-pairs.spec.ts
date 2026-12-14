// Which pairs of texts the overlap rule finds, in which order, and at what cost on a page full of text.
import { describe, expect, it } from 'vitest'
import type { LayoutNode, LayoutRect } from '@/browser/layout/layout-snapshot.js'
import { findOverlappingText, type TextFinding } from '@/browser/layout/layout-text.js'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const LINE_HEIGHT: number = 20

const line = (index: number, label: string, rects: readonly LayoutRect[]): LayoutNode =>
  nodeOf({ index, parent: 0, tag: 'p', label, rects, textRects: rects })

const pairsOf = (nodes: readonly LayoutNode[]): readonly string[] =>
  findOverlappingText(snapshotOf(nodes)).map(
    (finding: TextFinding): string => `${finding.first.label} <-> ${finding.second.label}`,
  )

describe('the pairs of overlapping text the rule finds', () => {
  it('names each pair in document order, though a later element is set higher on the page', () => {
    // A caption at the bottom of the document is pinned over the top of the page, across both lines above it.
    const nodes: readonly LayoutNode[] = [
      BODY,
      line(1, 'p.lower', [rect(0, 100, 200, 120)]),
      line(2, 'p.upper', [rect(0, 0, 200, 20)]),
      line(3, 'p.caption', [rect(0, 5, 50, 115)]),
    ]
    expect(pairsOf(nodes)).toEqual(['p.lower <-> p.caption', 'p.upper <-> p.caption'])
  })

  it('finds text whose second line meets another, and none in a row of cells side by side', () => {
    const nodes: readonly LayoutNode[] = [
      BODY,
      line(1, 'p.wrapped', [rect(0, 0, 200, 20), rect(0, 20, 120, 40)]),
      line(2, 'span.badge', [rect(100, 30, 160, 50)]),
      line(3, 'td.first', [rect(0, 80, 100, 100)]),
      line(4, 'td.second', [rect(100, 80, 200, 100)]),
      line(5, 'td.third', [rect(200, 80, 300, 100)]),
    ]
    expect(pairsOf(nodes)).toEqual(['p.wrapped <-> span.badge'])
  })

  // Comparing every pair of twenty thousand lines takes two hundred million comparisons, over a minute; comparing
  // only the lines that share rows takes milliseconds.
  it('judges a page of thousands of lines by comparing only the texts that share rows', { timeout: 10_000 }, () => {
    const lines: number = 20_000
    const rows: readonly LayoutNode[] = Array.from(
      { length: lines },
      (_unused: unknown, row: number): LayoutNode =>
        line(row + 1, `td.row${String(row)}`, [rect(0, row * LINE_HEIGHT, 200, (row + 1) * LINE_HEIGHT)]),
    )
    const badge: LayoutNode = line(lines + 1, 'span.badge', [rect(150, 10, 190, 30)])
    expect(pairsOf([BODY, ...rows, badge])).toEqual(['td.row0 <-> span.badge', 'td.row1 <-> span.badge'])
  })
})
