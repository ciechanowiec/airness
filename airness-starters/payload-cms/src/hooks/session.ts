// The hooks that keep Payload's own auth operations in step with the session the strategy authenticates by.
//
// Payload's `me` and `refresh` operations read and reissue a `payload-token` of their own unless a hook answers for
// them, and with native login off that token is never written: `me` would decode a cookie that is not there, and
// `refresh` would set one no strategy accepts. These hooks answer both with the session's own expiry, which the admin
// panel counts down to before it offers to keep the session. Payload's own logout, which the panel's inactivity
// timeout runs, ends the session, and deleting an account ends every session of it.
import type {
  CollectionAfterLogoutHook,
  CollectionBeforeDeleteHook,
  CollectionMeHook,
  CollectionRefreshHook,
  PayloadRequest,
} from 'payload'

import { cookieValue, sessionCookieName } from '@/auth/cookies'
import { endSession, endSessionsOf, findSession, idleLimitFrom, sessionEnd, updateSession } from '@/auth/sessions'
import type { Session, User } from '@/payload-types'

const MS_PER_SECOND: number = 1000

const secondsOf = (moment: Date): number => Math.floor(moment.getTime() / MS_PER_SECOND)

const sessionOf = async (req: PayloadRequest): Promise<Session | undefined> => {
  const identifier: string | undefined = cookieValue(req.headers, sessionCookieName(req.payload.config.cookiePrefix))
  return identifier === undefined ? undefined : await findSession(req.payload, identifier)
}

export const sessionExpiryOnMe: CollectionMeHook<User> = async ({ args, user }) => {
  const session: Session | undefined = await sessionOf(args.req)
  return session === undefined ? undefined : { exp: secondsOf(sessionEnd(session)), user }
}

// A refresh is a request, so it moves the idle limit as any other would, and answers without a cookie.
export const keepSessionOnRefresh: CollectionRefreshHook<User> = async ({ args, user }) => {
  const session: Session | undefined = await sessionOf(args.req)
  if (session === undefined) {
    return
  }
  const idleUntil: string = idleLimitFrom(new Date())
  await updateSession(args.req.payload, session.id, { idleUntil })
  return { exp: secondsOf(sessionEnd({ ...session, idleUntil })), refreshedToken: '', setCookie: false, user }
}

export const endSessionOnLogout: CollectionAfterLogoutHook<User> = async ({ req }) => {
  const session: Session | undefined = await sessionOf(req)
  if (session !== undefined) {
    await endSession(req.payload, session.id)
  }
}

export const endSessionsOfAccount: CollectionBeforeDeleteHook = async ({ id, req }) => {
  await endSessionsOf(req.payload, Number(id))
}
