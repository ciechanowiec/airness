import type { Payload } from 'payload'
import { describe, expect, it } from 'vitest'

import { syncAccount } from '@/auth/accounts'
import type { AuditEvent, User } from '@/payload-types'
import { createAccount } from '../helpers/accounts'
import { callApi, FORBIDDEN, OK, sessionCookieFor, sessionCookieOf } from '../helpers/api'
import { payloadInstance } from '../helpers/payload'

const PURPOSE: string = 'audit-events'

const EVENT_LIMIT: number = 20

// Every account a spec makes has an address of its own, so the events that name it are this spec's alone. A sign-in,
// a refused one, a sign-out and a session the provider ended are recorded by the sign-in flow and asserted with it, in
// sign-in.int.spec.ts.
const eventsNaming = async (email: string): Promise<AuditEvent[]> => {
  const payload: Payload = await payloadInstance
  const found: { readonly docs: AuditEvent[] } = await payload.find({
    collection: 'audit-events',
    where: { target: { contains: email } },
    sort: 'createdAt',
    depth: 0,
    limit: EVENT_LIMIT,
  })
  return found.docs
}

const lastEventNaming = async (email: string): Promise<AuditEvent | undefined> => {
  const events: AuditEvent[] = await eventsNaming(email)
  return events.at(-1)
}

// What a sign-in through the identity provider brings: the account as the provider now states it.
const signInBrings = async (account: User, change: Partial<Pick<User, 'email' | 'name' | 'roles'>>): Promise<User> =>
  await syncAccount(await payloadInstance, {
    sub: account.sub,
    email: change.email ?? account.email,
    name: change.name ?? account.name,
    roles: change.roles ?? account.roles,
  })

describe('the audit trail', () => {
  it('records how a sign-in changed the roles, as the identity provider did', async () => {
    const account: User = await createAccount('user', PURPOSE)
    await signInBrings(account, { roles: ['editor'] })
    expect(await lastEventNaming(account.email)).toEqual(
      expect.objectContaining({
        action: 'roles-changed',
        actor: 'identity-provider',
        detail: 'roles: user -> editor',
        outcome: 'success',
      }),
    )
  })

  it('records every changed field, the roles in order', async () => {
    const account: User = await createAccount('user', PURPOSE)
    const renamed: string = `renamed-${account.email}`
    await signInBrings(account, { email: renamed, name: 'Renamed account', roles: ['user', 'editor'] })
    expect(await lastEventNaming(renamed)).toEqual(
      expect.objectContaining({
        action: 'roles-changed',
        detail: `roles: user -> editor, user; email: ${account.email} -> ${renamed}; name changed`,
      }),
    )
  })

  it('records nothing for a sign-in that changes nothing', async () => {
    const account: User = await createAccount('editor', PURPOSE)
    const before: AuditEvent[] = await eventsNaming(account.email)
    await signInBrings(account, {})
    expect(await eventsNaming(account.email)).toEqual(before)
  })

  it('records nothing for an update that changes nothing it records', async () => {
    const account: User = await createAccount('editor', PURPOSE)
    const before: AuditEvent[] = await eventsNaming(account.email)
    const payload: Payload = await payloadInstance
    await payload.update({ collection: 'users', id: account.id, data: { name: account.name } })
    expect(await eventsNaming(account.email)).toEqual(before)
  })

  it('records who deleted an account', async () => {
    const account: User = await createAccount('user', PURPOSE)
    const admin: User = await createAccount('admin', PURPOSE)
    await callApi({ method: 'DELETE', path: `/users/${String(account.id)}`, cookie: await sessionCookieOf(admin) })
    expect(await lastEventNaming(account.email)).toEqual(
      expect.objectContaining({ action: 'account-deleted', actor: admin.email }),
    )
  })

  it("records Payload's own logout", async () => {
    const account: User = await createAccount('editor', PURPOSE)
    await callApi({ method: 'POST', path: '/users/logout', cookie: await sessionCookieOf(account) })
    expect(await lastEventNaming(account.email)).toEqual(
      expect.objectContaining({ action: 'logout', actor: account.email }),
    )
  })
})

describe('access to the audit trail', () => {
  it.each([
    { role: 'anonymous' as const, status: FORBIDDEN },
    { role: 'user' as const, status: FORBIDDEN },
    { role: 'editor' as const, status: FORBIDDEN },
    { role: 'admin' as const, status: OK },
  ])('a $role reading it receives $status', async ({ role, status }) => {
    const response: Response = await callApi({
      method: 'GET',
      path: '/audit-events',
      cookie: await sessionCookieFor(role, PURPOSE),
    })
    expect(response.status).toBe(status)
  })

  it('lets not even an admin write, change or remove an event', async () => {
    const account: User = await createAccount('user', PURPOSE)
    const cookie: string = await sessionCookieFor('admin', PURPOSE)
    const event: AuditEvent | undefined = await lastEventNaming(account.email)
    const path: string = `/audit-events/${String(event?.id)}`
    const responses: Response[] = await Promise.all([
      callApi({ method: 'POST', path: '/audit-events', cookie, body: { action: 'login', outcome: 'success' } }),
      callApi({ method: 'PATCH', path, cookie, body: { actor: 'someone else' } }),
      callApi({ method: 'DELETE', path, cookie }),
    ])
    const statuses: number[] = responses.map(({ status }) => status)
    expect(statuses).toEqual([FORBIDDEN, FORBIDDEN, FORBIDDEN])
    expect(await lastEventNaming(account.email)).toEqual(event)
  })
})
