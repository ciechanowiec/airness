// The events the endpoints and the session strategy record themselves: a sign-in, a refused one, a sign-out, a session
// the identity provider ended, and a test email. They happen outside any Payload operation, so no hook observes them.
//
// The write states `overrideAccess: false` and carries the system context, which the audit trail admits alone.
import type { Payload } from 'payload'

import { systemContext } from '@/access/system'
import type { AuditEventInput } from '@/lib/audit-event'

/**
 * Write one event into the audit trail.
 * @param payload - the Payload instance.
 * @param event - the event.
 */
export const recordAuditEvent = async (payload: Payload, event: AuditEventInput): Promise<void> => {
  await payload.create({
    collection: 'audit-events',
    data: event,
    depth: 0,
    overrideAccess: false,
    context: systemContext(),
  })
}
