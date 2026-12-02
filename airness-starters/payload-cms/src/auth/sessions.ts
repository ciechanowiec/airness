// The sessions a sign-in opens, kept on the server.
//
// The browser holds only a random identifier of 256 bits in an HttpOnly cookie; the server stores its SHA-256 hash,
// so a copy of the database names no session a browser could present. A session ends at the first of three limits:
// eight hours after the sign-in, thirty minutes without a request, or the moment the identity provider refuses to
// renew its tokens, which it is asked to every five minutes, the lifetime of an access token. A user disabled or
// signed out at the provider therefore loses access here within five minutes.
//
// Every call states `overrideAccess: false` and carries the system context, because the sign-in endpoints call these
// functions and the sessions collection admits the application's own server code alone.
import { createHash, randomBytes } from 'node:crypto'
import type { Payload } from 'payload'

import { systemContext } from '@/access/system'
import type { Session } from '@/payload-types'

/** The limits a session ends at, in milliseconds. */
export const SESSION_POLICY: {
  /** From the sign-in, however active the session is. */
  readonly absoluteMs: number
  /** Without a request. */
  readonly idleMs: number
  /** The least time between two writes that move the idle limit, so not every request writes. */
  readonly touchIntervalMs: number
} = {
  absoluteMs: 28_800_000,
  idleMs: 1_800_000,
  touchIntervalMs: 60_000,
}

const IDENTIFIER_BYTES: number = 32

/**
 * A new session identifier, the value the cookie carries.
 * @returns 256 random bits, base64url.
 */
const newSessionIdentifier = (): string => randomBytes(IDENTIFIER_BYTES).toString('base64url')

/**
 * The form a session identifier is stored in.
 * @param identifier - the value the cookie carries.
 * @returns its SHA-256 hash, hex.
 */
const hashSessionIdentifier = (identifier: string): string => createHash('sha256').update(identifier).digest('hex')

/** The provider's tokens a session keeps to renew itself and to sign the browser out there. */
export interface ProviderTokens {
  readonly refreshToken: string
  readonly idToken: string
  /** When the access token the provider issued with them lapses, which is when the session is renewed. */
  readonly accessExpiresAt: Date
}

/** The part of a session its limits are read from. */
export type SessionLimits = Pick<Session, 'accessExpiresAt' | 'expiresAt' | 'idleUntil'>

/** What a request finds a session to be. */
export type SessionState = 'current' | 'expired' | 'renew' | 'touch'

/**
 * Decide what a request does with the session it carries.
 * @param session - the session's limits.
 * @param now - the time of the request.
 * @returns `expired` past the absolute or idle limit, `renew` once the provider's access token lapsed, `touch` when
 * the idle limit is due to move, `current` otherwise.
 */
export const sessionStateAt = (session: SessionLimits, now: Date): SessionState => {
  const at: number = now.getTime()
  if (at >= Date.parse(session.expiresAt) || at >= Date.parse(session.idleUntil)) {
    return 'expired'
  }
  if (at >= Date.parse(session.accessExpiresAt)) {
    return 'renew'
  }
  return Date.parse(session.idleUntil) - at <= SESSION_POLICY.idleMs - SESSION_POLICY.touchIntervalMs
    ? 'touch'
    : 'current'
}

/**
 * When a session ends unless a request keeps it, the expiry the admin panel counts down to.
 * @param session - the session's limits.
 * @returns the earlier of its absolute and idle limits.
 */
export const sessionEnd = (session: SessionLimits): Date =>
  new Date(Math.min(Date.parse(session.expiresAt), Date.parse(session.idleUntil)))

/**
 * The idle limit a request at the given time moves the session to.
 * @param now - the time of the request.
 * @returns the new idle limit, ISO 8601.
 */
export const idleLimitFrom = (now: Date): string => new Date(now.getTime() + SESSION_POLICY.idleMs).toISOString()

/**
 * Open a session for an account.
 * @param payload - the Payload instance.
 * @param userId - the account's id.
 * @param tokens - the provider's tokens.
 * @param now - the time of the sign-in.
 * @returns the identifier the session cookie carries.
 */
export const openSession = async (
  payload: Payload,
  userId: number,
  tokens: ProviderTokens,
  now: Date,
): Promise<string> => {
  const identifier: string = newSessionIdentifier()
  await payload.create({
    collection: 'sessions',
    data: {
      identifierHash: hashSessionIdentifier(identifier),
      user: userId,
      expiresAt: new Date(now.getTime() + SESSION_POLICY.absoluteMs).toISOString(),
      idleUntil: idleLimitFrom(now),
      accessExpiresAt: tokens.accessExpiresAt.toISOString(),
      refreshToken: tokens.refreshToken,
      idToken: tokens.idToken,
    },
    depth: 0,
    overrideAccess: false,
    context: systemContext(),
  })
  return identifier
}

/**
 * The session a cookie names.
 * @param payload - the Payload instance.
 * @param identifier - the value the cookie carries.
 * @param depth - 1 to read the account along with the session, 0 for its id alone.
 * @returns the session, or undefined when none is stored under it.
 */
export const findSession = async (
  payload: Payload,
  identifier: string,
  depth: 0 | 1 = 0,
): Promise<Session | undefined> => {
  const found: { readonly docs: Session[] } = await payload.find({
    collection: 'sessions',
    where: { identifierHash: { equals: hashSessionIdentifier(identifier) } },
    depth,
    limit: 1,
    overrideAccess: false,
    context: systemContext(),
  })
  return found.docs[0]
}

/**
 * Change a session.
 * @param payload - the Payload instance.
 * @param id - the session's id.
 * @param data - the fields to change.
 */
export const updateSession = async (
  payload: Payload,
  id: number,
  data: Partial<Pick<Session, 'accessExpiresAt' | 'idToken' | 'idleUntil' | 'refreshToken'>>,
): Promise<void> => {
  await payload.update({
    collection: 'sessions',
    id,
    data,
    depth: 0,
    overrideAccess: false,
    context: systemContext(),
  })
}

/**
 * End a session, so its cookie no longer authenticates.
 * @param payload - the Payload instance.
 * @param id - the session's id.
 */
export const endSession = async (payload: Payload, id: number): Promise<void> => {
  await payload.delete({
    collection: 'sessions',
    where: { id: { equals: id } },
    depth: 0,
    overrideAccess: false,
    context: systemContext(),
  })
}

/**
 * End every session of an account, as its deletion does.
 * @param payload - the Payload instance.
 * @param userId - the account's id.
 */
export const endSessionsOf = async (payload: Payload, userId: number): Promise<void> => {
  await payload.delete({
    collection: 'sessions',
    where: { user: { equals: userId } },
    depth: 0,
    overrideAccess: false,
    context: systemContext(),
  })
}
