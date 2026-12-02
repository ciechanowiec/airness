// The OpenID Connect client the sign-in endpoints and the session strategy share.
//
// The provider's metadata is discovered when a sign-in, a renewal or a sign-out needs it, never at boot: a server
// starts, and answers every page that needs no sign-in, while the provider is still starting or briefly away. Nothing
// is kept between calls, so a provider that changed its keys or came back is asked afresh; it costs one request for
// the metadata per sign-in or renewal, which a session makes every five minutes.
//
// The issuer is the address a browser reaches the provider at, and the tokens name it. A server inside a container
// network may reach the provider at another address, so when `OIDC_INTERNAL_ORIGIN` is set every request this server
// sends to the issuer's origin goes to that one instead; the provider answers it with the same issuer.
import * as oidc from 'openid-client'

import { isDevelopment, type OidcEnvironment, type ServerEnvironment } from '@/lib/environment'

/** What a sign-in asks the provider for: an ID token, and the email and name it carries. */
export const SCOPE: string = 'openid email profile'

/** Where the provider sends the browser back to, below the application's public origin. */
const CALLBACK_PATH: string = '/api/users/oidc/callback'

/** Where the provider sends the browser after signing it out there. */
export const SIGNED_OUT_PATH: string = '/admin/login'

/**
 * The address the provider sends the browser back to.
 * @param environment - the validated server environment.
 * @returns the absolute callback URL.
 */
export const callbackUrl = (environment: ServerEnvironment): URL => new URL(CALLBACK_PATH, environment.serverUrl)

// The library types a body as a view over any buffer, which `fetch` takes only over an ArrayBuffer, so such a body
// is copied into one; the library sends form-encoded strings in practice.
const bodyOf = (body: oidc.FetchBody): BodyInit | null | undefined =>
  body instanceof Uint8Array ? new Uint8Array(body) : body

/**
 * A fetch that sends what is addressed to the issuer's public origin to the origin this server reaches it at.
 * @param publicOrigin - the issuer's origin, as a browser reaches it.
 * @param internalOrigin - the origin this server reaches it at, when it differs.
 * @returns the fetch the client sends every request through.
 */
const reachingFetch =
  (publicOrigin: string, internalOrigin: string | undefined): oidc.CustomFetch =>
  async (url: string, options: oidc.CustomFetchOptions): Promise<Response> =>
    await fetch(
      internalOrigin !== undefined && url.startsWith(publicOrigin)
        ? `${internalOrigin}${url.slice(publicOrigin.length)}`
        : url,
      {
        method: options.method,
        headers: options.headers,
        redirect: options.redirect,
        ...(options.signal !== undefined && { signal: options.signal }),
        ...(options.body !== undefined && { body: bodyOf(options.body) ?? null }),
      },
    )

const isPlainHttp = (address: string | undefined): boolean => address?.startsWith('http:') === true

const LOOPBACK_HOSTS: ReadonlySet<string> = new Set(['localhost', '127.0.0.1', '[::1]'])

/**
 * Whether a server may ask an issuer for the codes and tokens of a sign-in. A production server asks over HTTPS only,
 * because plain HTTP would carry them in clear text, except a provider on the loopback interface, as compose.yaml runs
 * one, since nothing sent to it leaves the machine. The check is made here, when the provider is first asked, and not
 * at boot, so a server still starts and serves every page that needs no sign-in.
 * @param issuer - the issuer.
 * @param isProduction - whether this is a production server.
 * @returns true when the server may ask the issuer.
 */
const canAskIssuer = (issuer: string, isProduction: boolean): boolean => {
  const url: URL = new URL(issuer)
  return !isProduction || url.protocol === 'https:' || LOOPBACK_HOSTS.has(url.hostname)
}

/**
 * The client configuration of the provider the environment names.
 * @param settings - the provider's settings.
 * @param isProduction - whether this is a production server, which asks over HTTPS only.
 * @returns the configuration, from the provider's discovery document.
 */
export const discoverProvider = async (
  settings: OidcEnvironment,
  isProduction: boolean = !isDevelopment(),
): Promise<oidc.Configuration> => {
  if (!canAskIssuer(settings.issuer, isProduction)) {
    throw new Error(
      'A production server asks the identity provider over HTTPS only, unless it is on the loopback interface',
    )
  }
  return await oidc.discovery(new URL(settings.issuer), settings.clientId, settings.clientSecret, undefined, {
    [oidc.customFetch]: reachingFetch(new URL(settings.issuer).origin, settings.internalOrigin),
    // The environment admits a plain-HTTP issuer only on the loopback interface, for the Keycloak compose.yaml and the
    // verification services run on this machine; a deployment's provider answers over HTTPS and is never asked so.
    execute:
      isPlainHttp(settings.issuer) || isPlainHttp(settings.internalOrigin)
        ? // eslint-disable-next-line @typescript-eslint/no-deprecated, sonarjs/deprecation -- the library marks it only to flag non-TLS use, which the environment confines to the loopback interface
          [oidc.allowInsecureRequests]
        : [],
  })
}
