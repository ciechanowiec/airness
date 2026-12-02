// The cookies the sign-in flow sets: the session, and the short-lived transaction between the redirect to the
// identity provider and its answer.
//
// Both are HttpOnly, so no script of the page can read them, and SameSite=Lax: the provider's answer arrives as a
// top-level navigation from its own site, which a Strict cookie would not accompany. A production build marks them
// Secure, as `src/lib/session-cookie.ts` decides for Payload's own cookie settings.
import { parseCookies } from 'payload'

/** The attributes a cookie is set with. */
export interface CookieAttributes {
  /** Whether a browser may send it over HTTPS alone. */
  readonly secure: boolean
  /** The path a browser sends it to, and below. */
  readonly path: string
  /** How long a browser keeps it, in seconds. */
  readonly maxAgeSeconds: number
}

/**
 * The name of the session cookie.
 * @param prefix - Payload's cookie prefix, which names its own cookies too.
 * @returns the name.
 */
export const sessionCookieName = (prefix: string): string => `${prefix}-session`

/**
 * The name of the sign-in transaction cookie.
 * @param prefix - Payload's cookie prefix.
 * @returns the name.
 */
export const transactionCookieName = (prefix: string): string => `${prefix}-oidc-transaction`

/** The path every sign-in endpoint answers under, the only one the transaction cookie is sent to. */
export const SIGN_IN_PATH: string = '/api/users/oidc'

/**
 * A `Set-Cookie` header value.
 * @param name - the cookie's name.
 * @param value - its value, already safe to send unencoded.
 * @param attributes - how a browser keeps and sends it.
 * @returns the header value.
 */
export const serializeCookie = (name: string, value: string, attributes: CookieAttributes): string =>
  [
    `${name}=${value}`,
    `Path=${attributes.path}`,
    `Max-Age=${String(attributes.maxAgeSeconds)}`,
    'HttpOnly',
    'SameSite=Lax',
    ...(attributes.secure ? ['Secure'] : []),
  ].join('; ')

/**
 * The `Set-Cookie` header value that removes a cookie.
 * @param name - the cookie's name.
 * @param attributes - the secure flag and path it was set with.
 * @returns the header value.
 */
export const expiredCookie = (name: string, attributes: Omit<CookieAttributes, 'maxAgeSeconds'>): string =>
  serializeCookie(name, '', { ...attributes, maxAgeSeconds: 0 })

/**
 * The value a request carries for a cookie.
 * @param headers - the request's headers.
 * @param name - the cookie's name.
 * @returns the value, or undefined when the request carries none.
 */
export const cookieValue = (headers: Headers, name: string): string | undefined => {
  const value: string | undefined = parseCookies(headers).get(name)
  return value === undefined || value === '' ? undefined : value
}
