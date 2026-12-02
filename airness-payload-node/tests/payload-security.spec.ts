import { describe, expect, it } from 'vitest'
import { INHERITED_ACCESS_REPORT_MARKER } from '@/payload-defaults.js'
import {
  findPayloadSecurityViolations,
  type PayloadSecurityReport,
  parsePayloadSecurityReport,
  payloadSecurityOf,
} from '@/payload-security.js'

const configWith = (auth: unknown, autoLogin: unknown = false): unknown => ({
  collections: [{ slug: 'users', auth }],
  admin: { autoLogin },
})
// Resolved as Payload resolves a collection that decides its cookie: Secure in production, `Lax` either way.
const secureCookies: Readonly<Record<string, unknown>> = { secure: true, sameSite: 'Lax' }
// Resolved as Payload resolves an auth collection that turns native login off and decides its cookie.
const validAuth: Readonly<Record<string, unknown>> = {
  disableLocalStrategy: true,
  cookies: secureCookies,
}
const findingsFor = (auth: unknown): readonly string[] =>
  findPayloadSecurityViolations(payloadSecurityOf(configWith(auth)))

describe('resolved native login', () => {
  it('accepts an auth collection that turns native login off', () => {
    expect(findingsFor(validAuth)).toEqual([])
  })
  // Payload resolves every value but the literal true as the local strategy left on, or, for the object form,
  // as its password and hash fields kept.
  it.each([undefined, false, 0, 'true', { enableFields: true }, { enableFields: true, optionalPassword: true }])(
    'rejects disableLocalStrategy %j as native login',
    (disableLocalStrategy) => {
      expect(findingsFor({ ...validAuth, disableLocalStrategy })).toEqual([
        expect.stringContaining('native login is banned'),
      ])
    },
  )
  it('names the collection that keeps native login', () => {
    expect(findingsFor({ cookies: secureCookies })).toEqual([expect.stringContaining('collection "users" keeps')])
  })
  it('leaves non-auth collections alone and fails malformed resolved collections', () => {
    expect(findingsFor(false)).toEqual([])
    expect(findingsFor(undefined)).toEqual([])
    expect(() => payloadSecurityOf({})).toThrow('collections')
    expect(() => payloadSecurityOf(configWith(true))).toThrow('resolved')
    expect(() => payloadSecurityOf({ collections: [{ auth: {} }] })).toThrow('slug')
  })
})

describe('production session cookies', () => {
  it('accepts a cookie Payload marks Secure, through secure or through SameSite=None', () => {
    expect(findingsFor({ ...validAuth, cookies: { secure: true, sameSite: 'Strict' } })).toEqual([])
    expect(findingsFor({ ...validAuth, cookies: { secure: false, sameSite: 'None' } })).toEqual([])
  })
  it.each([
    { secure: false, sameSite: 'Lax' },
    { sameSite: 'Lax' },
    { secure: 'true', sameSite: 'Lax' },
    { secure: 1, sameSite: true },
    {},
  ])('rejects the resolved cookie %j, whatever the strategy', (cookies) => {
    expect(findingsFor({ ...validAuth, cookies })).toEqual([expect.stringContaining('auth.cookies.secure')])
    expect(findingsFor({ ...validAuth, cookies })).toEqual([expect.stringContaining('session cookie')])
  })
  it('rejects a collection Payload resolved no cookie settings for', () => {
    const { cookies: _decided, ...undecided } = validAuth
    expect(findingsFor(undecided)).toEqual([expect.stringContaining('auth.cookies.secure to null')])
  })
})

describe('production auto-login', () => {
  it.each([{}, { prefillOnly: true }, { email: 'person@example.invalid', password: 'fixture' }, true, null])(
    'rejects enabled or malformed setting %j without returning its credentials',
    (autoLogin) => {
      const report: PayloadSecurityReport = payloadSecurityOf(configWith(validAuth, autoLogin))
      expect(findPayloadSecurityViolations(report)).toEqual([expect.stringContaining('admin.autoLogin')])
      expect(JSON.stringify(report)).not.toContain('person@example.invalid')
      expect(JSON.stringify(report)).not.toContain('fixture')
    },
  )
  it('accepts absent admin configuration', () => {
    expect(findPayloadSecurityViolations(payloadSecurityOf({ collections: [] }))).toEqual([])
  })
})

describe('security probe evidence', () => {
  it('round-trips the observed values alongside unrelated report fields', () => {
    const report: PayloadSecurityReport = payloadSecurityOf(configWith(validAuth))
    expect(parsePayloadSecurityReport(`${INHERITED_ACCESS_REPORT_MARKER}${JSON.stringify(report)}`)).toEqual(report)
  })
  it.each([
    {},
    { authentication: [] },
    { authentication: [], autoLogin: true },
    { authentication: [{ slug: 'users', local: true }], autoLogin: 'disabled' },
    {
      authentication: [{ slug: 'users', local: 'false', cookieSecure: true, cookieSameSite: 'Lax' }],
      autoLogin: 'disabled',
    },
    { authentication: [{ slug: 'users', local: false, cookieSecure: true }], autoLogin: 'disabled' },
    { authentication: [null], autoLogin: 'disabled' },
  ])('rejects incomplete evidence %j', (report) => {
    expect(parsePayloadSecurityReport(`${INHERITED_ACCESS_REPORT_MARKER}${JSON.stringify(report)}`)).toBeUndefined()
  })
  it('retains invalid auto-login state for a policy finding', () => {
    const report: PayloadSecurityReport = payloadSecurityOf(configWith(validAuth, true))
    expect(parsePayloadSecurityReport(`${INHERITED_ACCESS_REPORT_MARKER}${JSON.stringify(report)}`)).toEqual(report)
  })
})
