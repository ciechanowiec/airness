import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import type { AddressInfo } from 'node:net'
import type { IDToken } from 'openid-client'
import * as oidc from 'openid-client'
import type { RequestContext } from 'payload'
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import { systemOrAdminsFieldLevel, systemOrAdminsOrSelf } from '@/access'
import { isSystemRequest, systemContext, systemOnly, systemOnlyField } from '@/access/system'
import { accountClaimsOf, canUsePanel } from '@/auth/accounts'
import { cookieValue, expiredCookie, serializeCookie, sessionCookieName } from '@/auth/cookies'

import { callbackUrl, discoverProvider } from '@/auth/oidc-client'
import { idleLimitFrom, SESSION_POLICY, type SessionLimits, sessionEnd, sessionStateAt } from '@/auth/sessions'
import { openTransaction, type SignInTransaction, sealTransaction, TRANSACTION_LIFETIME_MS } from '@/auth/transaction'
import { loadServerEnvironment, type OidcEnvironment } from '@/lib/environment'
import { buildUser } from '../helpers/access'

const KEY: string = 'the-payload-key'
const OK_STATUS: number = 200
const NOW: number = Date.parse('2026-12-01T12:00:00.000Z')
const ATTEMPT: SignInTransaction = { state: 'a-state', nonce: 'a-nonce', verifier: 'a-verifier' }

describe('the sealed sign-in attempt', () => {
  it('opens to the values it was sealed with', () => {
    expect(openTransaction(sealTransaction(ATTEMPT, KEY, NOW), KEY, NOW)).toEqual(ATTEMPT)
  })

  it('lapses after its lifetime', () => {
    const sealed: string = sealTransaction(ATTEMPT, KEY, NOW)
    expect(openTransaction(sealed, KEY, NOW + TRANSACTION_LIFETIME_MS)).toBeUndefined()
  })

  it('does not open under another key', () => {
    expect(openTransaction(sealTransaction(ATTEMPT, KEY, NOW), 'another-key', NOW)).toBeUndefined()
  })

  it('does not open once a single byte changed', () => {
    const bytes: Buffer = Buffer.from(sealTransaction(ATTEMPT, KEY, NOW), 'base64url')
    bytes.writeUInt8(bytes.readUInt8(bytes.length - 1) ^ 1, bytes.length - 1)
    expect(openTransaction(bytes.toString('base64url'), KEY, NOW)).toBeUndefined()
  })

  it.each(['', 'short', Buffer.alloc(40).toString('base64url')])('does not open %j', (sealed: string) => {
    expect(openTransaction(sealed, KEY, NOW)).toBeUndefined()
  })

  it('differs at every sealing, so no two attempts share a cookie', () => {
    expect(sealTransaction(ATTEMPT, KEY, NOW)).not.toBe(sealTransaction(ATTEMPT, KEY, NOW))
  })
})

const limitsAt = (offsets: {
  readonly absolute: number
  readonly idle: number
  readonly access: number
}): SessionLimits => ({
  expiresAt: new Date(NOW + offsets.absolute).toISOString(),
  idleUntil: new Date(NOW + offsets.idle).toISOString(),
  accessExpiresAt: new Date(NOW + offsets.access).toISOString(),
})

const MINUTE: number = 60_000

describe('what a request does with its session', () => {
  it.each([
    { name: 'past the absolute limit', offsets: { absolute: 0, idle: MINUTE, access: MINUTE }, state: 'expired' },
    { name: 'past the idle limit', offsets: { absolute: MINUTE, idle: -1, access: MINUTE }, state: 'expired' },
    { name: 'once the access token lapsed', offsets: { absolute: MINUTE, idle: MINUTE, access: 0 }, state: 'renew' },
    {
      name: 'once the idle limit is due to move',
      offsets: { absolute: SESSION_POLICY.absoluteMs, idle: SESSION_POLICY.idleMs - 2 * MINUTE, access: MINUTE },
      state: 'touch',
    },
    {
      name: 'just after it moved',
      offsets: { absolute: SESSION_POLICY.absoluteMs, idle: SESSION_POLICY.idleMs, access: MINUTE },
      state: 'current',
    },
  ])('is $state $name', ({ offsets, state }) => {
    expect(sessionStateAt(limitsAt(offsets), new Date(NOW))).toBe(state)
  })

  it('ends at the earlier of its absolute and idle limits', () => {
    const limits: SessionLimits = limitsAt({ absolute: 2 * MINUTE, idle: MINUTE, access: MINUTE })
    expect(sessionEnd(limits).getTime()).toBe(NOW + MINUTE)
    expect(idleLimitFrom(new Date(NOW))).toBe(new Date(NOW + SESSION_POLICY.idleMs).toISOString())
  })
})

