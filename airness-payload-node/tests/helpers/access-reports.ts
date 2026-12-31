// The access declarations and reported permissions the access-boundary specs judge, shared by those specs.
import type { AccessReport } from '@/access-boundary.js'
import { INHERITED_ACCESS_REPORT_MARKER } from '@/payload-defaults.js'
import type { DeclaredAccess } from '@/payload-settings.js'

export const NOTHING_DECLARED: readonly DeclaredAccess[] = []

export const declaring = (entity: string, operation: string): readonly DeclaredAccess[] => [
  { entity, operation, reason: 'the public site reads it' },
]

export const declaringFields = (
  entity: string,
  operation: string,
  fields: readonly string[],
): readonly DeclaredAccess[] => [{ entity, operation, reason: 'the public site reads it', fields }]

// One operation's verdict, in the shape a report carries it.
export type ReportedPermission = NonNullable<AccessReport['collections']>[string][string]

// The two shapes Payload's own sanitisation produces, named for what distinguishes them. An
// unconstrained grant is collapsed to a bare `true`; the object survives only when a `where` clause
// does. A denial is deleted from the response rather than sent as false, which is why absence is the
// third case rather than an edge one.
// Typed as the bare `true` itself, since a constant read from another module keeps its declared type rather than
// the one its value narrows it to.
export const OPEN: Extract<ReportedPermission, true> = true

// The probe's output, whose report follows whatever the plugins printed.
export const printed = (report: unknown): string =>
  `plugin chatter\n${INHERITED_ACCESS_REPORT_MARKER}${JSON.stringify(report)}\n`
