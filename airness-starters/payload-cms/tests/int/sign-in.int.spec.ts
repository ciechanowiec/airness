// Signing in through the identity provider, and the session it opens, against the run's own Keycloak.
import { createHash } from 'node:crypto'
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import type { AddressInfo } from 'node:net'
import type { Payload, PayloadRequest } from 'payload'
import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'

import { type AccountClaims, renewAccount } from '@/auth/accounts'
import { findSession, SESSION_POLICY } from '@/auth/sessions'
import { endSessionOnLogout, keepSessionOnRefresh, sessionExpiryOnMe } from '@/hooks/session'
import type { AuditEvent, Session, User } from '@/payload-types'
import { createAccount, sessionIdentifierOf } from '../helpers/accounts'
import { callApi, cookieOf, FORBIDDEN, OK, ORIGIN, SEE_OTHER } from '../helpers/api'
import {
  answerOfProvider,
  createProviderUser,
  deliver,
  disableProviderUser,
  type MadeUser,
  type ProviderAnswer,
  type SignIn,
  signInThroughProvider,
  unverifyProviderEmail,
  withdrawRoles,
} from '../helpers/oidc'
import { payloadInstance } from '../helpers/payload'
import { demoUser, required } from '../helpers/realm-users'

const PURPOSE: string = 'sign-in'

const PAST_MS: number = 1000

const EVENT_LIMIT: number = 20

const UNREACHABLE_ISSUER: string = 'http://127.0.0.1:9/realms/unreachable'

interface Me {
  readonly user: User | null
  readonly exp?: number
}

const bodyOf = async (response: Response): Promise<Me> => (await response.json()) as Me

const meOf = async (cookie: string): Promise<Me> => {
  const response: Response = await callApi({ method: 'GET', path: '/users/me', cookie })
  return await bodyOf(response)
}

const accountOf = async (sub: string): Promise<User | undefined> => {
  const payload: Payload = await payloadInstance
  const found: { readonly docs: User[] } = await payload.find({
    collection: 'users',
    where: { sub: { equals: sub } },
    depth: 0,
    limit: 1,
  })
  return found.docs[0]
}

const accountByEmail = async (email: string): Promise<User | undefined> => {
  const payload: Payload = await payloadInstance
  const found: { readonly docs: User[] } = await payload.find({
    collection: 'users',
    where: { email: { equals: email } },
    depth: 0,
    limit: 1,
  })
  return found.docs[0]
}

const eventsNaming = async (text: string): Promise<AuditEvent[]> => {
  const payload: Payload = await payloadInstance
  const found: { readonly docs: AuditEvent[] } = await payload.find({
    collection: 'audit-events',
    where: { target: { contains: text } },
    sort: 'createdAt',
    depth: 0,
    limit: EVENT_LIMIT,
  })
  return found.docs
}

const storedSession = async (identifier: string): Promise<Session | undefined> =>
  await findSession(await payloadInstance, identifier)

// Move a session's limit into the past, as the passing of time would.
const lapse = async (identifier: string, field: 'accessExpiresAt' | 'expiresAt' | 'idleUntil'): Promise<void> => {
  const session: Session | undefined = await storedSession(identifier)
  const payload: Payload = await payloadInstance
  await payload.update({
    collection: 'sessions',
    id: session?.id ?? 0,
    data: { [field]: new Date(Date.now() - PAST_MS).toISOString() },
  })
}

const signedInSpecUser = async (roles: readonly string[]): Promise<{ user: MadeUser; signIn: SignIn }> => {
  const user: MadeUser = await createProviderUser(PURPOSE, roles)
  return { user, signIn: await signInThroughProvider(user) }
}

const locationOf = (response: Response): URL => new URL(response.headers.get('location') ?? '', ORIGIN)

const issuer: string | undefined = process.env['OIDC_ISSUER']

afterEach(() => {
  process.env['OIDC_ISSUER'] = issuer
  delete process.env['OIDC_LOGOUT_URL']
})

