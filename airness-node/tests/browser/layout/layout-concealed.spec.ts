import { describe, expect, it } from 'vitest'
import { findConcealedOverflow } from '@/browser/layout/layout-concealed'
import type { LayoutSnapshot } from '@/browser/layout/layout-snapshot'
import { type PageFinding, restingPageFindings } from '@/browser/scan/browser-rules'
import { BODY, snapshotOf } from '../../helpers/layout-fixture.js'

const page = (root: string, body: string): LayoutSnapshot => ({
  ...snapshotOf([{ ...BODY, overflowX: body }]),
  rootOverflowX: root,
})

describe('a page that conceals its sideways overflow', () => {
  it.each([
    ['clip', 'clip'],
    ['hidden', 'hidden'],
    ['hidden', 'clip'],
    ['clip', 'hidden'],
  ])('is reported when html is %s and body is %s', (root: string, body: string) => {
    expect(findConcealedOverflow(page(root, body))).toEqual([
      `html sets overflow-x: ${root} and body overflow-x: ${body}, which cuts off what runs past the side and hides ` +
        'it from every check; set it on one of them at most, and narrow what is too wide',
    ])
  })

  it.each([
    ['visible', 'clip'],
    ['visible', 'hidden'],
    ['clip', 'visible'],
    ['hidden', 'visible'],
    ['hidden', 'auto'],
    ['auto', 'hidden'],
    ['visible', 'visible'],
  ])('passes when html is %s and body is %s', (root: string, body: string) => {
    expect(findConcealedOverflow(page(root, body))).toEqual([])
  })

  it('is a finding of the resting scan about the whole page', () => {
    expect(restingPageFindings(page('clip', 'clip')).map((finding: PageFinding): string => finding.rule)).toEqual([
      'overflow-concealed',
    ])
  })
})
