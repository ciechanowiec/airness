import { describe, expect, it } from 'vitest'
import type { DeclaredRoute } from '@/browser/routes/route-map'
import {
  isPageRoute,
  type RevealedLink,
  revealedLinkProblems,
  revealedLinks,
} from '@/browser/sweep/interaction/revealed-links-policy'

const ORIGIN: string = 'http://localhost:3000'

const link = (path: string, opener: string = 'button "Menu"', location: string = '/'): RevealedLink => ({
  opener,
  location,
  address: `${ORIGIN}${path}`,
})

const routeOf = (address: string): string | undefined => {
  const { pathname }: URL = new URL(address)
  return pathname.startsWith('/admin') ? undefined : pathname
}

describe('links a disclosure reveals', () => {
  it('names each address the page linked to only once the disclosure was open', () => {
    expect(
      revealedLinks([`${ORIGIN}/about`], [`${ORIGIN}/about`, `${ORIGIN}/hidden`, `${ORIGIN}/hidden`], {
        opener: 'button "Menu"',
        location: '/',
      }),
    ).toEqual([link('/hidden')])
  })

  it('reports a page no discovery found, with the disclosure and the repair', () => {
    const [problem]: readonly string[] = revealedLinkProblems([link('/hidden')], routeOf, ['/', '/about'])
    expect(problem).toContain('button "Menu" on / links to /hidden only while it is open')
    expect(problem).toContain('keep the link in the HTML while it is closed')
    expect(problem).toContain('sitemap.xml')
  })

  it.each([
    ['discovery found it', '/hidden', ['/hidden']],
    ['discovery found it with a trailing slash', '/hidden', ['/hidden/']],
    ['the link carries a query', '/hidden?tab=two', ['/hidden']],
    ['the sweep skips it', '/admin/users', []],
    ['discovery found another record of its kind', '/orders/6', ['/orders/5']],
  ])('reports nothing where %s', (_case: string, path: string, visited: readonly string[]) => {
    expect(revealedLinkProblems([link(path)], routeOf, visited)).toEqual([])
  })

  it('reports a disclosure every page carries once', () => {
    const problems: readonly string[] = revealedLinkProblems(
      [link('/hidden'), link('/hidden', 'button "Menu"', '/about'), link('/hidden', 'button "Menu"', '/news')],
      routeOf,
      [],
    )
    expect(problems).toHaveLength(1)
    expect(problems[0]).toContain('on / and 2 more pages links to /hidden only')
  })

  it('reports each disclosure apart', () => {
    expect(revealedLinkProblems([link('/one'), link('/two', 'summary "More"')], routeOf, [])).toHaveLength(2)
  })

  it('names the first pages of a long list and counts the rest', () => {
    const many: readonly RevealedLink[] = Array.from({ length: 7 }, (_unused: unknown, index: number) =>
      link(`/items/${String(index)}`),
    )
    expect(revealedLinkProblems(many, routeOf, [])[0]).toContain('/items/3, /items/4 and 2 more only')
  })

  it('tells a page named by a word apart from another of its type', () => {
    expect(revealedLinkProblems([link('/notes/two')], routeOf, ['/notes/one'])).toHaveLength(1)
  })

  it('leaves out the links of a missing page, which may keep its made-up address', () => {
    expect(
      revealedLinks([], [`${ORIGIN}/de/missing`], { opener: 'button "Language"', location: 'not-found:/en/missing' }),
    ).toEqual([])
  })

  it('takes an address the inventory does not declare for no page', () => {
    const declared: readonly DeclaredRoute[] = [
      { file: 'src/app/notes/[slug]/page.tsx', route: '/notes/[slug]', isDynamic: true },
    ]
    expect(isPageRoute(declared, '/notes/two')).toBe(true)
    expect(isPageRoute(declared, '/reports/export')).toBe(false)
  })

  it('takes every address for a page where no inventory declares any', () => {
    expect(isPageRoute([], '/reports/export')).toBe(true)
  })
})
