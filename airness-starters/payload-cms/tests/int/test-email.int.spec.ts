// The test email an admin sends to their own address, through Payload's real request pipeline, to the run's Mailpit.
import type { Payload } from 'payload'
import { describe, expect, it } from 'vitest'

import { accountTarget } from '@/lib/audit-event'
import { loadServerEnvironment } from '@/lib/environment'
import { SITE_NAME } from '@/lib/site'
import { TEST_EMAIL_SUBJECT } from '@/lib/test-email'
import type { AuditEvent, User } from '@/payload-types'
import { createAccount } from '../helpers/accounts'
import { callApi, FORBIDDEN, SEE_OTHER, sessionCookieFor, sessionCookieOf } from '../helpers/api'
import { type Letter, lettersTo, whileRefusing } from '../helpers/mailbox'
import { payloadInstance } from '../helpers/payload'

const PURPOSE: string = 'test-email'

const EVENT_LIMIT: number = 5

const eventsOf = async (account: User): Promise<readonly AuditEvent[]> => {
  const payload: Payload = await payloadInstance
  const found: { readonly docs: AuditEvent[] } = await payload.find({
    collection: 'audit-events',
    where: { action: { equals: 'test-email' }, actor: { equals: account.email } },
    depth: 0,
    limit: EVENT_LIMIT,
  })
  return found.docs
}

const sendAs = async (account: User): Promise<Response> =>
  await callApi({ method: 'POST', path: '/test-email', cookie: await sessionCookieOf(account) })

describe('the test email', () => {
  it('sends an admin an email at their own address, from the application, and records it', async () => {
    const admin: User = await createAccount('admin', PURPOSE)
    const response: Response = await sendAs(admin)
    const letters: readonly Letter[] = await lettersTo(admin.email)
    expect(response.status).toBe(SEE_OTHER)
    expect(response.headers.get('location')).toBe(
      new URL('/admin?test-email=sent', loadServerEnvironment().serverUrl).href,
    )
    expect(letters).toEqual([
      { fromName: SITE_NAME, from: loadServerEnvironment().mail.from, to: [admin.email], subject: TEST_EMAIL_SUBJECT },
    ])
    expect(await eventsOf(admin)).toMatchObject([{ outcome: 'success', target: accountTarget(admin) }])
  })

  it('says the email could not be sent and records the failure when the server refuses it', async () => {
    const admin: User = await createAccount('admin', PURPOSE)
    const response: Response = await whileRefusing(async (): Promise<Response> => await sendAs(admin))
    expect(response.status).toBe(SEE_OTHER)
    expect(response.headers.get('location')).toBe(
      new URL('/admin?test-email=failed', loadServerEnvironment().serverUrl).href,
    )
    expect(await lettersTo(admin.email)).toEqual([])
    expect(await eventsOf(admin)).toMatchObject([{ outcome: 'failure', target: accountTarget(admin) }])
  })

  it.each(['editor', 'user', 'anonymous'] as const)(
    'refuses an account that is %s, and sends nothing',
    async (role) => {
      const response: Response = await callApi({
        method: 'POST',
        path: '/test-email',
        cookie: await sessionCookieFor(role, PURPOSE),
      })
      expect(response.status).toBe(FORBIDDEN)
      expect(response.headers.get('cache-control')).toBe('no-store')
    },
  )
})
