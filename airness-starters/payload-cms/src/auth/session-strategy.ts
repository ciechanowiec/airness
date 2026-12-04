// The strategy that authenticates a request by the session a sign-in opened.
//
// Native login is off, and with it Payload's own JWT strategy, so this is the only way a request is signed in. It does
// what Payload's strategy did for its own token, and what a server-side session owes besides:
//
// - It refuses a cookie a request from another origin carries. Payload checks the origin only for its own token, and
//   SameSite=Lax still sends the cookie with a request from a sibling subdomain.
// - It ends a session past its absolute or idle limit, and renews the identity provider's tokens once their access
//   token lapsed. A refused renewal ends the session and is recorded, so a user disabled or signed out at the provider
//   loses access within one access-token lifetime. The renewal also brings the account's roles up to date, so a role
//   the provider withdraws is withdrawn here as fast. A provider that cannot be reached refuses the request but keeps
//   the session, so a short outage signs nobody out.
//
// The user lookup reads the account whole, as Payload's own strategy does: what the user may see of themselves is
// decided later, by the operation the request makes.
import * as oidc from 'openid-client'
import type { AuthStrategy, AuthStrategyFunction, AuthStrategyResult, Payload } from 'payload'

import { type AccountClaims, accountClaimsOf, canUsePanel, renewAccount } from '@/auth/accounts'
import { recordSignInEvent } from '@/auth/audit-trail'
import { cookieValue, expiredCookie, sessionCookieName } from '@/auth/cookies'
import { discoverProvider } from '@/auth/oidc-client'
import {
  endSession,
  findSession,
  idleLimitFrom,
  type SessionState,
  sessionStateAt,
  updateSession,
} from '@/auth/sessions'
import { accountTarget, IDENTITY_PROVIDER_ACTOR } from '@/lib/audit-event'
import { isDevelopment, loadServerEnvironment, type OidcEnvironment, type ServerEnvironment } from '@/lib/environment'
import type { Session, User } from '@/payload-types'

/** The strategy's name, which Payload records on the user it signs in. */
const SESSION_STRATEGY_NAME: string = 'oidc-session'

const ANONYMOUS: AuthStrategyResult = { user: null }

const MS_PER_SECOND: number = 1000

/** What keeping a session alive came to. */
type Kept = 'ended' | 'kept' | 'unavailable'

const isSameOrigin = (headers: Headers, environment: ServerEnvironment): boolean => {
  const origin: string | null = headers.get('origin')
  return origin === null || origin === new URL(environment.serverUrl).origin
}

const userIdOf = (session: Session): number => (typeof session.user === 'number' ? session.user : session.user.id)

const findAccount = async (payload: Payload, id: number): Promise<User | undefined> => {
  const found: { readonly docs: User[] } = await payload.find({
    collection: 'users',
    where: { id: { equals: id } },
    depth: 0,
    limit: 1,
  })
  return found.docs[0]
}

// The provider refuses a renewal with `invalid_grant` once the session it issued the tokens for has ended there.
const isRefusal = (error: unknown): boolean =>
  error instanceof oidc.ResponseBodyError && error.error === 'invalid_grant'

const endRefused = async (payload: Payload, session: Session, account: User | undefined): Promise<Kept> => {
  await endSession(payload, session.id)
  await recordSignInEvent(payload, {
    action: 'session-ended',
    outcome: 'success',
    actor: IDENTITY_PROVIDER_ACTOR,
    target: account === undefined ? String(userIdOf(session)) : accountTarget(account),
    detail: 'the identity provider refused to renew the session',
  })
  return 'ended'
}

type Tokens = oidc.TokenEndpointResponse & oidc.TokenEndpointResponseHelpers

const storeRenewal = async (payload: Payload, session: Session, tokens: Tokens, now: Date): Promise<void> => {
  await updateSession(payload, session.id, {
    accessExpiresAt: new Date(now.getTime() + (tokens.expiresIn() ?? 0) * MS_PER_SECOND).toISOString(),
    refreshToken: tokens.refresh_token ?? session.refreshToken,
    idToken: tokens.id_token ?? session.idToken,
    idleUntil: idleLimitFrom(now),
  })
}

