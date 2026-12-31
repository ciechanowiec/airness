import path from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  authorizationProblems,
  distinctLocations,
  e2eOutputDirectory,
  endedSessionProblems,
  type GuardedAnswer,
  hasSignedInVisitor,
  hasUnprivilegedVisitor,
  isAtRouteCeiling,
  isOwnAnswer,
  locationsToRevisit,
  opensOnlyWithSession,
  SIGN_IN_SETUP,
  SIGNED_IN_TAG,
  sessionFile,
  sessionFileOf,
  sessionProblems,
  structureOf,
  UNPRIVILEGED_SETUP,
  type UnprivilegedMeans,
  unheldSessionProblems,
  unprivilegedProblems,
  unprivilegedSessionFile,
  unprivilegedSetupProblems,
  visitorDirectory,
  visitorOfTags,
} from '@/browser/sweep/sweep-visitors'

const MEMBER: string = path.join(path.sep, 'work', 'member')
interface Located {
  readonly location: string
  readonly structure?: string
}

const SWEEP: string = path.join(MEMBER, 'airness-sweep')

const HOME: string = structureOf('main h1 a')
const HOME_SIGNED_IN: string = structureOf('main h1 a form button[type=submit]')

describe('who the sweep visits as', () => {
  it('visits signed in only a member that holds the sign-in setup', () => {
    const setup: string = path.join(MEMBER, SIGN_IN_SETUP)
    expect(hasSignedInVisitor(MEMBER, (file: string): boolean => file === setup)).toBe(true)
    expect(hasSignedInVisitor(MEMBER, (): boolean => false)).toBe(false)
  })

  it('reads the visitor from the tags of the running test', () => {
    expect(visitorOfTags(['@airness-chromium', SIGNED_IN_TAG])).toBe('signed-in')
    expect(visitorOfTags(['@airness-chromium'])).toBe('anonymous')
  })

  it('keeps the anonymous visit in the sweep directory and the signed-in one beneath it', () => {
    expect(visitorDirectory(SWEEP, 'anonymous')).toBe(SWEEP)
    expect(visitorDirectory(SWEEP, 'signed-in')).toBe(path.join(SWEEP, 'signed-in'))
  })

  it('leaves the session inside the signed-in visit directory of the run output', () => {
    const output: string = e2eOutputDirectory(MEMBER)
    expect(output).toBe(path.join(MEMBER, 'node_modules', '.airness', 'e2e', 'test-results'))
    expect(sessionFile(output)).toBe(path.join(output, 'airness-sweep', 'signed-in', 'session.json'))
  })
})

describe('the pages the signed-in passes visit', () => {
  it('reads two renders with the same elements in the same order as one structure, whatever their text', () => {
    expect(structureOf('main h1 a')).toBe(HOME)
    expect(HOME_SIGNED_IN).not.toBe(HOME)
  })

  it('skips a page the anonymous visit judged in the same structure', () => {
    expect(
      locationsToRevisit([{ location: '/about', structure: HOME }], [{ location: '/about', structure: HOME }]),
    ).toEqual([])
  })

  it('visits a page whose structure signing in changed', () => {
    const signedIn: Located = { location: '/', structure: HOME_SIGNED_IN }
    expect(locationsToRevisit([signedIn], [{ location: '/', structure: HOME }])).toEqual([signedIn])
  })

  it('visits a page only the signed-in visitor reached', () => {
    const tasks: Located = { location: '/tasks', structure: HOME }
    expect(locationsToRevisit([tasks], [{ location: '/', structure: HOME }])).toEqual([tasks])
  })

  it('visits a page whose anonymous structure is unknown rather than assume it unchanged', () => {
    const signedIn: Located = { location: '/', structure: HOME }
    expect(locationsToRevisit([signedIn], [{ location: '/' }])).toEqual([signedIn])
  })

  it('keeps one location for the routes that all forward to it', () => {
    expect(distinctLocations([{ location: '/login' }, { location: '/' }, { location: '/login' }])).toEqual([
      { location: '/login' },
      { location: '/' },
    ])
  })
})