describe('signing in through the identity provider', () => {
  it('creates the account the provider describes, opens a session and records the sign-in', async () => {
    const { user, signIn } = await signedInSpecUser(['editor'])
    expect(signIn.response.status).toBe(SEE_OTHER)
    expect(locationOf(signIn.response).pathname).toBe('/admin')
    const account: User | undefined = await accountByEmail(user.email)
    expect(account).toEqual(expect.objectContaining({ email: user.email, name: `Spec ${PURPOSE}`, roles: ['editor'] }))
    const me: Me = await meOf(signIn.cookie)
    expect(me.user?.id).toBe(account?.id)
    const events: AuditEvent[] = await eventsNaming(user.email)
    expect(events.map(({ action, actor }) => ({ action, actor }))).toEqual([
      { action: 'account-created', actor: 'identity-provider' },
      { action: 'login', actor: user.email },
    ])
  })

  it('signs a demo administrator in with the role the realm grants', async () => {
    const signIn: SignIn = await signInThroughProvider(demoUser('admin'))
    const me: Me = await meOf(signIn.cookie)
    expect(me.user).toEqual(expect.objectContaining({ email: 'admin@example.test' }))
  })

  it('marks the session cookie HttpOnly and SameSite=Lax, and removes the transaction cookie', async () => {
    const { signIn } = await signedInSpecUser(['editor'])
    const cookies: string[] = signIn.response.headers.getSetCookie()
    expect(cookies).toEqual(
      expect.arrayContaining([
        expect.stringMatching(/^payload-session=[\w-]{43}; Path=\/; Max-Age=28800; HttpOnly; SameSite=Lax/u),
        expect.stringMatching(/^payload-oidc-transaction=; Path=\/api\/users\/oidc; Max-Age=0/u),
      ]),
    )
    expect(signIn.response.headers.get('cache-control')).toBe('no-store')
  })

  it('refuses a user the provider grants no admin-panel role, without creating an account', async () => {
    const { user, signIn } = await signedInSpecUser([])
    expect(locationOf(signIn.response).search).toBe('?error=sign-in')
    expect(signIn.identifier).toBe('')
    expect(await accountByEmail(user.email)).toBeUndefined()
    expect(await eventsNaming(user.email)).toEqual([
      expect.objectContaining({ action: 'login-failed', outcome: 'failure', actor: 'anonymous' }),
    ])
  })

  it('refuses a user whose email the provider did not verify, without creating an account', async () => {
    const user: MadeUser = await createProviderUser(PURPOSE, ['editor'], { emailVerified: false })
    const signIn: SignIn = await signInThroughProvider(user)
    expect(locationOf(signIn.response).search).toBe('?error=sign-in')
    expect(signIn.identifier).toBe('')
    expect(await accountByEmail(user.email)).toBeUndefined()
  })

  it('refuses an answer that arrives without the sealed attempt', async () => {
    const user: MadeUser = await createProviderUser(PURPOSE, ['editor'])
    const signIn: SignIn = await deliver({ ...(await answerOfProvider(user)), appCookies: new Map() })
    expect(locationOf(signIn.response).search).toBe('?error=sign-in')
    expect(await accountByEmail(user.email)).toBeUndefined()
  })

  it('refuses an answer whose state is not the one the attempt sent', async () => {
    const user: MadeUser = await createProviderUser(PURPOSE, ['editor'])
    const answer: ProviderAnswer = await answerOfProvider(user)
    answer.callback.searchParams.set('state', 'forged')
    const signIn: SignIn = await deliver(answer)
    expect(locationOf(signIn.response).search).toBe('?error=sign-in')
    expect(signIn.identifier).toBe('')
  })

  it('refuses a code redeemed a second time', async () => {
    const user: MadeUser = await createProviderUser(PURPOSE, ['editor'])
    const answer: ProviderAnswer = await answerOfProvider(user)
    const first: SignIn = await deliver(answer)
    const second: SignIn = await deliver(answer)
    expect(first.identifier).not.toBe('')
    expect(locationOf(second.response).search).toBe('?error=sign-in')
    expect(second.identifier).toBe('')
  })

  it('sends the browser back to the login page when the provider cannot be reached', async () => {
    process.env['OIDC_ISSUER'] = UNREACHABLE_ISSUER
    const response: Response = await callApi({ method: 'GET', path: '/users/oidc/login', origin: null })
    expect(response.status).toBe(SEE_OTHER)
    expect(locationOf(response).search).toBe('?error=sign-in')
  })
})

describe('native login', () => {
  it.each(['/users/login', '/users/first-register', '/users/forgot-password'])('is refused at %s', async (path) => {
    const response: Response = await callApi({
      method: 'POST',
      path,
      body: { email: 'someone@example.test', password: 'a-guessed-password' },
    })
    expect(response.status).toBe(FORBIDDEN)
  })
})

