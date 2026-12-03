// Receives the identity provider's answer to a sign-in and opens a session.
//
// The code is redeemed for the provider's tokens, and the library checks the state, the nonce, the PKCE verifier, the
// issuer, the audience and the signature of the ID token. The account the token describes is created or brought up to
// date, and only one the provider grants `admin` or `editor` gets a session; every refusal looks the same to the
// browser and is recorded, with the account it was aimed at where the token named one.
import * as oidc from 'openid-client'
import type { Endpoint, PayloadHandler, PayloadRequest } from 'payload'

import { type AccountClaims, accountClaimsOf, canUsePanel, syncAccount } from '@/auth/accounts'
import { recordSignInEvent } from '@/auth/audit-trail'
import {
  cookieValue,
  expiredCookie,
  SIGN_IN_PATH,
  serializeCookie,
  sessionCookieName,
  transactionCookieName,
} from '@/auth/cookies'
import { callbackUrl, discoverProvider } from '@/auth/oidc-client'
import { openSession, type ProviderTokens, SESSION_POLICY } from '@/auth/sessions'
import { openTransaction, type SignInTransaction } from '@/auth/transaction'
import { ANONYMOUS_ACTOR, accountTarget, UNNAMED_TARGET } from '@/lib/audit-event'
import { loadServerEnvironment, type ServerEnvironment } from '@/lib/environment'
import type { User } from '@/payload-types'
import { areCookiesSecure, redirectWithCookies, SIGN_IN_FAILED_PATH } from './sign-in-responses'

const MS_PER_SECOND: number = 1000

const ADMIN_PATH: string = '/admin'

type Tokens = oidc.TokenEndpointResponse & oidc.TokenEndpointResponseHelpers

// The address the provider sent the browser to, rebuilt on the public origin it registered: behind a proxy the
// request reaches the server at another address, and the code is bound to the registered one.
const answerUrl = (req: PayloadRequest, environment: ServerEnvironment): URL =>
  new URL(`${callbackUrl(environment).pathname}?${req.searchParams.toString()}`, environment.serverUrl)

const redeem = async (
  req: PayloadRequest,
  environment: ServerEnvironment,
  transaction: SignInTransaction,
): Promise<Tokens> =>
  await oidc.authorizationCodeGrant(await discoverProvider(environment.oidc), answerUrl(req, environment), {
    pkceCodeVerifier: transaction.verifier,
    expectedState: transaction.state,
    expectedNonce: transaction.nonce,
    idTokenExpected: true,
  })

const refused = async (req: PayloadRequest, environment: ServerEnvironment, target: string): Promise<Response> => {
  await recordSignInEvent(req.payload, { action: 'login-failed', outcome: 'failure', actor: ANONYMOUS_ACTOR, target })
  return redirectWithCookies(new URL(SIGN_IN_FAILED_PATH, environment.serverUrl).href, [
    expiredCookie(transactionCookieName(req.payload.config.cookiePrefix), {
      secure: areCookiesSecure(),
      path: SIGN_IN_PATH,
    }),
  ])
}

const signedIn = async (
  req: PayloadRequest,
  environment: ServerEnvironment,
  tokens: ProviderTokens,
  claims: AccountClaims,
): Promise<Response> => {
  const account: User = await syncAccount(req.payload, claims)
  const identifier: string = await openSession(req.payload, account.id, tokens, new Date())
  await recordSignInEvent(req.payload, {
    action: 'login',
    outcome: 'success',
    actor: account.email,
    target: accountTarget(account),
  })
  const prefix: string = req.payload.config.cookiePrefix
  return redirectWithCookies(new URL(ADMIN_PATH, environment.serverUrl).href, [
    expiredCookie(transactionCookieName(prefix), { secure: areCookiesSecure(), path: SIGN_IN_PATH }),
    serializeCookie(sessionCookieName(prefix), identifier, {
      secure: areCookiesSecure(),
      path: '/',
      maxAgeSeconds: SESSION_POLICY.absoluteMs / MS_PER_SECOND,
    }),
  ])
}

// Redeem the code and sign the account in, or refuse: an ID token without an email the provider verified or without a
// refresh token, or an account the provider grants no admin-panel role, gets no session.
const signInWith = async (
  req: PayloadRequest,
  environment: ServerEnvironment,
  transaction: SignInTransaction,
): Promise<Response> => {
  const tokens: Tokens = await redeem(req, environment, transaction)
  const claims: AccountClaims | undefined = accountClaimsOf(tokens.claims(), environment.oidc.rolesClaim)
  const { refresh_token: refreshToken, id_token: idToken } = tokens
  if (claims === undefined || refreshToken === undefined || idToken === undefined || !canUsePanel(claims.roles)) {
    return await refused(req, environment, claims?.email ?? UNNAMED_TARGET)
  }
  const accessExpiresAt: Date = new Date(Date.now() + (tokens.expiresIn() ?? 0) * MS_PER_SECOND)
  return await signedIn(req, environment, { refreshToken, idToken, accessExpiresAt }, claims)
}

const transactionOf = (req: PayloadRequest, environment: ServerEnvironment): SignInTransaction | undefined => {
  const sealed: string | undefined = cookieValue(req.headers, transactionCookieName(req.payload.config.cookiePrefix))
  return sealed === undefined ? undefined : openTransaction(sealed, environment.payloadSecret, Date.now())
}

const answer: PayloadHandler = async (req) => {
  const environment: ServerEnvironment = loadServerEnvironment()
  const transaction: SignInTransaction | undefined = transactionOf(req, environment)
  if (transaction === undefined) {
    req.payload.logger.warn('A sign-in answer arrived without a sealed attempt that is open and was sealed here')
    return await refused(req, environment, UNNAMED_TARGET)
  }
  try {
    return await signInWith(req, environment, transaction)
  } catch (error: unknown) {
    req.payload.logger.warn({ err: error }, "The identity provider's answer to a sign-in was refused")
    return await refused(req, environment, UNNAMED_TARGET)
  }
}

/** `GET /api/users/oidc/callback`, the redirect URI registered at the provider. */
export const callbackEndpoint: Endpoint = { path: '/oidc/callback', method: 'get', handler: answer }
