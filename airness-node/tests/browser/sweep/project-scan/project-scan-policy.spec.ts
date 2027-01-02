import { describe, expect, it } from 'vitest'
import type { DeclaredRoute } from '@/browser/routes/route-map'
import { type BrowserFinding, findingAt } from '@/browser/scan/browser-findings'
import {
  answeredFor,
  isSweptType,
  type PageTypeScan,
  pageTypeLines,
  pageTypeOf,
  shownTypeOf,
} from '@/browser/sweep/project-scan/project-scan-policy'

const declared: readonly DeclaredRoute[] = [
  { file: 'src/app/page.tsx', route: '/', isDynamic: false },
  { file: 'src/app/items/[slug]/page.tsx', route: '/items/[slug]', isDynamic: true },
  { file: 'src/app/items/new/page.tsx', route: '/items/new', isDynamic: false },
]

describe('page types', () => {
  it.each([
    ['/items/one', '/items/[slug]'],
    ['/items/new', '/items/new'],
    ['/orders/17/edit', '/orders/*/edit'],
    ['/orders/17/', '/orders/*'],
  ])('gives %s the type %s', (path: string, type: string) => {
    expect(pageTypeOf(declared, path)).toBe(type)
  })

  it('takes a type for swept once the passes visited one page of it', () => {
    expect(isSweptType(declared, ['/', '/items/two'], '/items/one')).toBe(true)
  })

  it('leaves a type to the project scan while only other types were visited', () => {
    expect(isSweptType(declared, ['/', '/items/new'], '/items/one')).toBe(false)
  })

  it('tells types apart by their addresses where no inventory declares them', () => {
    expect(isSweptType([], ['/orders/3'], '/orders/17')).toBe(true)
    expect(isSweptType([], ['/orders/3'], '/orders/17/edit')).toBe(false)
  })
})

describe('coverage of the page types project scans reached', () => {
  const full: PageTypeScan = { type: '/items/[slug]', shown: '/items/[slug]' }
  const atRest: PageTypeScan = { type: '/items/[slug]', shown: '/items/[slug]', unopened: 'answered 404' }

  it('names the type every pass judged', () => {
    expect(pageTypeLines([full])).toEqual(['  project scan: /items/[slug] by every pass'])
  })

  it('says that a page its address does not open again was judged at rest alone', () => {
    expect(pageTypeLines([atRest])).toEqual([
      '  project scan: /items/[slug] at rest alone, because its page answered 404 when it was opened again',
    ])
  })

  it('names each type once, by every pass where one scan had them', () => {
    expect(pageTypeLines([atRest, full, { type: '/alpha', shown: '/alpha' }])).toEqual([
      '  project scan: /alpha by every pass',
      '  project scan: /items/[slug] by every pass',
    ])
  })

  it('prints the type as its record shows it', () => {
    expect(pageTypeLines([{ type: '/invite/secret', shown: '/invite/*' }])).toEqual([
      '  project scan: /invite/* by every pass',
    ])
  })
})

describe('page types as the run prints them', () => {
  it.each(['aB3xY9qR', 'abcDEFgh', 'plain', '17'])(
    'leaves out the segment %s, which may be a token',
    (token: string) => {
      expect(shownTypeOf([], ['/', '/invite/new', '/orders/3/edit'], `/invite/${token}/edit`)).toBe('/invite/*/edit')
    },
  )

  it('leaves out every segment the sweep met nowhere', () => {
    expect(shownTypeOf([], ['/'], '/invite/abcDEFgh')).toBe('/*/*')
  })

  it('leaves out a number even where the sweep visited the same one', () => {
    expect(shownTypeOf([], ['/orders/3'], '/orders/3/')).toBe('/orders/*')
  })

  it('prints a declared type as it is declared', () => {
    expect(shownTypeOf(declared, [], '/items/abcDEFgh')).toBe('/items/[slug]')
  })
})

describe('findings of a page whose request was held back', () => {
  const place: Pick<BrowserFinding, 'engine' | 'location' | 'state' | 'viewport'> = {
    location: '/items/one',
    state: 'touch',
    engine: 'chromium',
    viewport: undefined,
  }
  const error: BrowserFinding = findingAt(place, 'page-error', 'uncaught TypeError: Failed to fetch')
  const ignored: BrowserFinding = findingAt(place, 'tap-ignored', 'a button ignores a tap')

  it('leaves out what the missing answer explains', () => {
    const busy: BrowserFinding = findingAt(place, 'page-not-stable', 'a visible aria-busy="true" region never cleared')
    const closed: BrowserFinding = findingAt(place, 'disclosure-keyboard', 'activation did not open the disclosure')
    expect(answeredFor([error, busy, closed, ignored], true)).toEqual([ignored])
  })

  it('keeps every finding where nothing was held back', () => {
    expect(answeredFor([error, ignored], false)).toEqual([error, ignored])
  })
})
