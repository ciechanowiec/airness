import { randomUUID } from 'node:crypto'
import type { Payload } from 'payload'

import { openSession, SESSION_POLICY } from '@/auth/sessions'
import type { User } from '@/payload-types'
import { payloadInstance } from './payload'

const ACCESS_LIFETIME_MS: number = 300_000

/**
 * Create a fresh account with one role in the run's disposable database, as a first sign-in through the identity
 * provider would.
 * @param role - the role the account holds.
 * @param purpose - the spec's subject, which names the account so a failure shows where it came from.
 * @returns the stored account.
 */
export const createAccount = async (role: User['roles'][number], purpose: string): Promise<User> => {
  const payload: Payload = await payloadInstance
  const id: string = randomUUID()
  return await payload.create({
    collection: 'users',
    data: {
      sub: id,
      email: `${purpose}-${id}@example.test`,
      name: `${purpose} test account`,
      roles: [role],
    },
  })
}

/**
 * Open a session for an account, as the callback does once the provider signed it in. The provider's tokens are
 * placeholders the provider never issued, so the session stays signed in until its access token would lapse and is
 * refused at its first renewal; a spec about renewal signs in through the provider instead (`./oidc`).
 * @param account - an account {@link createAccount} made.
 * @returns the identifier the session cookie carries.
 */
export const sessionIdentifierOf = async (account: User): Promise<string> => {
  const payload: Payload = await payloadInstance
  const now: Date = new Date()
  return await openSession(
    payload,
    account.id,
    {
      refreshToken: `not-issued-${randomUUID()}`,
      idToken: `not-issued-${randomUUID()}`,
      accessExpiresAt: new Date(now.getTime() + Math.min(ACCESS_LIFETIME_MS, SESSION_POLICY.idleMs)),
    },
    now,
  )
}

/**
 * Create a fresh account with one role and open a session for it.
 * @param role - the role the account holds.
 * @param purpose - the spec's subject, which names the account.
 * @returns the identifier the session cookie carries.
 */
export const sessionIdentifierFor = async (role: User['roles'][number], purpose: string): Promise<string> =>
  await sessionIdentifierOf(await createAccount(role, purpose))
