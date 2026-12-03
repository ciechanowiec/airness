// Signs the browser out here and at the identity provider.
//
// The session ends and its cookie is removed, then the browser goes on to the provider's end-session endpoint, which
// ends the provider's own session too, so the next sign-in asks for the credentials again. A provider whose discovery
// document names no such endpoint, as Amazon Cognito's does not, signs people out at the address `OIDC_LOGOUT_URL`
// names, asked with the client ID and the home page to return to; without one, the browser goes to the home page. It
// answers a POST from this origin alone: a form elsewhere cannot sign a user out.
import * as oidc from 'openid-client'
import type { Endpoint, PayloadHandler, PayloadRequest } from 'payload'

import { recordSignInEvent } from '@/auth/audit-trail'
import { cookieValue, expiredCookie, sessionCookieName } from '@/auth/cookies'
import { discoverProvider, SIGNED_OUT_PATH } from '@/auth/oidc-client'
import { endSession, findSession } from '@/auth/sessions'
import { accountTarget } from '@/lib/audit-event'
import { loadServerEnvironment, type ServerEnvironment } from '@/lib/environment'
import type { Session, User } from '@/payload-types'
import { areCookiesSecure, redirectWithCookies } from './sign-in-responses'

const FORBIDDEN: number = 403

// The provider's own sign-out address with the client ID and the page it sends the browser back to, as Amazon Cognito
// takes them, or the home page when the environment names no such address.
const logoutUrlSignOut = (environment: ServerEnvironment): string => {
  const home: string = new URL('/', environment.serverUrl).href
  if (environment.oidc.logoutUrl === undefined) {
    return home
  }
  const url: URL = new URL(environment.oidc.logoutUrl)
  url.searchParams.set('client_id', environment.oidc.clientId)
  url.searchParams.set('logout_uri', home)
  return url.href
}

const providerSignOut = async (
  req: PayloadRequest,
  environment: ServerEnvironment,
  session: Session,
): Promise<string> => {
  const signedOut: string = new URL(SIGNED_OUT_PATH, environment.serverUrl).href
  try {
    const provider: oidc.Configuration = await discoverProvider(environment.oidc)
    if (provider.serverMetadata().end_session_endpoint === undefined) {
      return logoutUrlSignOut(environment)
    }
    return oidc.buildEndSessionUrl(provider, {
      id_token_hint: session.idToken,
      post_logout_redirect_uri: signedOut,
    }).href
  } catch (error: unknown) {
    req.payload.logger.warn({ err: error }, 'The identity provider could not be asked to sign the user out')
    return signedOut
  }
}

const recordSignOut = async (req: PayloadRequest, session: Session): Promise<void> => {
  const user: User | number = session.user
  if (typeof user === 'object') {
    await recordSignInEvent(req.payload, {
      action: 'logout',
      outcome: 'success',
      actor: user.email,
      target: accountTarget(user),
    })
  }
}

const signOut: PayloadHandler = async (req) => {
  const environment: ServerEnvironment = loadServerEnvironment()
  const origin: string | null = req.headers.get('origin')
  if (origin !== null && origin !== new URL(environment.serverUrl).origin) {
    return new Response(null, { status: FORBIDDEN, headers: { 'Cache-Control': 'no-store' } })
  }
  const name: string = sessionCookieName(req.payload.config.cookiePrefix)
  const identifier: string | undefined = cookieValue(req.headers, name)
  const session: Session | undefined =
    identifier === undefined ? undefined : await findSession(req.payload, identifier, 1)
  const removal: string = expiredCookie(name, { secure: areCookiesSecure(), path: '/' })
  if (session === undefined) {
    return redirectWithCookies(new URL(SIGNED_OUT_PATH, environment.serverUrl).href, [removal])
  }
  await endSession(req.payload, session.id)
  await recordSignOut(req, session)
  return redirectWithCookies(await providerSignOut(req, environment, session), [removal])
}

/** `POST /api/users/oidc/logout`. */
export const signOutEndpoint: Endpoint = { path: '/oidc/logout', method: 'post', handler: signOut }