/** What a renewal works on. */
interface Renewal {
  readonly payload: Payload
  readonly session: Session
  readonly account: User
  readonly settings: OidcEnvironment
  readonly now: Date
}

const renewWith = async ({ payload, session, account, settings, now }: Renewal): Promise<Kept> => {
  const tokens: Tokens = await oidc.refreshTokenGrant(await discoverProvider(settings), session.refreshToken)
  const idToken: oidc.IDToken | undefined = tokens.claims()
  const claims: AccountClaims | undefined = accountClaimsOf(idToken, settings.rolesClaim)
  // A renewed ID token that describes no account it may sign in, such as one whose email the provider no longer
  // verifies, ends the session rather than leave the stored account and its roles standing. A renewal that brings no
  // ID token at all keeps the account as it is stored.
  const endsTheSession: boolean = idToken !== undefined && claims === undefined
  if (endsTheSession) {
    return await endRefused(payload, session, account)
  }
  const current: User | undefined = await renewAccount(payload, account, claims)
  if (current === undefined || !canUsePanel(current.roles)) {
    return await endRefused(payload, session, current ?? account)
  }
  await storeRenewal(payload, session, tokens, now)
  return 'kept'
}

const renew = async (payload: Payload, session: Session, environment: ServerEnvironment, now: Date): Promise<Kept> => {
  const account: User | undefined = await findAccount(payload, userIdOf(session))
  if (account === undefined) {
    return await endRefused(payload, session, undefined)
  }
  try {
    return await renewWith({ payload, session, account, settings: environment.oidc, now })
  } catch (error: unknown) {
    if (isRefusal(error)) {
      return await endRefused(payload, session, account)
    }
    payload.logger.warn({ err: error }, 'The identity provider could not be reached to renew a session')
    return 'unavailable'
  }
}

const keep = async (payload: Payload, session: Session, environment: ServerEnvironment, now: Date): Promise<Kept> => {
  const state: SessionState = sessionStateAt(session, now)
  if (state === 'expired') {
    await endSession(payload, session.id)
    return 'ended'
  }
  if (state === 'renew') {
    return await renew(payload, session, environment, now)
  }
  if (state === 'touch') {
    await updateSession(payload, session.id, { idleUntil: idleLimitFrom(now) })
  }
  return 'kept'
}

// A cookie that names no live session is removed, where the request lets a strategy answer with headers.
const cleared = (canSetHeaders: boolean | undefined, name: string): AuthStrategyResult =>
  canSetHeaders === true
    ? {
        user: null,
        responseHeaders: new Headers({
          'Set-Cookie': expiredCookie(name, { secure: !isDevelopment(), path: '/' }),
        }),
      }
    : ANONYMOUS

/**
 * Authenticate a request by the session its cookie names.
 * @param arguments_ - what Payload hands a strategy: the request's headers, the Payload instance, and whether the strategy
 * may answer with headers of its own.
 * @returns the signed-in user, or none.
 */
const authenticateSession: AuthStrategyFunction = async (arguments_) => {
  const { canSetHeaders, headers, payload } = arguments_
  const environment: ServerEnvironment = loadServerEnvironment()
  const name: string = sessionCookieName(payload.config.cookiePrefix)
  const identifier: string | undefined = cookieValue(headers, name)
  if (identifier === undefined || !isSameOrigin(headers, environment)) {
    return ANONYMOUS
  }
  const session: Session | undefined = await findSession(payload, identifier)
  const kept: Kept = session === undefined ? 'ended' : await keep(payload, session, environment, new Date())
  if (session === undefined || kept === 'ended') {
    return cleared(canSetHeaders, name)
  }
  const account: User | undefined = kept === 'kept' ? await findAccount(payload, userIdOf(session)) : undefined
  return account === undefined
    ? ANONYMOUS
    : { user: { ...account, collection: 'users', _strategy: SESSION_STRATEGY_NAME } }
}

/** The strategy the Users collection signs requests in with. */
export const oidcSession: AuthStrategy = { name: SESSION_STRATEGY_NAME, authenticate: authenticateSession }