describe('the route ceiling', () => {
  it('counts a route both visits reached once', () => {
    expect(isAtRouteCeiling(new Set<string>(['/', '/a']), ['/', '/a'], 3)).toBe(false)
  })

  it('counts the routes of the earlier visit towards the ceiling', () => {
    expect(isAtRouteCeiling(new Set<string>(['/', '/tasks']), ['/', '/about'], 3)).toBe(true)
  })

  it('counts only its own routes for the anonymous visit', () => {
    expect(isAtRouteCeiling(new Set<string>(['/', '/a']), [], 3)).toBe(false)
    expect(isAtRouteCeiling(new Set<string>(['/', '/a', '/b']), [], 3)).toBe(true)
  })
})

describe('the signed-in session', () => {
  it('counts only a 2xx status as a route answering itself', () => {
    expect([199, 200, 204, 299, 300, 302, 401].map((status: number): boolean => isOwnAnswer(status))).toEqual([
      false,
      true,
      true,
      true,
      false,
      false,
      false,
    ])
  })

  it('proves the session with a route that opens with it and forwards or refuses without it', () => {
    expect(opensOnlyWithSession(200, 302)).toBe(true)
    expect(opensOnlyWithSession(200, 401)).toBe(true)
    expect(opensOnlyWithSession(200, 200)).toBe(false)
    expect(opensOnlyWithSession(302, 302)).toBe(false)
  })

  it('names the visit that ended the session', () => {
    expect(sessionProblems({ probe: '/account', endedAt: '/bye', revisited: 3 })).toEqual([
      expect.stringMatching(/^visiting \/bye ended the signed-in session/u),
    ])
  })

  it('names a seeded route that ended the session, which a GET must no more do than a linked one', () => {
    expect(
      sessionProblems({
        probe: '/account',
        endedAt: '/sign-out',
        revisited: 3,
        seeded: new Map([['/sign-out', undefined]]),
      }),
    ).toEqual([
      expect.stringMatching(
        /^visiting \/sign-out, requested from the route inventory, ended the signed-in session.*a link or the route inventory reaches must not change state/u,
      ),
    ])
  })

  it('fails a signed-in visit that found nothing signing in changed', () => {
    expect(sessionProblems({ probe: undefined, endedAt: undefined, revisited: 0 })).toEqual([
      expect.stringContaining(`check that ${SIGN_IN_SETUP} signs in before it calls saveSweepSession`),
    ])
  })

  it('accepts a visit that proved its session or found pages that signing in changed', () => {
    expect(sessionProblems({ probe: '/account', endedAt: undefined, revisited: 0 })).toEqual([])
    expect(sessionProblems({ probe: undefined, endedAt: undefined, revisited: 2 })).toEqual([])
  })

  it('reports a session that no longer opens the probe once the sweep finished', () => {
    expect(endedSessionProblems('/account', 200)).toEqual([])
    expect(endedSessionProblems('/account', 302)).toEqual([
      expect.stringContaining('no longer opened /account once the sweep finished'),
    ])
    expect(endedSessionProblems('/account', undefined)).toHaveLength(1)
  })

  it('reports an engine that opens the probe as a visitor without the session', () => {
    expect(unheldSessionProblems('webkit', '/account', '/account')).toEqual([])
    expect(unheldSessionProblems('webkit', '/account', '/login')).toEqual([
      expect.stringContaining('webkit does not hold the signed-in session: it was to open /account and shows /login'),
    ])
    expect(unheldSessionProblems('webkit', '/account', undefined)).toEqual([expect.stringContaining('shows no page')])
  })
})

// A page the signed-in visit opened, as a visitor without a session and the unprivileged account found it.
const answered = (route: string, anonymous: number | undefined, unprivileged: number | undefined): GuardedAnswer => ({
  route,
  anonymous,
  unprivileged,
})

const COOKIE_MEANS: UnprivilegedMeans = { hasSignedIn: true, hasSession: true, hasAuthorization: false, open: [] }
const NO_PAGE_TO_ASK: unknown = expect.stringContaining(`the sweep asks the pages ${SIGN_IN_SETUP} opens`)

