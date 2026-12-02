// Sends the browser to the identity provider to sign in, with the authorization code flow and PKCE.
//
// The attempt's state, nonce and PKCE verifier go into a sealed cookie sent only to the sign-in endpoints, which the
// callback checks the provider's answer against. A provider that cannot be reached sends the browser back to the login
// page, which says the sign-in failed, rather than answering with an error page.
import * as oidc from 'openid-client'
import type { Endpoint, PayloadHandler } from 'payload'

import { SIGN_IN_PATH, serializeCookie, transactionCookieName } from '@/auth/cookies'
import { callbackUrl, discoverProvider, SCOPE } from '@/auth/oidc-client'
import { type SignInTransaction, sealTransaction, TRANSACTION_LIFETIME_MS } from '@/auth/transaction'
import { loadServerEnvironment, type ServerEnvironment } from '@/lib/environment'
import { areCookiesSecure, redirectWithCookies, SIGN_IN_FAILED_PATH } from './sign-in-responses'

const MS_PER_SECOND: number = 1000

const authorizationUrl = async (environment: ServerEnvironment, transaction: SignInTransaction): Promise<URL> =>
  oidc.buildAuthorizationUrl(await discoverProvider(environment.oidc), {
    redirect_uri: callbackUrl(environment).href,
    scope: SCOPE,
    state: transaction.state,
    nonce: transaction.nonce,
    code_challenge: await oidc.calculatePKCECodeChallenge(transaction.verifier),
    code_challenge_method: 'S256',
  })

const signIn: PayloadHandler = async (req) => {
  const environment: ServerEnvironment = loadServerEnvironment()
  const transaction: SignInTransaction = {
    state: oidc.randomState(),
    nonce: oidc.randomNonce(),
    verifier: oidc.randomPKCECodeVerifier(),
  }
  try {
    const url: URL = await authorizationUrl(environment, transaction)
    const cookie: string = serializeCookie(
      transactionCookieName(req.payload.config.cookiePrefix),
      sealTransaction(transaction, environment.payloadSecret, Date.now()),
      { secure: areCookiesSecure(), path: SIGN_IN_PATH, maxAgeSeconds: TRANSACTION_LIFETIME_MS / MS_PER_SECOND },
    )
    return redirectWithCookies(url.href, [cookie])
  } catch (error: unknown) {
    req.payload.logger.error({ err: error }, 'The identity provider could not be asked to sign a user in')
    return redirectWithCookies(new URL(SIGN_IN_FAILED_PATH, environment.serverUrl).href, [])
  }
}

/** `GET /api/users/oidc/login`. */
export const signInEndpoint: Endpoint = { path: '/oidc/login', method: 'get', handler: signIn }
