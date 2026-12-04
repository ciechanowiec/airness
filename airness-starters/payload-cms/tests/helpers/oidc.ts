// Sign-ins through the run's own Keycloak, which `scripts/with-services.ts` starts with the realm the application
// signs in through, and the admin access the specs change its users with.
//
// A sign-in here is the real flow, driven over HTTP rather than through a browser: the application's sign-in endpoint
// sends the request to Keycloak, the login form is posted with the user's credentials, and Keycloak's answer is handed
// to the application's callback, through Payload's own request pipeline.
import { randomUUID } from 'node:crypto'
import { adminCall, CLIENT_ID, type KeycloakAdmin, REALM } from '@scripts/keycloak'

import { callApi, SESSION_COOKIE } from './api'
import { type ProviderUser, required } from './realm-users'

/** The cookies one party holds, by name. */
type CookieJar = ReadonlyMap<string, string>

const cookiePairOf = (cookie: string): readonly [string, string] => {
  const [pair = ''] = cookie.split(';', 1)
  const separator: number = pair.indexOf('=')
  return [pair.slice(0, separator), pair.slice(separator + 1)]
}

// The jar once a response's cookies are kept: a later cookie of a name replaces an earlier one.
const kept = (jar: CookieJar, response: Response): CookieJar =>
  new Map([...jar, ...response.headers.getSetCookie().map((cookie: string) => cookiePairOf(cookie))])

const headerOf = (jar: CookieJar): string =>
  [...jar]
    .filter(([, value]) => value !== '')
    .map(([name, value]) => `${name}=${value}`)
    .join('; ')

const locationOf = (response: Response): string => {
  const location: string | null = response.headers.get('location')
  if (location === null) {
    throw new Error(`expected a redirect, got ${String(response.status)}`)
  }
  return location
}

const FORM_ACTION: RegExp = /<form[^>]*id="kc-form-login"[^>]*action="([^"]+)"/u

const formActionOf = (page: string): string => {
  const action: string | undefined = FORM_ACTION.exec(page)?.[1]
  if (action === undefined) {
    throw new Error('Keycloak answered without its login form')
  }
  return action.replaceAll('&amp;', '&')
}

/** What a sign-in through the provider left behind. */
export interface SignIn {
  /** The application's answer to the provider's redirect. */
  readonly response: Response
  /** The `Cookie` header the application's cookies make. */
  readonly cookie: string
  /** The session identifier, empty when the application refused the sign-in. */
  readonly identifier: string
}

/** The provider's answer to a posted login form, before the application sees it. */
export interface ProviderAnswer {
  /** The callback address the provider sent the browser to, with its code and state. */
  readonly callback: URL
  /** The application's cookies at that moment: the sealed transaction. */
  readonly appCookies: ReadonlyMap<string, string>
}

/**
 * Start a sign-in at the application and post the provider's login form.
 * @param user - the realm user who signs in.
 * @returns the provider's redirect back to the application.
 */
export const answerOfProvider = async (user: ProviderUser): Promise<ProviderAnswer> => {
  const start: Response = await callApi({ method: 'GET', path: '/users/oidc/login', origin: null })
  const appCookies: CookieJar = kept(new Map(), start)
  const form: Response = await fetch(locationOf(start), { redirect: 'manual' })
  const providerCookies: CookieJar = kept(new Map(), form)
  const posted: Response = await fetch(formActionOf(await form.text()), {
    method: 'POST',
    redirect: 'manual',
    headers: { cookie: headerOf(providerCookies), 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ username: user.username, password: user.credential, credentialId: '' }),
  })
  return { callback: new URL(locationOf(posted)), appCookies }
}

/**
 * Hand the provider's answer to the application's callback.
 * @param answer - the provider's redirect and the application's cookies.
 * @returns what the sign-in left behind.
 */
export const deliver = async (answer: ProviderAnswer): Promise<SignIn> => {
  const response: Response = await callApi({
    method: 'GET',
    path: `/users/oidc/callback${answer.callback.search}`,
    cookie: headerOf(answer.appCookies),
    origin: null,
  })
  const jar: CookieJar = kept(answer.appCookies, response)
  return { response, cookie: headerOf(jar), identifier: jar.get(SESSION_COOKIE) ?? '' }
}

/**
 * Sign a realm user in through the provider, end to end.
 * @param user - the realm user who signs in.
 * @returns what the sign-in left behind.
 */
export const signInThroughProvider = async (user: ProviderUser): Promise<SignIn> =>
  await deliver(await answerOfProvider(user))