describe('the unprivileged account', () => {
  it('asks again only for a member that holds the unprivileged sign-in setup', () => {
    const setup: string = path.join(MEMBER, UNPRIVILEGED_SETUP)
    const signIn: string = path.join(MEMBER, SIGN_IN_SETUP)
    expect(hasUnprivilegedVisitor(MEMBER, (file: string): boolean => file === setup)).toBe(true)
    expect(hasUnprivilegedVisitor(MEMBER, (file: string): boolean => file === signIn)).toBe(false)
  })

  it('leaves each session where the setup that signed it in saves it', () => {
    const output: string = e2eOutputDirectory(MEMBER)
    expect(unprivilegedSessionFile(output)).toBe(path.join(output, 'airness-sweep', 'unprivileged', 'session.json'))
    expect(sessionFileOf(SIGN_IN_SETUP, output)).toBe(sessionFile(output))
    expect(sessionFileOf(UNPRIVILEGED_SETUP, output)).toBe(unprivilegedSessionFile(output))
    expect(sessionFileOf('tests/e2e/orders.e2e.spec.ts', output)).toBeUndefined()
  })

  it('fails a guarded page that opens for the unprivileged account, by its address', () => {
    const problems: readonly string[] = unprivilegedProblems(
      [answered('/orders', 302, 200), answered('/users', 302, 403), answered('/account', 302, 200)],
      ['/account'],
    )
    expect(problems).toEqual([expect.stringMatching(/^\/orders opened to the unprivileged account /u)])
  })

  it('passes a public page, and a guarded one refused by any answer but its own', () => {
    const answers: readonly GuardedAnswer[] = [
      answered('/', 200, 200),
      answered('/users', 302, 403),
      answered('/orders/7', 302, 404),
    ]
    expect(unprivilegedProblems(answers, [])).toEqual([])
  })

  it('fails a named page that refused the account, and a named page the signed-in visit never opened', () => {
    const problems: readonly string[] = unprivilegedProblems(
      [answered('/users', 302, 403), answered('/account', 302, undefined), answered('/', 200, 200)],
      ['/account', '/', '/reports'],
    )
    expect(problems).toEqual([
      expect.stringMatching(/^unprivilegedRoutes names \/account, which refused the unprivileged account with no /u),
      expect.stringMatching(/^unprivilegedRoutes entry "\/" names no page /u),
      expect.stringMatching(/^unprivilegedRoutes entry "\/reports" names no page /u),
    ])
    const refused: readonly GuardedAnswer[] = [answered('/account', 302, 403), answered('/users', 401, 302)]
    expect(unprivilegedProblems(refused, ['/account'])).toEqual([
      expect.stringMatching(/^unprivilegedRoutes names \/account, which refused the unprivileged account with 403;/u),
    ])
  })

  it('distrusts a visit in which the account was answered as a visitor without a session everywhere', () => {
    const unchanged: readonly GuardedAnswer[] = [answered('/users', 302, 302), answered('/orders', 302, 302)]
    expect(unprivilegedProblems(unchanged, ['/orders'])).toEqual([
      expect.stringContaining(`check that ${UNPRIVILEGED_SETUP} signs in before it calls saveSweepSession`),
    ])
    expect(unprivilegedProblems([answered('/', 200, 200)], [])).toEqual([])
  })

  it('reports a setup that has no page to ask, or that saved no session', () => {
    expect(unprivilegedSetupProblems(COOKIE_MEANS)).toEqual([])
    expect(unprivilegedSetupProblems({ ...COOKIE_MEANS, hasSignedIn: false, hasSession: false })).toEqual([
      NO_PAGE_TO_ASK,
      `${UNPRIVILEGED_SETUP} finished without calling saveSweepSession`,
    ])
  })

  it('needs no page to ask for an account a header signs in, unless the member names pages every account opens', () => {
    const header: UnprivilegedMeans = { ...COOKIE_MEANS, hasSignedIn: false, hasAuthorization: true }
    expect(unprivilegedSetupProblems(header)).toEqual([])
    expect(unprivilegedSetupProblems({ ...header, open: ['/account'] })).toEqual([NO_PAGE_TO_ASK])
  })

  it('takes an Authorization header from the unprivileged setup alone', () => {
    expect(authorizationProblems(UNPRIVILEGED_SETUP, 'Bearer fixture')).toEqual([])
    expect(authorizationProblems(SIGN_IN_SETUP, undefined)).toEqual([])
    expect(authorizationProblems(SIGN_IN_SETUP, 'Bearer fixture')).toEqual([
      expect.stringContaining(`from ${UNPRIVILEGED_SETUP} alone, and ${SIGN_IN_SETUP} handed one over`),
    ])
  })
})
