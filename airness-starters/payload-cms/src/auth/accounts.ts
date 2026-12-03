// The account an identity provider's ID token describes, kept in step with it.
//
// The provider is where people and their roles are managed: an account here is created at its first sign-in and
// brought up to date, roles included, at every sign-in and every renewal of its session. Only an account the provider
// grants `admin` or `editor` may use the admin panel; a sign-in without either is refused before any account is made.
// An account is known by its email, so a token that does not say the provider verified the email describes no account:
// a provider that lets people register would otherwise let anybody claim an address they do not hold.
import type { IDToken } from 'openid-client'
import type { Payload } from 'payload'

import { systemContext } from '@/access/system'
import type { User } from '@/payload-types'

type Role = User['roles'][number]

const ROLES: readonly Role[] = ['admin', 'editor', 'user']

/** What the application keeps of an account, as the provider's ID token states it. */
export interface AccountClaims {
  /** The provider's stable identifier of the person, which an email change does not move. */
  readonly sub: string
  readonly email: string
  readonly name: string
  readonly roles: Role[]
}

const isRole = (value: unknown): value is Role => ROLES.some((role: Role): boolean => role === value)

const textClaim = (claims: IDToken, name: string): string | undefined => {
  const value: unknown = claims[name]
  return typeof value === 'string' && value.trim().length > 0 ? value.trim() : undefined
}

const isList = (value: unknown): value is readonly unknown[] => Array.isArray(value)

// The claim holds a list of roles, or a single one where the provider grants one, as a group claim may.
const rolesClaim = (claims: IDToken, claim: string): Role[] => {
  const value: unknown = claims[claim]
  const held: readonly unknown[] = isList(value) ? value : [value]
  return ROLES.filter((role: Role): boolean => held.includes(role))
}

// The email, when the provider says it verified it: the claim is the boolean true, and nothing else counts.
const verifiedEmail = (claims: IDToken): string | undefined =>
  claims['email_verified'] === true ? textClaim(claims, 'email') : undefined

/**
 * The account an ID token describes.
 * @param claims - the token's claims.
 * @param rolesClaimName - the claim that holds the roles, such as `roles` or `cognito:groups`.
 * @returns the account, or undefined when the token carries no email the provider verified.
 */
export const accountClaimsOf = (claims: IDToken | undefined, rolesClaimName: string): AccountClaims | undefined => {
  const email: string | undefined = claims === undefined ? undefined : verifiedEmail(claims)
  if (claims === undefined || email === undefined) {
    return undefined
  }
  const name: string = textClaim(claims, 'name') ?? textClaim(claims, 'preferred_username') ?? email
  return { sub: claims.sub, email, name, roles: rolesClaim(claims, rolesClaimName) }
}

/**
 * Whether roles admit their holder to the admin panel.
 * @param roles - the roles held.
 * @returns true for an admin or an editor.
 */
export const canUsePanel = (roles: readonly unknown[]): boolean =>
  roles.some((role: unknown): boolean => isRole(role) && role !== 'user')

const ROLES_UNDECLARED: Role[] = ['user']

const haveSameRoles = (left: readonly Role[], right: readonly Role[]): boolean =>
  left.length === right.length && left.every((role: Role): boolean => right.includes(role))

/**
 * Create the account an ID token describes, or bring the stored one up to date with it.
 * @param payload - the Payload instance.
 * @param claims - the account as the provider states it.
 * @returns the stored account.
 */
export const syncAccount = async (payload: Payload, claims: AccountClaims): Promise<User> => {
  const roles: Role[] = claims.roles.length === 0 ? ROLES_UNDECLARED : claims.roles
  const found: { readonly docs: User[] } = await payload.find({
    collection: 'users',
    where: { sub: { equals: claims.sub } },
    depth: 0,
    limit: 1,
    overrideAccess: false,
    context: systemContext(),
  })
  const stored: User | undefined = found.docs[0]
  if (stored === undefined) {
    return await payload.create({
      collection: 'users',
      data: { sub: claims.sub, email: claims.email, name: claims.name, roles },
      depth: 0,
      overrideAccess: false,
      context: systemContext(),
    })
  }
  if (stored.email === claims.email && stored.name === claims.name && haveSameRoles(stored.roles, roles)) {
    return stored
  }
  return await payload.update({
    collection: 'users',
    id: stored.id,
    data: { email: claims.email, name: claims.name, roles },
    depth: 0,
    overrideAccess: false,
    context: systemContext(),
  })
}

/**
 * The account as a renewal of its session finds it: brought up to date with the renewed ID token, or as stored when
 * the provider sent no new one, as it may. A token that names another person than the account is no renewal of it.
 * @param payload - the Payload instance.
 * @param account - the session's account.
 * @param claims - the account as the renewed ID token states it, if the provider sent one.
 * @returns the account, or undefined when the token names someone else.
 */
export const renewAccount = async (
  payload: Payload,
  account: User,
  claims: AccountClaims | undefined,
): Promise<User | undefined> => {
  if (claims === undefined) {
    return account
  }
  return claims.sub === account.sub ? await syncAccount(payload, claims) : undefined
}