const token = (claims: Record<string, unknown>): IDToken => ({
  iss: 'https://id.example.test',
  sub: 'person-1',
  aud: 'admin-panel',
  exp: 1,
  iat: 0,
  ...claims,
})

// A token of an address the provider verified, which every account is made from.
const verified = (claims: Record<string, unknown>): IDToken => token({ email_verified: true, ...claims })

const ROLES_CLAIM: string = 'roles'

describe('the account an ID token describes', () => {
  it('keeps the subject, the email, the name and the known roles', () => {
    expect(
      accountClaimsOf(
        verified({ email: ' a@example.test ', name: 'A Person', roles: ['editor', 'owner', 1] }),
        ROLES_CLAIM,
      ),
    ).toEqual({
      sub: 'person-1',
      email: 'a@example.test',
      name: 'A Person',
      roles: ['editor'],
    })
  })

  it('falls back to the username, then the email, for the name, and to no roles', () => {
    expect(
      accountClaimsOf(verified({ email: 'a@example.test', preferred_username: 'person' }), ROLES_CLAIM)?.name,
    ).toBe('person')
    expect(accountClaimsOf(verified({ email: 'a@example.test' }), ROLES_CLAIM)).toEqual(
      expect.objectContaining({ name: 'a@example.test', roles: [] }),
    )
  })

  it('is no account without an email, or without a token', () => {
    expect(accountClaimsOf(verified({ name: 'A Person' }), ROLES_CLAIM)).toBeUndefined()
    expect(accountClaimsOf(undefined, ROLES_CLAIM)).toBeUndefined()
  })

  // Anybody can type an address into a provider that lets people register, so only the boolean true admits one.
  it.each([
    { name: 'false', claims: { email_verified: false } },
    { name: 'absent', claims: {} },
    { name: 'the string true', claims: { email_verified: 'true' } },
    { name: 'the number one', claims: { email_verified: 1 } },
  ])('is no account when the provider says the email is verified as $name', ({ claims }) => {
    expect(
      accountClaimsOf(token({ email: 'a@example.test', roles: ['admin'], ...claims }), ROLES_CLAIM),
    ).toBeUndefined()
  })

  it.each([
    { name: 'a list', value: ['editor', 'admin'], roles: ['admin', 'editor'] },
    { name: 'a single value', value: 'editor', roles: ['editor'] },
    { name: 'a single unknown value', value: 'owner', roles: [] },
  ])('reads the roles from the claim the environment names, holding $name', ({ value, roles }) => {
    expect(accountClaimsOf(verified({ email: 'a@example.test', roles: value }), ROLES_CLAIM)?.roles).toEqual(roles)
  })

  it.each([
    { name: 'a list', value: ['admin'] },
    { name: 'a single value', value: 'admin' },
  ])('reads the roles from a claim whose name holds a colon, as cognito:groups, holding $name', ({ value }) => {
    const claims: IDToken = verified({ email: 'a@example.test', roles: ['editor'], 'cognito:groups': value })
    expect(accountClaimsOf(claims, 'cognito:groups')?.roles).toEqual(['admin'])
  })

  it('admits admins and editors to the admin panel, and nobody else', () => {
    expect([canUsePanel(['admin']), canUsePanel(['user', 'editor']), canUsePanel(['user']), canUsePanel([])]).toEqual([
      true,
      true,
      false,
      false,
    ])
  })
})

describe('the sign-in cookies', () => {
  it('are HttpOnly and SameSite=Lax, and Secure where asked', () => {
    expect(serializeCookie('n', 'v', { secure: true, path: '/', maxAgeSeconds: 60 })).toBe(
      'n=v; Path=/; Max-Age=60; HttpOnly; SameSite=Lax; Secure',
    )
    expect(expiredCookie('n', { secure: false, path: '/x' })).toBe('n=; Path=/x; Max-Age=0; HttpOnly; SameSite=Lax')
  })

  it('are read by name, an empty one as none', () => {
    const headers: Headers = new Headers({ cookie: `${sessionCookieName('payload')}=abc; other=; third=3` })
    expect(cookieValue(headers, 'payload-session')).toBe('abc')
    expect(cookieValue(headers, 'other')).toBeUndefined()
    expect(cookieValue(new Headers(), 'payload-session')).toBeUndefined()
  })
})

type AccessArgument = Parameters<typeof systemOnly>[0]

const argumentWith = (
  context: RequestContext | undefined,
  roles: ('admin' | 'editor' | 'user')[] | null,
): AccessArgument => ({ req: { context, user: roles === null ? null : buildUser(roles) } }) as unknown as AccessArgument

