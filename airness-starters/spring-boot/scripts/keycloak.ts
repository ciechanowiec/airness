// The Keycloak the application signs in through on this machine: in compose.yaml for `pnpm run up`, and in the
// disposable services `scripts/with-services.ts` starts for every test, build and browser gate. The Java test suite
// starts one of its own, from the same image and the same realm.
//
// One realm describes all of them, `keycloak/realm.json`. Its `${NAME}` placeholders hold what differs between runs:
// the application's origin, the client secret and the demo users' password. Compose hands them to Keycloak's own
// import as environment variables; the verification services fill them in here and create the realm through the
// admin API, because a container they start takes no mounted file.
import { readFileSync } from 'node:fs'

/** The image every Keycloak of the project starts, pinned. */
export const KEYCLOAK_IMAGE: string = 'quay.io/keycloak/keycloak:26.8.2'

/** The realm the application's users live in. */
export const REALM: string = 'starter'

/** The client the application is registered as. */
export const CLIENT_ID: string = 'web'

/** Where the realm is described. */
const REALM_FILE: string = 'keycloak/realm.json'

/** The port Keycloak answers sign-ins at, inside its container. */
export const KEYCLOAK_PORT: string = '8080/tcp'

/**
 * A readiness probe, run inside the container: its health endpoint answers UP once the server accepts sign-ins. The
 * image carries no HTTP client, so bash asks over a TCP socket of its own.
 */
export const KEYCLOAK_READY: readonly string[] = [
  'bash',
  '-c',
  String.raw`exec 3<>/dev/tcp/127.0.0.1/9000 && printf 'GET /health/ready HTTP/1.0\r\n\r\n' >&3 && grep -q '"UP"' <&3`,
]

/** The values the realm's placeholders take. */
export interface RealmValues {
  readonly APP_ORIGIN: string
  readonly OIDC_CLIENT_SECRET: string
  readonly DEMO_USER_PASSWORD: string
}

/**
 * The realm, its placeholders filled in.
 * @param values - what each placeholder stands for.
 * @returns the realm representation, as JSON text.
 */
const realmWith = (values: RealmValues): string =>
  readFileSync(REALM_FILE, 'utf8').replaceAll(/\$\{([A-Z_]+)\}/gu, (placeholder: string, name: string): string => {
    const value: string | undefined = new Map<string, string>(Object.entries(values)).get(name)
    if (value === undefined) {
      throw new Error(`${REALM_FILE} names ${placeholder}, which no value fills in`)
    }
    return value
  })

/** How the admin API is reached. */
export interface KeycloakAdmin {
  /** Keycloak's origin, such as `http://localhost:8080`. */
  readonly origin: string
  readonly username: string
  readonly credential: string
}

/**
 * An access token of the bootstrap administrator, from the master realm's own command-line client.
 * @param admin - how the admin API is reached.
 * @returns the bearer token.
 */
const adminToken = async (admin: KeycloakAdmin): Promise<string> => {
  const response: Response = await fetch(`${admin.origin}/realms/master/protocol/openid-connect/token`, {
    method: 'POST',
    body: new URLSearchParams({
      grant_type: 'password',
      client_id: 'admin-cli',
      username: admin.username,
      password: admin.credential,
    }),
  })
  if (!response.ok) {
    throw new Error(`Keycloak refused the bootstrap administrator: ${String(response.status)}`)
  }
  const body: unknown = await response.json()
  const accessToken: unknown = typeof body === 'object' && body !== null ? Reflect.get(body, 'access_token') : undefined
  if (typeof accessToken !== 'string') {
    throw new TypeError('Keycloak answered the bootstrap administrator without an access token')
  }
  return accessToken
}

/**
 * Send one request to the admin API.
 * @param admin - how the admin API is reached.
 * @param method - the HTTP method.
 * @param path - the path below `/admin/realms`, such as `/starter`.
 * @param body - a JSON body, if any.
 * @returns the response.
 */
const adminCall = async (admin: KeycloakAdmin, method: string, path: string, body?: string): Promise<Response> =>
  await fetch(`${admin.origin}/admin/realms${path}`, {
    method,
    headers: {
      Authorization: `Bearer ${await adminToken(admin)}`,
      ...(body !== undefined && { 'Content-Type': 'application/json' }),
    },
    ...(body !== undefined && { body }),
  })

/**
 * Create the realm, unless it exists already.
 * @param admin - how the admin API is reached.
 * @param values - what the realm's placeholders stand for.
 */
export const importRealm = async (admin: KeycloakAdmin, values: RealmValues): Promise<void> => {
  const existing: Response = await adminCall(admin, 'GET', `/${REALM}`)
  if (existing.ok) {
    return
  }
  const created: Response = await adminCall(admin, 'POST', '', realmWith(values))
  if (!created.ok) {
    throw new Error(`Keycloak refused the realm: ${String(created.status)} ${await created.text()}`)
  }
}
