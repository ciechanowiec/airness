// The hooks that write the audit trail. What an event holds is decided in `src/lib/audit-event.ts`; these hooks
// observe the moment each event happens and record it. A sign-in, a refused one, a sign-out through the identity
// provider and a session the provider ended happen outside any Payload operation, so the sign-in endpoints and the
// session strategy record those themselves (`src/auth/audit-trail.ts`).
//
// An event is written through the request it describes, so it joins that request's transaction: a change that is
// rolled back leaves no event claiming it happened. The `audit-events` collection admits the application's own server
// code alone, and the write passes because a Local API call in a hook runs with access overridden unless it says
// otherwise.
import type {
  CollectionAfterChangeHook,
  CollectionAfterDeleteHook,
  CollectionAfterLogoutHook,
  PayloadRequest,
} from 'payload'

import { isSystemRequest } from '@/access/system'
import {
  ANONYMOUS_ACTOR,
  type AuditEventInput,
  accountChanges,
  accountTarget,
  IDENTITY_PROVIDER_ACTOR,
  rolesDetail,
} from '@/lib/audit-event'
import type { User } from '@/payload-types'

/**
 * Write one event into the trail, inside the transaction of the request that caused it.
 * @param req the request the event belongs to.
 * @param event the event.
 */
const recordAuditEvent = async (req: PayloadRequest, event: AuditEventInput): Promise<void> => {
  await req.payload.create({ collection: 'audit-events', data: event, depth: 0, req })
}

const recordIfAny = async (req: PayloadRequest, event: AuditEventInput | undefined): Promise<void> => {
  if (event !== undefined) {
    await recordAuditEvent(req, event)
  }
}

// An account the identity provider created or brought up to date at a sign-in was changed by the provider; any other
// change by whoever is signed in.
const actorOf = (req: PayloadRequest): string => {
  if (req.user !== null) {
    return req.user.email
  }
  return isSystemRequest(req.context) ? IDENTITY_PROVIDER_ACTOR : ANONYMOUS_ACTOR
}

// Payload's own logout, which the admin panel's inactivity timeout runs; the log-out control signs out through the
// identity provider instead, and its endpoint records that.
export const auditLogout: CollectionAfterLogoutHook<User> = async ({ req }) => {
  const actor: string = actorOf(req)
  await recordAuditEvent(req, {
    action: 'logout',
    outcome: 'success',
    actor,
    target: req.user === null ? actor : accountTarget(req.user),
  })
}

interface AccountChange {
  readonly doc: User
  readonly previousDoc: User
  readonly isCreation: boolean
  readonly req: PayloadRequest
}

const accountChangeEvent = ({ doc, previousDoc, isCreation, req }: AccountChange): AuditEventInput | undefined => {
  const base: Pick<AuditEventInput, 'actor' | 'outcome' | 'target'> = {
    actor: actorOf(req),
    outcome: 'success',
    target: accountTarget(doc),
  }
  if (isCreation) {
    return { ...base, action: 'account-created', detail: rolesDetail(doc) }
  }
  const changes: string[] = accountChanges(previousDoc, doc)
  if (changes.length === 0) {
    return undefined
  }
  const action: AuditEventInput['action'] = changes.some((change: string): boolean => change.startsWith('roles:'))
    ? 'roles-changed'
    : 'account-updated'
  return { ...base, action, detail: changes.join('; ') }
}

export const auditAccountChange: CollectionAfterChangeHook<User> = async ({ doc, operation, previousDoc, req }) => {
  await recordIfAny(req, accountChangeEvent({ doc, previousDoc, isCreation: operation === 'create', req }))
  return doc
}

export const auditAccountDeletion: CollectionAfterDeleteHook<User> = async ({ doc, req }) => {
  await recordAuditEvent(req, {
    action: 'account-deleted',
    outcome: 'success',
    actor: actorOf(req),
    target: accountTarget(doc),
  })
  return doc
}