describe('the writes only the server makes', () => {
  it('admit a call that carries the system context, and nothing else', () => {
    expect(isSystemRequest(systemContext())).toBe(true)
    expect(isSystemRequest(undefined)).toBe(false)
    expect(isSystemRequest(structuredClone(systemContext()))).toBe(false)
    expect(systemOnly(argumentWith(systemContext(), null))).toBe(true)
    expect(systemOnly(argumentWith({}, ['admin']))).toBe(false)
    expect(systemOnlyField(argumentWith(systemContext(), null) as never)).toBe(true)
  })

  it('give the context afresh on every call, so a hook writing to one leaves the next alone', () => {
    expect(systemContext()).not.toBe(systemContext())
  })

  it('combine with the account rules an admin and the account itself answer to', () => {
    expect(systemOrAdminsOrSelf(argumentWith(systemContext(), null))).toBe(true)
    expect(systemOrAdminsOrSelf(argumentWith({}, null))).toBe(false)
    expect(systemOrAdminsFieldLevel(argumentWith(systemContext(), null) as never)).toBe(true)
    expect(systemOrAdminsFieldLevel(argumentWith({}, ['editor']) as never)).toBe(false)
    expect(systemOrAdminsFieldLevel(argumentWith({}, ['admin']) as never)).toBe(true)
  })
})

// A scheme no deployment's provider answers over, which a production server refuses.
const PLAIN_HTTP: string = 'http'

const PUBLIC_ISSUER: string = 'https://id.example.test/realms/site'

const BAD_REQUEST: number = 400

const settings = (issuer: string, internalOrigin: string | undefined): OidcEnvironment => ({
  issuer,
  clientId: 'admin-panel',
  clientSecret: 'client-key',
  internalOrigin,
  rolesClaim: 'roles',
  logoutUrl: undefined,
})

describe('reaching the identity provider', () => {
  // A server of its own on the loopback interface, standing for the provider at its internal address: it answers the
  // discovery document of the public issuer, and refuses every token request as a provider refuses a stale one.
  // eslint-disable-next-line functional/no-let -- started in beforeAll, read by the tests
  let server: Server
  // eslint-disable-next-line functional/no-let -- the origin the server listens on, known once it started
  let internal: string

  beforeAll(async () => {
    server = createServer((request: IncomingMessage, response: ServerResponse) => {
      if (request.method === 'POST') {
        response.writeHead(BAD_REQUEST, { 'Content-Type': 'application/json' })
        response.end(JSON.stringify({ error: 'invalid_grant' }))
        return
      }
      response.writeHead(OK_STATUS, { 'Content-Type': 'application/json' })
      response.end(
        JSON.stringify({
          issuer: PUBLIC_ISSUER,
          authorization_endpoint: `${PUBLIC_ISSUER}/protocol/openid-connect/auth`,
          token_endpoint: `${PUBLIC_ISSUER}/protocol/openid-connect/token`,
          jwks_uri: `${PUBLIC_ISSUER}/protocol/openid-connect/certs`,
          response_types_supported: ['code'],
          subject_types_supported: ['public'],
          id_token_signing_alg_values_supported: ['RS256'],
        }),
      )
    })
    await new Promise<void>((resolve) => {
      server.listen(0, '127.0.0.1', resolve)
    })
    internal = `${PLAIN_HTTP}://127.0.0.1:${String((server.address() as AddressInfo).port)}`
  })

  afterAll(() => {
    server.close()
  })

  it('asks the internal origin for what is addressed to the public issuer, and sends its token requests there', async () => {
    const config: oidc.Configuration = await discoverProvider(settings(PUBLIC_ISSUER, internal), true)
    expect(config.serverMetadata().issuer).toBe(PUBLIC_ISSUER)
    await expect(oidc.refreshTokenGrant(config, 'stale')).rejects.toThrow(oidc.ResponseBodyError)
  })

  // The document names another issuer, so asking ends in the library's issuer check, which shows it was asked.
  it('asks a plain-HTTP issuer on the loopback interface from a production server', async () => {
    await expect(discoverProvider(settings(`${internal}/realms/site`, undefined), true)).rejects.toThrow(/issuer/u)
  })

  it('refuses a plain-HTTP issuer elsewhere from a production server, before asking it anything', async () => {
    await expect(
      discoverProvider(settings(`${PLAIN_HTTP}://id.example.test/realms/site`, internal), true),
    ).rejects.toThrow('over HTTPS only')
  })

  it('asks a plain-HTTP issuer elsewhere outside production', async () => {
    await expect(
      discoverProvider(settings(`${PLAIN_HTTP}://id.example.test/realms/site`, internal), false),
    ).rejects.toThrow(/issuer/u)
  })

  it('is sent back to the callback below the public origin', () => {
    expect(callbackUrl(loadServerEnvironment()).pathname).toBe('/api/users/oidc/callback')
  })
})
