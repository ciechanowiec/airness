// Security decisions over the configuration Payload actually resolves, including plugin contributions.
import { isArray, isRecord, readKey } from '@airness/node/json-shapes'
import { parsePayloadReport } from './payload-defaults.js'

/** Authentication values observed after Payload has applied its defaults and plugins. */
export interface ResolvedAuth {
  readonly slug: string
  /** Whether Payload's native email and password login stays on, which is anything but a literal true switch. */
  readonly local: boolean
  /** `auth.cookies.secure`, which Payload resolves to false unless the project decides it. */
  readonly cookieSecure: unknown
  /** `auth.cookies.sameSite`, which forces the cookie Secure when it is `None`. */
  readonly cookieSameSite: unknown
}

/** Only the state is reported: an auto-login object can contain credentials. */
export interface PayloadSecurityReport {
  readonly authentication: readonly ResolvedAuth[]
  readonly autoLogin: 'disabled' | 'enabled' | 'invalid'
}

const autoLoginState = (value: unknown): PayloadSecurityReport['autoLogin'] => {
  if (value === undefined || value === false) {
    return 'disabled'
  }
  return isRecord(value) ? 'enabled' : 'invalid'
}

// Null rather than undefined for an absent value, so the report keeps the key and a missing setting is judged.
const observed = (owner: unknown, key: string): unknown => readKey(owner, key) ?? null

// Only the literal `true` turns native login off whole: the object form keeps the password and hash fields, and
// Payload reads every other value as the local strategy left on.
const hasLocalStrategy = (auth: unknown): boolean => readKey(auth, 'disableLocalStrategy') !== true

/** Read security-relevant values without invoking access functions or retaining credentials. */
export const payloadSecurityOf = (config: unknown): PayloadSecurityReport => {
  const collections: unknown = readKey(config, 'collections')
  if (!isArray(collections)) {
    throw new TypeError('the resolved Payload configuration has no collections array')
  }
  return {
    autoLogin: autoLoginState(readKey(readKey(config, 'admin'), 'autoLogin')),
    authentication: collections.flatMap((collection: unknown): readonly ResolvedAuth[] => {
      const auth: unknown = readKey(collection, 'auth')
      if (auth === undefined || auth === false) {
        return []
      }
      const slug: unknown = readKey(collection, 'slug')
      if (typeof slug !== 'string' || !isRecord(auth)) {
        throw new TypeError('an authentication collection has no resolved slug or auth object')
      }
      const cookies: unknown = readKey(auth, 'cookies')
      return [
        {
          slug,
          local: hasLocalStrategy(auth),
          cookieSecure: observed(cookies, 'secure'),
          cookieSameSite: observed(cookies, 'sameSite'),
        },
      ]
    }),
  }
}

const isResolvedAuth = (value: unknown): value is ResolvedAuth =>
  isRecord(value) &&
  typeof value['slug'] === 'string' &&
  typeof value['local'] === 'boolean' &&
  ['cookieSecure', 'cookieSameSite'].every((key: string): boolean => Object.hasOwn(value, key))

/** Missing security evidence is a probe failure, even if the access portion was readable. */
export const parsePayloadSecurityReport = (text: string): PayloadSecurityReport | undefined => {
  const report: unknown = parsePayloadReport(text)
  const authentication: unknown = readKey(report, 'authentication')
  if (!(isArray(authentication) && authentication.every(isResolvedAuth))) {
    return undefined
  }
  const autoLogin: unknown = readKey(report, 'autoLogin')
  return isAutoLoginState(autoLogin) ? { authentication, autoLogin } : undefined
}

const isAutoLoginState = (value: unknown): value is PayloadSecurityReport['autoLogin'] =>
  typeof value === 'string' && ['disabled', 'enabled', 'invalid'].includes(value)

// Native login is banned: an application signs its users in through an identity provider, with a strategy of its
// own in `auth.strategies`. The built configuration is what Payload runs, so a plugin that adds an auth collection,
// or a shared auth block the source rule cannot read, is judged here.
const localStrategyFindings = (auth: ResolvedAuth): readonly string[] =>
  auth.local
    ? [
        `collection "${auth.slug}" keeps Payload's native email and password login; native login is banned, so ` +
          'set auth.disableLocalStrategy to true and sign users in through an identity provider with a strategy ' +
          'in auth.strategies',
      ]
    : []

// The session cookie of an auth collection, which Payload sets on login and on every refresh, whatever strategy
// signed the user in. Payload resolves `auth.cookies.secure` to false unless the project decides it, so a
// browser sends the session token over plain HTTP too: on a link to `http://`, on a first request typed without
// a scheme, before any redirect to HTTPS can answer. Payload marks the cookie Secure either when `secure` is
// true or when `sameSite` is `None`, which browsers accept only on a Secure cookie, and this reads the two as
// Payload does. The probe evaluates the configuration where NODE_ENV is production, so a project that decides
// `secure` from it, through its validated environment module, is judged by what it deploys.
const cookieFindings = (auth: ResolvedAuth): readonly string[] =>
  auth.cookieSecure === true || auth.cookieSameSite === 'None'
    ? []
    : [
        `collection "${auth.slug}" resolves auth.cookies.secure to ${JSON.stringify(auth.cookieSecure)} in ` +
          'production, so its session cookie is sent over plain HTTP too; set auth.cookies.secure to true when ' +
          'NODE_ENV is production',
      ]

/**
 * Refuse native login, and enforce Secure session cookies and a disabled development login feature in production.
 */
export const findPayloadSecurityViolations = (report: PayloadSecurityReport): readonly string[] => [
  ...report.authentication.flatMap((auth: ResolvedAuth): readonly string[] => [
    ...localStrategyFindings(auth),
    ...cookieFindings(auth),
  ]),
  ...(report.autoLogin === 'disabled'
    ? []
    : ['production admin.autoLogin must be absent or false; disable auto-login and credential prefill in production']),
]
