// Requests for the integration specs that exercise the REST and GraphQL APIs through Payload's real request pipeline
// and the run's own database.
import { handleEndpoints, type Payload } from 'payload'

import { sessionCookieName } from '@/auth/cookies'
import { loadServerEnvironment } from '@/lib/environment'
import config from '@/payload.config'
import type { User } from '@/payload-types'
import { sessionIdentifierFor, sessionIdentifierOf } from './accounts'
import { payloadInstance } from './payload'

/** The origin requests come from; the session strategy authenticates a cookie only from the application's origin. */
export const ORIGIN: string = loadServerEnvironment().serverUrl

/** The name of the session cookie, under Payload's default cookie prefix. */
export const SESSION_COOKIE: string = sessionCookieName('payload')

/** The response statuses the specs expect. */
export const OK: number = 200
export const CREATED: number = 201
export const BAD_REQUEST: number = 400
export const FORBIDDEN: number = 403
export const NOT_FOUND: number = 404
export const SEE_OTHER: number = 303

/**
 * A complete one-pixel PNG, a real image the media collection accepts. The collection re-encodes every picture it
 * stores, so the bytes must decode whole, not only carry a header that names their type and size.
 */
export const PIXEL: Uint8Array<ArrayBuffer> = Uint8Array.from(
  Buffer.from(
    'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAACXBIWXMAAAPoAAAD6AG1e1JrAAAADUlEQVQImWNgYGBgAAAABQABh6FO1AAAAABJRU5ErkJggg==',
    'base64',
  ),
)

/**
 * The cookie that carries a session.
 * @param identifier - the identifier the session cookie carries.
 * @returns the `Cookie` header value.
 */
export const cookieOf = (identifier: string): string => `${SESSION_COOKIE}=${identifier}`

/**
 * The cookie that carries a session of an account.
 * @param account - an account the accounts helper made.
 * @returns the `Cookie` header value.
 */
export const sessionCookieOf = async (account: User): Promise<string> => cookieOf(await sessionIdentifierOf(account))

/**
 * The session cookie of a new account with the given role, or no cookie for an anonymous caller.
 * @param role - the caller.
 * @param purpose - the spec's subject, which names the account.
 * @returns the `Cookie` header value, empty for an anonymous caller.
 */
export const sessionCookieFor = async (role: User['roles'][number] | 'anonymous', purpose: string): Promise<string> =>
  role === 'anonymous' ? '' : cookieOf(await sessionIdentifierFor(role, purpose))

/** One request to the REST API. */
export interface ApiCall {
  readonly method: 'DELETE' | 'GET' | 'PATCH' | 'POST'
  /** The path below `/api`, such as `/users/me`. */
  readonly path: string
  readonly cookie?: string
  /** A JSON body, or form data for an upload. */
  readonly body?: FormData | object
  /** The origin the request comes from; the application's own unless the call names another, or null for none. */
  readonly origin?: string | null
}

const bodyOf = (body: ApiCall['body']): BodyInit | null => {
  if (body === undefined) {
    return null
  }
  return body instanceof FormData ? body : JSON.stringify(body)
}

// Form data sets its own content type, with the boundary its parts are separated by.
const contentTypeOf = (body: ApiCall['body']): Record<string, string> =>
  body instanceof FormData ? {} : { 'Content-Type': 'application/json' }

/**
 * Send one request through Payload's REST pipeline, from the allowed origin.
 * @param call - the request.
 * @returns Payload's response.
 */
export const callApi = async (call: ApiCall): Promise<Response> =>
  await handleEndpoints({
    config,
    request: new Request(`${ORIGIN}/api${call.path}`, {
      method: call.method,
      headers: {
        ...contentTypeOf(call.body),
        ...(call.origin !== null && { Origin: call.origin ?? ORIGIN }),
        cookie: call.cookie ?? '',
      },
      body: bodyOf(call.body),
    }),
  })

/**
 * Read an account as stored, hidden fields included, whatever any caller may see of it.
 * @param id - the account's id.
 * @returns the account.
 */
export const storedAccount = async (id: number): Promise<User> => {
  const payload: Payload = await payloadInstance
  return await payload.findByID({ collection: 'users', id, depth: 0, showHiddenFields: true })
}
