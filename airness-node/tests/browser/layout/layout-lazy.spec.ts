import { describe, expect, it } from 'vitest'
import { findLazyLargest } from '@/browser/layout/layout-lazy'
import type { LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { BODY, nodeOf, snapshotOf } from '../../helpers/layout-fixture.js'

const page = (lazyLargest: number): LayoutSnapshot => {
  const snapshot: LayoutSnapshot = snapshotOf([BODY, nodeOf({ index: 1, parent: 0, label: 'img.hero', tag: 'img' })])
  return { ...snapshot, design: { ...snapshot.design, lazyLargest } }
}

describe('findLazyLargest', () => {
  it('reports the lazily loaded picture that is the largest thing painted', () => {
    expect(findLazyLargest(page(1)).map((candidate: CandidateFinding): string => candidate.message)).toEqual([
      'the largest thing on the first screen is a picture loaded lazily, so it starts last; drop loading="lazy" ' +
        'and give it fetchpriority="high": img.hero',
    ])
  })

  it('passes a page whose largest paint is anything else', () => {
    expect(findLazyLargest(page(-1))).toEqual([])
  })
})