describe('a session', () => {
  it('refuses its cookie from another origin', async () => {
    const cookie: string = cookieOf(await sessionIdentifierOf(await createAccount('editor', PURPOSE)))
    const response: Response = await callApi({ method: 'GET', path: '/users/me', cookie, origin: 'https://evil.test' })
    const body: Me = await bodyOf(response)
    expect(body.user).toBeNull()
  })

  it('answers me with the time it ends, and refresh without a token or a cookie', async () => {
    const cookie: string = cookieOf(await sessionIdentifierOf(await createAccount('editor', PURPOSE)))
    const me: Me = await meOf(cookie)
    expect(me.exp).toBeGreaterThan(Date.now() / PAST_MS)
    const refresh: Response = await callApi({ method: 'POST', path: '/users/refresh-token', cookie })
    expect(refresh.status).toBe(OK)
    expect(refresh.headers.getSetCookie()).toEqual([])
    expect(await refresh.json()).not.toHaveProperty('refreshedToken')
  })

  it.each(['idleUntil', 'expiresAt'] as const)('ends once its %s limit passes', async (limit) => {
    const identifier: string = await sessionIdentifierOf(await createAccount('editor', PURPOSE))
    await lapse(identifier, limit)
    const response: Response = await callApi({ method: 'GET', path: '/users/me', cookie: cookieOf(identifier) })
    const body: Me = await bodyOf(response)
    expect(body.user).toBeNull()
    expect(response.headers.getSetCookie()).toEqual([expect.stringMatching(/^payload-session=; Path=\/; Max-Age=0/u)])
    expect(await storedSession(identifier)).toBeUndefined()
  })

  it('renews the provider tokens once the access token lapsed, and stays signed in', async () => {
    const { signIn } = await signedInSpecUser(['editor'])
    const before: Session | undefined = await storedSession(signIn.identifier)
    await lapse(signIn.identifier, 'accessExpiresAt')
    const me: Me = await meOf(signIn.cookie)
    expect(me.user).not.toBeNull()
    const after: Session | undefined = await storedSession(signIn.identifier)
    expect(Date.parse(after?.accessExpiresAt ?? '')).toBeGreaterThan(Date.now())
    expect(after?.refreshToken).not.toBe(before?.refreshToken)
  })

  it('ends within one access-token lifetime once the provider disables the user, and records it', async () => {
    const { user, signIn } = await signedInSpecUser(['editor'])
    await disableProviderUser(user.id)
    await lapse(signIn.identifier, 'accessExpiresAt')
    const me: Me = await meOf(signIn.cookie)
    expect(me.user).toBeNull()
    expect(await storedSession(signIn.identifier)).toBeUndefined()
    const events: AuditEvent[] = await eventsNaming(user.email)
    expect(events.at(-1)).toEqual(expect.objectContaining({ action: 'session-ended', actor: 'identity-provider' }))
  })

  it('ends once the provider withdraws the last admin-panel role, and the account follows', async () => {
    const { user, signIn } = await signedInSpecUser(['editor'])
    await withdrawRoles(user.id, ['editor'])
    await lapse(signIn.identifier, 'accessExpiresAt')
    const me: Me = await meOf(signIn.cookie)
    expect(me.user).toBeNull()
    const account: User | undefined = await accountByEmail(user.email)
    expect(account?.roles).toEqual(['user'])
  })

  it('ends once the renewed ID token carries an email the provider no longer verifies, and records it', async () => {
    const { user, signIn } = await signedInSpecUser(['editor'])
    await unverifyProviderEmail(user.id)
    await lapse(signIn.identifier, 'accessExpiresAt')
    const me: Me = await meOf(signIn.cookie)
    expect(me.user).toBeNull()
    expect(await storedSession(signIn.identifier)).toBeUndefined()
    const events: AuditEvent[] = await eventsNaming(user.email)
    expect(events.at(-1)).toEqual(expect.objectContaining({ action: 'session-ended', actor: 'identity-provider' }))
  })

  it('stays when the provider cannot be reached for a renewal, refusing the request alone', async () => {
    const { signIn } = await signedInSpecUser(['editor'])
    await lapse(signIn.identifier, 'accessExpiresAt')
    process.env['OIDC_ISSUER'] = UNREACHABLE_ISSUER
    const me: Me = await meOf(signIn.cookie)
    expect(me.user).toBeNull()
    expect(await storedSession(signIn.identifier)).toBeDefined()
  })

  it("ends at Payload's own logout, which the admin panel's inactivity timeout runs", async () => {
    const account: User = await createAccount('editor', PURPOSE)
    const identifier: string = await sessionIdentifierOf(account)
    const logout: Response = await callApi({ method: 'POST', path: '/users/logout', cookie: cookieOf(identifier) })
    expect(logout.status).toBe(OK)
    expect(await storedSession(identifier)).toBeUndefined()
    const events: AuditEvent[] = await eventsNaming(account.email)
    expect(events.at(-1)).toEqual(expect.objectContaining({ action: 'logout' }))
  })

  it('ends with its account', async () => {
    const account: User = await createAccount('editor', PURPOSE)
    const identifier: string = await sessionIdentifierOf(account)
    const admin: string = cookieOf(await sessionIdentifierOf(await createAccount('admin', PURPOSE)))
    await callApi({ method: 'DELETE', path: `/users/${String(account.id)}`, cookie: admin })
    expect(await storedSession(identifier)).toBeUndefined()
  })
})

