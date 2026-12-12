// What an audit event records, and how an account is named in one.
//
// The audit trail answers, after an incident, who did what to which account, when, and whether it worked. Payload
// records none of it, so the hooks in `src/hooks/audit.ts` and the endpoints write one `audit-events` document per
// authentication outcome, account or permission change, privileged operation, and test email. The document's
// `createdAt` is its timestamp: Payload stores it with its time zone and serves it in ISO 8601, so it names one instant
// unambiguously.

/** Every event the trail records. */
export const AUDIT_ACTIONS: readonly [
  'login',
  'login-failed',
  'logout',
  'session-ended',
  'account-created',
  'account-updated',
  'roles-changed',
  'account-deleted',
  'test-email',
] = [
  'login',
  'login-failed',
  'logout',
  'session-ended',
  'account-created',
  'account-updated',
  'roles-changed',
  'account-deleted',
  'test-email',
] as const

/** Whether the recorded attempt did what it set out to do. */
export const AUDIT_OUTCOMES: readonly ['success', 'failure'] = ['success', 'failure'] as const

/** One event the trail records. */
export interface AuditEventInput {
  readonly action: (typeof AUDIT_ACTIONS)[number]
  readonly outcome: (typeof AUDIT_OUTCOMES)[number]
  /** Who acted: the signed-in account's email, or {@link ANONYMOUS_ACTOR}. */
  readonly actor: string
  /** What the action was aimed at, such as {@link accountTarget} of an account. */
  readonly target: string
  readonly detail?: string
}

/** The actor of an event no signed-in account caused. */
export const ANONYMOUS_ACTOR: string = 'anonymous'

/**
 * The actor of an event the identity provider caused: an account it created or brought up to date at a sign-in, or a
 * session it refused to renew.
 */
export const IDENTITY_PROVIDER_ACTOR: string = 'identity-provider'

/** The target of an event whose request named no account, such as a sign-in refused before the provider named one. */
export const UNNAMED_TARGET: string = 'unnamed'

/** The part of an account an event names it by. */
export interface AccountIdentity {
  readonly id: number | string
  readonly email: string
}

/**
 * Name an account in an event by its id and its email, so the event still says whose account it was once the
 * account is deleted or its email changes.
 * @param account the account.
 * @returns the target text.
 */
export const accountTarget = (account: AccountIdentity): string => `users/${String(account.id)} <${account.email}>`

/** The part of an account an update changes that the trail records. */
export interface AccountState {
  readonly email: string
  readonly name: string
  /**
   * The roles, which every change of an account reads: the identity provider changes accounts as the server, and an
   * admin deletes them, and both read roles.
   */
  readonly roles: readonly string[]
}

const rolesText = (roles: readonly string[]): string =>
  [...roles].toSorted((left: string, right: string): number => left.localeCompare(right, 'en')).join(', ')

/**
 * The roles an account was created with, as an event's detail.
 * @param account the new account.
 * @returns the detail.
 */
export const rolesDetail = (account: AccountState): string => `roles: ${rolesText(account.roles)}`

const rolesChange = (before: AccountState, after: AccountState): string[] => {
  const [was, now]: readonly [string, string] = [rolesText(before.roles), rolesText(after.roles)]
  return was === now ? [] : [`roles: ${was} -> ${now}`]
}

/**
 * The recorded changes between two states of an account, one phrase per changed property.
 * @param before the account before the update.
 * @param after the account after it.
 * @returns the phrases, empty when nothing the trail records changed.
 */
export const accountChanges = (before: AccountState, after: AccountState): string[] => [
  ...rolesChange(before, after),
  ...(before.email === after.email ? [] : [`email: ${before.email} -> ${after.email}`]),
  ...(before.name === after.name ? [] : ['name changed']),
]
