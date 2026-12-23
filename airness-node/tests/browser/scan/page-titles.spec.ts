import { describe, expect, it } from 'vitest'
import type { BrowserFinding, FindingPlace } from '@/browser/scan/browser-findings'
import { repeatedTitles, type TitledPage } from '@/browser/scan/page-titles'

const placeOf = (location: string): FindingPlace => ({
  location,
  state: 'discovery',
  engine: 'chromium',
  viewport: undefined,
})

const pageAt = (route: string, fields: Partial<TitledPage> = {}): TitledPage => ({
  route,
  title: 'Order',
  language: 'en',
  text: route,
  ...fields,
})

const found = (pages: readonly TitledPage[], known: readonly string[] = []): readonly string[] =>
  repeatedTitles(pages, new Set<string>(known), placeOf).map(
    (finding: BrowserFinding): string => `${finding.location}: ${finding.message}`,
  )

describe('repeatedTitles', () => {
  it('reports each later page of a title two pages share', () => {
    expect(found([pageAt('/orders/12'), pageAt('/orders/13'), pageAt('/orders/14')])).toEqual([
      '/orders/13: shares the title "Order" with /orders/12; name in it what this page alone shows',
      '/orders/14: shares the title "Order" with /orders/12; name in it what this page alone shows',
    ])
  })

  it.each([
    ['pages with titles of their own', [pageAt('/a', { title: 'A' }), pageAt('/b', { title: 'B' })]],
    ['one page at two addresses', [pageAt('/', { text: 'news' }), pageAt('/news', { text: 'news' })]],
    ['two languages of one page', [pageAt('/en', { language: 'en' }), pageAt('/pl', { language: 'pl' })]],
    ['the parts of a numbered list', [pageAt('/news'), pageAt('/news/page/2'), pageAt('/news/page/3/')]],
    ['pages without a title, which axe reports', [pageAt('/a', { title: '' }), pageAt('/b', { title: '' })]],
  ])('passes %s', (_name: string, pages: readonly TitledPage[]) => {
    expect(found(pages)).toEqual([])
  })

  it('passes over two pages an earlier visit compared, and not a new page beside a known one', () => {
    const pages: readonly TitledPage[] = [pageAt('/a'), pageAt('/b')]
    expect(found(pages, ['/a', '/b'])).toEqual([])
    expect(found(pages, ['/a'])).toHaveLength(1)
  })
})