describe('the session identifier', () => {
  it('is 256 random bits, stored only as their SHA-256 hash', async () => {
    const account: User = await createAccount('editor', PURPOSE)
    const first: string = await sessionIdentifierOf(account)
    const second: string = await sessionIdentifierOf(account)
    expect(first).toMatch(/^[\w-]{43}$/u)
    expect(second).not.toBe(first)
    const session: Session | undefined = await storedSession(first)
    expect(session?.identifierHash).toBe(createHash('sha256').update(first).digest('hex'))
  })
})

describe('the idle limit', () => {
  it('moves forward with a request once a minute has passed since it last moved', async () => {
    const identifier: string = await sessionIdentifierOf(await createAccount('editor', PURPOSE))
    const session: Session | undefined = await storedSession(identifier)
    const payload: Payload = await payloadInstance
    const earlier: string = new Date(Date.now() + SESSION_POLICY.idleMs / 2).toISOString()
    await payload.update({ collection: 'sessions', id: session?.id ?? 0, data: { idleUntil: earlier } })
    await meOf(cookieOf(identifier))
    const moved: Session | undefined = await storedSession(identifier)
    expect(Date.parse(moved?.idleUntil ?? '')).toBeGreaterThan(Date.parse(earlier))
  })
})

describe("the hooks of Payload's own auth operations", () => {
  it('leave a request that carries no session to Payload', async () => {
    const payload: Payload = await payloadInstance
    const account: User = await createAccount('editor', PURPOSE)
    const req: PayloadRequest = { headers: new Headers(), payload } as unknown as PayloadRequest
    const arguments_: Parameters<typeof sessionExpiryOnMe>[0]['args'] = { req } as unknown as Parameters<
      typeof sessionExpiryOnMe
    >[0]['args']
    expect(await sessionExpiryOnMe({ args: arguments_, user: account })).toBeUndefined()
    expect(await keepSessionOnRefresh({ args: arguments_, user: account })).toBeUndefined()
    await expect(endSessionOnLogout({ req } as never)).resolves.toBeUndefined()
  })
})

describe('the account a renewal finds', () => {
  it('stays as stored when the provider sent no new ID token', async () => {
    const account: User = await createAccount('editor', PURPOSE)
    expect(await renewAccount(await payloadInstance, account, undefined)).toEqual(account)
  })

  it('is none when the renewed ID token names someone else', async () => {
    const account: User = await createAccount('editor', PURPOSE)
    const claims: AccountClaims = {
      sub: 'someone-else',
      email: account.email,
      name: account.name,
      roles: account.roles,
    }
    expect(await renewAccount(await payloadInstance, account, claims)).toBeUndefined()
  })
})

