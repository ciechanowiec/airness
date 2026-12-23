import { describe, expect, it } from 'vitest'
import type { ColorBytes } from '@/browser/layout/layout-facts'
import { type PageFinding, restingPageFindings } from '@/browser/scan/browser-rules'
import { BODY, snapshotOf } from '../../helpers/layout-fixture.js'

const NIGHT: ColorBytes = [16, 19, 26, 255]
const MOSS: ColorBytes = [94, 115, 87, 255]

const found = (ground: ColorBytes | undefined, colorScheme: string): readonly PageFinding[] =>
  restingPageFindings({
    ...snapshotOf([BODY]),
    design: { entries: [], links: [], ground, colorScheme, lazyLargest: -1 },
  })

describe('a page drawn on a dark colour', () => {
  it.each(['normal ', 'light ', ''])('is reported when it declares "%s"', (scheme: string) => {
    expect(found(NIGHT, scheme)).toEqual([
      {
        rule: 'scheme-undeclared',
        message:
          'the page is drawn on rgb(16, 19, 26) without color-scheme: dark, so scrollbars, lists and date fields stay ' +
          'light; set it on html',
      },
    ])
  })

  it.each(['dark ', 'light dark ', 'normal dark light'])('passes when it declares "%s"', (scheme: string) => {
    expect(found(NIGHT, scheme)).toEqual([])
  })

  it('is not one on a mid tone, a light colour or a picture', () => {
    expect(found(MOSS, 'normal')).toEqual([])
    expect(found([255, 255, 255, 255], 'normal')).toEqual([])
    expect(found(undefined, 'normal')).toEqual([])
  })
})