/** How the specs reach Keycloak's admin API. */
const keycloakAdmin = (): KeycloakAdmin => ({
  origin: required('KEYCLOAK_ORIGIN'),
  username: required('KEYCLOAK_ADMIN_USERNAME'),
  credential: required('KEYCLOAK_ADMIN_PASSWORD'),
})

const json = async <T>(response: Response): Promise<T> => (await response.json()) as T

const clientUuid = async (admin: KeycloakAdmin): Promise<string> => {
  const clients: { readonly id: string }[] = await json(
    await adminCall(admin, 'GET', `/${REALM}/clients?clientId=${CLIENT_ID}`),
  )
  const id: string | undefined = clients[0]?.id
  if (id === undefined) {
    throw new Error(`the realm has no client ${CLIENT_ID}`)
  }
  return id
}

/** A realm user a spec made, with the id Keycloak gave it. */
export interface MadeUser extends ProviderUser {
  readonly id: string
  readonly email: string
}

/** What a spec may choose about a realm user beyond its roles. */
interface ProviderUserChoice {
  /** Whether the provider verified the user's email, which every user but one a spec about it makes has. */
  readonly emailVerified?: boolean
}

/**
 * Create a realm user of its own for a spec, holding the given roles of the application's client.
 * @param purpose - the spec's subject, which names the user.
 * @param roles - the client roles it holds, possibly none.
 * @param choice - whether the provider verified its email, which it did unless the choice says otherwise.
 * @returns the user.
 */
export const createProviderUser = async (
  purpose: string,
  roles: readonly string[],
  choice: ProviderUserChoice = {},
): Promise<MadeUser> => {
  const admin: KeycloakAdmin = keycloakAdmin()
  const username: string = `${purpose}-${randomUUID()}`
  const credential: string = randomUUID()
  const email: string = `${username}@example.test`
  const created: Response = await adminCall(
    admin,
    'POST',
    `/${REALM}/users`,
    JSON.stringify({
      username,
      email,
      firstName: 'Spec',
      lastName: purpose,
      enabled: true,
      emailVerified: choice.emailVerified ?? true,
      credentials: [{ type: 'password', value: credential, temporary: false }],
    }),
  )
  const id: string = locationOf(created).split('/').at(-1) ?? ''
  await grantRoles(id, roles)
  return { id, username, credential, email }
}

const clientRoles = async (admin: KeycloakAdmin, roles: readonly string[]): Promise<unknown[]> => {
  const client: string = await clientUuid(admin)
  return await Promise.all(
    roles.map(
      async (role: string): Promise<unknown> =>
        json(await adminCall(admin, 'GET', `/${REALM}/clients/${client}/roles/${role}`)),
    ),
  )
}

/**
 * Grant a realm user roles of the application's client.
 * @param id - the user's Keycloak id.
 * @param roles - the roles to grant.
 */
const grantRoles = async (id: string, roles: readonly string[]): Promise<void> => {
  if (roles.length === 0) {
    return
  }
  const admin: KeycloakAdmin = keycloakAdmin()
  const mapped: Response = await adminCall(
    admin,
    'POST',
    `/${REALM}/users/${id}/role-mappings/clients/${await clientUuid(admin)}`,
    JSON.stringify(await clientRoles(admin, roles)),
  )
  if (!mapped.ok) {
    throw new Error(`Keycloak refused the roles: ${String(mapped.status)}`)
  }
}

/**
 * Withdraw roles of the application's client from a realm user.
 * @param id - the user's Keycloak id.
 * @param roles - the roles to withdraw.
 */
export const withdrawRoles = async (id: string, roles: readonly string[]): Promise<void> => {
  const admin: KeycloakAdmin = keycloakAdmin()
  await adminCall(
    admin,
    'DELETE',
    `/${REALM}/users/${id}/role-mappings/clients/${await clientUuid(admin)}`,
    JSON.stringify(await clientRoles(admin, roles)),
  )
}

/**
 * Disable a realm user, as an administrator offboarding someone does.
 * @param id - the user's Keycloak id.
 */
export const disableProviderUser = async (id: string): Promise<void> => {
  await adminCall(keycloakAdmin(), 'PUT', `/${REALM}/users/${id}`, JSON.stringify({ enabled: false }))
}

/**
 * Mark the email of a realm user unverified, as a provider does once the user changes it.
 * @param id - the user's Keycloak id.
 */
export const unverifyProviderEmail = async (id: string): Promise<void> => {
  await adminCall(keycloakAdmin(), 'PUT', `/${REALM}/users/${id}`, JSON.stringify({ emailVerified: false }))
}