describe('signing out', () => {
  it('ends the session, removes its cookie and goes on to sign out at the provider', async () => {
    const { user, signIn } = await signedInSpecUser(['editor'])
    const response: Response = await callApi({ method: 'POST', path: '/users/oidc/logout', cookie: signIn.cookie })
    expect(response.status).toBe(SEE_OTHER)
    const location: URL = locationOf(response)
    expect(location.pathname).toMatch(/\/protocol\/openid-connect\/logout$/u)
    expect(location.searchParams.get('post_logout_redirect_uri')).toBe(`${ORIGIN}/admin/login`)
    expect(location.searchParams.get('id_token_hint')).not.toBeNull()
    expect(response.headers.getSetCookie()).toEqual([expect.stringMatching(/^payload-session=; Path=\/; Max-Age=0/u)])
    const me: Me = await meOf(signIn.cookie)
    expect(me.user).toBeNull()
    const events: AuditEvent[] = await eventsNaming(user.email)
    expect(events.at(-1)).toEqual(expect.objectContaining({ action: 'logout', actor: user.email }))
  })

  it('goes straight to the login page without a session', async () => {
    const response: Response = await callApi({ method: 'POST', path: '/users/oidc/logout' })
    expect(locationOf(response).pathname).toBe('/admin/login')
  })

  it('ends the session here when the provider cannot be reached', async () => {
    const identifier: string = await sessionIdentifierOf(await createAccount('editor', PURPOSE))
    process.env['OIDC_ISSUER'] = UNREACHABLE_ISSUER
    const response: Response = await callApi({
      method: 'POST',
      path: '/users/oidc/logout',
      cookie: cookieOf(identifier),
    })
    expect(locationOf(response).pathname).toBe('/admin/login')
    expect(await storedSession(identifier)).toBeUndefined()
  })

  it('refuses a form on another origin', async () => {
    const identifier: string = await sessionIdentifierOf(await createAccount('editor', PURPOSE))
    const response: Response = await callApi({
      method: 'POST',
      path: '/users/oidc/logout',
      cookie: cookieOf(identifier),
      origin: 'https://evil.test',
    })
    expect(response.status).toBe(FORBIDDEN)
    expect(await storedSession(identifier)).toBeDefined()
  })
})

describe('the account a session belongs to', () => {
  it('is found by the subject the provider names, whatever its email', async () => {
    const { user } = await signedInSpecUser(['editor'])
    const account: User | undefined = await accountByEmail(user.email)
    expect(await accountOf(account?.sub ?? '')).toEqual(account)
  })
})

// A provider of its own on the loopback interface whose discovery document names no end-session endpoint, as Amazon
// Cognito's does not. It answers the discovery document alone, which is all a sign-out asks of it.
describe('signing out at a provider without an end-session endpoint', () => {
  // eslint-disable-next-line functional/no-let -- started in beforeAll, read by the tests
  let server: Server
  // eslint-disable-next-line functional/no-let -- the issuer the server answers as, known once it started
  let cognitoLike: string

  beforeAll(async () => {
    server = createServer((_request: IncomingMessage, response: ServerResponse) => {
      response.writeHead(OK, { 'Content-Type': 'application/json' })
      response.end(
        JSON.stringify({
          issuer: cognitoLike,
          authorization_endpoint: `${cognitoLike}/oauth2/authorize`,
          token_endpoint: `${cognitoLike}/oauth2/token`,
          jwks_uri: `${cognitoLike}/.well-known/jwks.json`,
          response_types_supported: ['code'],
          subject_types_supported: ['public'],
          id_token_signing_alg_values_supported: ['RS256'],
        }),
      )
    })
    await new Promise<void>((resolve) => {
      server.listen(0, '127.0.0.1', resolve)
    })
    cognitoLike = `http://127.0.0.1:${String((server.address() as AddressInfo).port)}/pool`
  })

  afterAll(() => {
    server.close()
  })

  const signOutOfSession = async (): Promise<{ identifier: string; response: Response }> => {
    const identifier: string = await sessionIdentifierOf(await createAccount('editor', PURPOSE))
    process.env['OIDC_ISSUER'] = cognitoLike
    const response: Response = await callApi({
      method: 'POST',
      path: '/users/oidc/logout',
      cookie: cookieOf(identifier),
    })
    return { identifier, response }
  }

  it('goes on to the logout URL with the client ID and the home page to return to', async () => {
    process.env['OIDC_LOGOUT_URL'] = 'https://sign-out.example.test/logout'
    const { identifier, response } = await signOutOfSession()
    expect(response.status).toBe(SEE_OTHER)
    const location: URL = locationOf(response)
    expect(`${location.origin}${location.pathname}`).toBe('https://sign-out.example.test/logout')
    expect(location.searchParams.get('client_id')).toBe(required('OIDC_CLIENT_ID'))
    expect(location.searchParams.get('logout_uri')).toBe(new URL('/', ORIGIN).href)
    expect(await storedSession(identifier)).toBeUndefined()
  })

  it('goes to the home page when no logout URL is set', async () => {
    const { identifier, response } = await signOutOfSession()
    expect(locationOf(response).href).toBe(new URL('/', ORIGIN).href)
    expect(await storedSession(identifier)).toBeUndefined()
  })
})
