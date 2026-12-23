import { describe, expect, it } from 'vitest'
import { findDeadLinks } from '@/browser/layout/layout-links'
import type { LayoutNode, LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import type { CandidateFinding } from '@/browser/scan/browser-exemptions'
import { BODY, nodeOf, rect, snapshotOf } from '../../helpers/layout-fixture.js'

const page = (address: string, isMissing: boolean = false, fields: Partial<LayoutNode> = {}): LayoutSnapshot => ({
  ...snapshotOf([
    BODY,
    nodeOf({ index: 1, parent: 0, label: 'a "More"', tag: 'a', rects: [rect(10, 10, 80, 30)], ...fields }),
  ]),
  design: {
    entries: [],
    links: [{ node: 1, address, isMissing }],
    ground: undefined,
    colorScheme: 'normal',
    lazyLargest: -1,
  },
})

const shown = (snapshot: LayoutSnapshot): readonly string[] =>
  findDeadLinks(snapshot).map((candidate: CandidateFinding): string => candidate.message)

describe('findDeadLinks', () => {
  it.each(['', '#', 'javascript:void(0)', 'JavaScript:open()'])(
    'reports a link that opens nothing: "%s"',
    (address) => {
      expect(shown(page(address))).toEqual([
        `the link leads nowhere (href="${address}"); make it a button, or give it an address, such as #top: a "More"`,
      ])
    },
  )

  it('reports a link to a section the page does not hold', () => {
    expect(shown(page('#undefined', true))).toEqual([
      'the link leads to #undefined, which names nothing on the page; name the id of the section it means: a "More"',
    ])
  })

  it.each(['#top', '#fixtures', '#/orders', '/clubs', 'mailto:club@example.com'])('leaves %s alone', (address) => {
    expect(shown(page(address))).toEqual([])
  })

  it('does not judge a link nobody sees', () => {
    expect(shown(page('#', false, { visibility: 'hidden' }))).toEqual([])
    expect(findDeadLinks({ ...page('#'), nodes: [BODY] })).toEqual([])
  })
})
