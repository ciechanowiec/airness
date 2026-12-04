// Sends the signed-in admin a short email at their own address, which proves the application delivers email the way
// it is deployed to send it, such as after a deployment. Nobody else is ever written to, so the request names no
// recipient a caller could choose. Every attempt is recorded in the audit trail, delivered or not, and the browser goes
// back to the dashboard, which says how it went. Anybody but an admin is refused.
import type { Endpoint, PayloadHandler, PayloadRequest } from 'payload'

import { recordAuditEvent } from '@/auth/audit-trail'
import { accountTarget } from '@/lib/audit-event'
import { loadServerEnvironment } from '@/lib/environment'
import { TEST_EMAIL_SUBJECT, TEST_EMAIL_TEXT, type TestEmailOutcome, testEmailLanding } from '@/lib/test-email'
import type { User } from '@/payload-types'
import { redirectWithCookies } from './sign-in-responses'

const FORBIDDEN: number = 403

const sendTo = async (req: PayloadRequest, account: User): Promise<TestEmailOutcome> => {
  try {
    await req.payload.sendEmail({ to: account.email, subject: TEST_EMAIL_SUBJECT, text: TEST_EMAIL_TEXT })
    return 'sent'
  } catch (error: unknown) {
    req.payload.logger.warn({ err: error }, 'A test email was not delivered')
    return 'failed'
  }
}

const testEmail: PayloadHandler = async (req) => {
  const account: User | null = req.user
  if (account?.roles.includes('admin') !== true) {
    return new Response(null, { status: FORBIDDEN, headers: { 'Cache-Control': 'no-store' } })
  }
  const outcome: TestEmailOutcome = await sendTo(req, account)
  await recordAuditEvent(req.payload, {
    action: 'test-email',
    outcome: outcome === 'sent' ? 'success' : 'failure',
    actor: account.email,
    target: accountTarget(account),
  })
  return redirectWithCookies(new URL(testEmailLanding(outcome), loadServerEnvironment().serverUrl).href, [])
}

/** `POST /api/test-email`. */
export const testEmailEndpoint: Endpoint = { path: '/test-email', method: 'post', handler: testEmail }
