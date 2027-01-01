// Compare what Payload grants a caller, a stranger or a signed-in account, with explicit entity and field
// declarations, including stale exceptions.
import { type ConfiguredField, type ConfiguredFields, PATH_SEPARATOR } from './configured-fields.js'
import { COLLECTION_OPERATIONS, READ_VERSIONS_OPERATION, UNLOCK_OPERATION } from './payload-defaults.js'
import type { AccessList, DeclaredAccess } from './payload-settings.js'

/**
 * One operation's verdict as Payload sends it: `true` for an unconstrained grant, `{ permission: true,
 * where }` for a constrained one, and absent for a denial, which Payload deletes from the response.
 */
type ReportedPermission = boolean | { readonly permission?: boolean; readonly where?: unknown }

/**
 * A `fields` map as Payload sends it, or the bare `true` its sanitisation collapses a fully permitted
 * one to - which says every field without naming one, and so cannot be enumerated.
 */
type ReportedFields = boolean | Readonly<Record<string, ReportedEntity | boolean>>

/**
 * One entity's operations and, beside them, the per-field map Payload reports for it.
 *
 * A field is reported in exactly the shape an entity is - its own operations, and its own `fields` when
 * it is an array or a group - so one type describes both and the walk over them is the same walk. A
 * field that permits everything it can be asked, beneath it too, is collapsed to a bare `true`. A blocks
 * field reports, beside its operations, each of its blocks by slug in the same shape again.
 */
interface ReportedEntity {
  readonly fields?: ReportedFields
  readonly blocks?: ReportedFields
  readonly [operation: string]: ReportedFields | ReportedPermission | undefined
}

/** The body of `/api/access`, read for the operations and the fields beneath them. */
export interface AccessReport {
  /** What the admin rule answered, passed on as it is, so anything but a falsy answer opens the panel. */
  readonly canAccessAdmin?: unknown
  readonly collections?: Readonly<Record<string, ReportedEntity>>
  readonly globals?: Readonly<Record<string, ReportedEntity>>
}

// Read as a report whenever it is an object: every field is optional, and a field of an unexpected shape grants
// nothing in the walk below rather than hiding a grant.
const isAccessReport = (raw: unknown): raw is AccessReport => typeof raw === 'object' && raw !== null

/**
 * Read the body `/api/access` answered with as a report.
 * @param raw the parsed body.
 * @returns the report; an answer that is no object reports no grant, and the admin check then reads it as closed.
 */
export const accessReportOf = (raw: unknown): AccessReport => (isAccessReport(raw) ? raw : {})

/** One permission the running application actually grants, on an entity or on one field of it. */
export interface Granted {
  readonly entity: string
  readonly operation: string
  readonly field?: string
  /** The `*` that stands for the field too, where Payload collapsed the map the field lies in. */
  readonly wildcard?: string
}

/**
 * A write is never a default a project should be able to reach by accident: Payload grants none of these
 * to an anonymous caller unless the project's own rule says so, and grants a signed-in one whatever a rule
 * asking only for a user lets through. `read` is judged too, but it is the one a public site legitimately
 * grants, which is what `publicAccess` exists to record.
 *
 * `readVersions` and `unlock` are judged for the reason `payload-defaults` demands they be decided at
 * all. A version is the whole document, so a read narrowed to an audience is undone by asking for a
 * version instead - and `readVersions: theSameHelperAsRead` reads as obviously right while handing a
 * stranger everything the helper's filter was written to keep back. `unlock` clears the lockout an
 * attempt cap just set. Payload reports both beside the four, and both were passing unlooked-at.
 *
 * Composed from the lists `payload-defaults.ts` already declares rather than restated here, so the two
 * halves of the harness cannot drift into disagreeing about what an operation is called.
 */
const JUDGED_OPERATIONS: readonly string[] = [...COLLECTION_OPERATIONS, READ_VERSIONS_OPERATION, UNLOCK_OPERATION]

/** The operations Payload asks a field about; a delete, a version read and an unlock concern the document whole. */
const FIELD_OPERATIONS: ReadonlySet<string> = new Set<string>(['create', 'read', 'update'])

/** The path standing in for a `fields` map Payload collapsed, which grants every field at once. */
const EVERY_FIELD: string = '*'

/** Whether Payload reported this operation as permitted, in either of the two shapes it sends. */
const isPermitted = (permission: ReportedFields | ReportedPermission | undefined): boolean => {
  if (permission === undefined || typeof permission === 'boolean') {
    return permission === true
  }
  // Both remaining shapes carry an index signature or an optional `permission`, so both are readable
  // through one accessor rather than through a guard that would have to tell them apart by a key a
  // field could legitimately be named.
  const constrained: { readonly permission?: unknown } = permission
  return constrained.permission === true
}

/**
 * The collection Payload adds to every configuration for the panel preferences of each account. Its read rule is
 * Payload's own, admits every request that carries a user and no other, and has no override a project could set.
 */
const PREFERENCES_COLLECTION: string = 'payload-preferences'

/**
 * Whether Payload knew the caller a report was made for. The report proves it itself, so the proof needs no second
 * request and holds however the application signs its accounts in: a sign-in that failed, or a session that ended,
 * leaves the preferences closed.
 * @param report the body of `/api/access`.
 * @returns true for a report made for a signed-in account.
 */
export const isSignedIn = (report: AccessReport): boolean =>
  isPermitted(report.collections?.[PREFERENCES_COLLECTION]?.['read'])

/**
 * The collections Payload opens to every signed-in account by rules no project can change, and which expose nothing:
 * the preferences, which an account reads and writes for itself alone, and the migration ledger, which has neither a
 * REST endpoint nor a GraphQL surface. The document locks are not among them: Payload lets every account of the admin
 * collection read, forge and remove the locks of any other, which an account that edits nothing has no business doing.
 */
const BOOKKEEPING_COLLECTIONS: ReadonlySet<string> = new Set<string>([PREFERENCES_COLLECTION, 'payload-migrations'])

/**
 * A signed-in account's report without Payload's own bookkeeping, which leaves what the project decides. A stranger's
 * report is judged whole, because Payload opens none of it to one.
 * @param report the body of `/api/access` for a signed-in account.
 * @returns the report to compare with the declarations.
 */
export const withoutBookkeeping = (report: AccessReport): AccessReport => ({
  ...report,
  collections: Object.fromEntries(
    Object.entries(report.collections ?? {}).filter(
      ([slug]: readonly [string, ReportedEntity]): boolean => !BOOKKEEPING_COLLECTIONS.has(slug),
    ),
  ),
})

/** What the walk over one entity's report asks: one operation, and the field paths its configuration holds. */
interface Asked {
  readonly operation: string
  readonly named: readonly string[]
}

/** One field path the walk reached, and the `*` that stands for it too where Payload collapsed the map around it. */
interface Reached {
  readonly path: string
  readonly wildcard?: string
}

/**
 * The paths a map of the report leads to, each entry read by the caller's own reader. A map Payload collapsed to a
 * bare `true` names every path the configuration holds in it, and `*` alone where the configuration is not known.
 * @param reported the map.
 * @param asked what the walk asks.
 * @param prefix what the path of an entry opens with.
 * @param pathsOf the paths of one entry, given its own path.
 * @returns the paths, in report order.
 */
const pathsIn = (
  reported: ReportedFields | undefined,
  asked: Asked,
  prefix: string,
  pathsOf: (entry: ReportedEntity | boolean, path: string) => readonly Reached[],
): readonly Reached[] => {
  if (reported === undefined || reported === false) {
    return []
  }
  if (reported === true) {
    const wildcard: string = `${prefix}${EVERY_FIELD}`
    const within: readonly string[] = asked.named.filter((known: string): boolean => known.startsWith(prefix))
    return within.length === 0 ? [{ path: wildcard }] : within.map((path: string): Reached => ({ path, wildcard }))
  }
  return Object.entries(reported).flatMap(
    ([name, entry]: readonly [string, ReportedEntity | boolean]): readonly Reached[] =>
      pathsOf(entry, `${prefix}${name}`),
  )
}

/**
 * Every field path one operation reaches, joined as Payload nests them.
 *
 * Recursive because an array or group field carries a `fields` map of its own, so a leaf is named by
 * the path that reaches it (`playerFleet.shipKind`) rather than by its own name alone, which would
 * collide between two arrays sharing a field name. A field of a block is named by the blocks field, the
 * block's slug and its own name (`layout.priceTable.margin`). A field collapsed to a bare `true` permits
 * every operation there and beneath it, so it is named with every path the configuration holds beneath
 * it, which the report no longer says. A field beneath a closed one is still named: Payload asks a rule
 * here without a document, so one that reads the document may answer closed and open the field for some.
 */
const fieldPathsFor = (fields: ReportedFields | undefined, asked: Asked, prefix: string): readonly Reached[] =>
  pathsIn(fields, asked, prefix, (field: ReportedEntity | boolean, path: string): readonly Reached[] => {
    const beneath: string = `${path}${PATH_SEPARATOR}`
    if (typeof field === 'boolean') {
      return [path, ...asked.named.filter((known: string): boolean => known.startsWith(beneath))]
        .filter((): boolean => field)
        .map((known: string): Reached => ({ path: known }))
    }
    return [
      ...(isPermitted(field[asked.operation]) ? [{ path }] : []),
      ...fieldPathsFor(field.fields, asked, beneath),
      ...blockPathsFor(field.blocks, asked, beneath),
    ]
  })

/**
 * Every field path one operation reaches inside the blocks of a field. The block itself is not named: it has no
 * rule and answers as its field does.
 */
const blockPathsFor = (blocks: ReportedFields | undefined, asked: Asked, prefix: string): readonly Reached[] =>
  pathsIn(blocks, asked, prefix, (block: ReportedEntity | boolean, path: string): readonly Reached[] =>
    fieldPathsFor(typeof block === 'boolean' ? block : block.fields, asked, `${path}${PATH_SEPARATOR}`),
  )

const grantsForOperation = (entity: string, permissions: ReportedEntity, asked: Asked): readonly Granted[] => [
  { entity, operation: asked.operation },
  ...(FIELD_OPERATIONS.has(asked.operation) ? fieldPathsFor(permissions.fields, asked, '') : []).map(
    ({ path, ...wildcard }: Reached): Granted => ({ entity, operation: asked.operation, field: path, ...wildcard }),
  ),
]

// The field map is walked only for an operation the ENTITY grants, and that is a correctness rule
// rather than a saving. Payload reports a field's verdict whether or not the operation carrying it is
// reachable: an auth collection that denies `read` to a stranger still lists fields carrying
// `read: true`, because the field rule genuinely says yes and the collection rule is what stops the
// caller. Judging those would name permissions nobody holds, and a project cannot close a finding that
// describes no exposure - so it would close it by declaring it, which teaches exactly the wrong habit.
const grantsForEntity = (
  entity: string,
  permissions: ReportedEntity,
  configured: ConfiguredFields,
): readonly Granted[] => {
  const named: readonly string[] = (configured[entity] ?? []).map((field: ConfiguredField): string => field.path)
  return JUDGED_OPERATIONS.filter((operation: string): boolean => isPermitted(permissions[operation])).flatMap(
    (operation: string): readonly Granted[] => grantsForOperation(entity, permissions, { operation, named }),
  )
}

const grantsIn = (
  entities: Readonly<Record<string, ReportedEntity>>,
  configured: ConfiguredFields,
): readonly Granted[] =>
  Object.entries(entities).flatMap(([entity, permissions]: readonly [string, ReportedEntity]): readonly Granted[] =>
    grantsForEntity(entity, permissions, configured),
  )

/** Admission to the admin panel, which the report states beside the entities and an entry declares as one of them. */
const ADMIN_PANEL: Granted = { entity: 'admin', operation: 'access' }

/** Every permission an access report grants, across collections, globals and the admin panel alike. */
const grantedPermissions = (report: AccessReport, configured: ConfiguredFields): readonly Granted[] => [
  ...grantsIn(report.collections ?? {}, configured),
  ...grantsIn(report.globals ?? {}, configured),
  ...[ADMIN_PANEL].filter((): boolean => Boolean(report.canAccessAdmin)),
]

/** How one grant is named, both in a report and in the entry that would declare it. */
const describeGrant = (granted: Granted): string =>
  granted.field === undefined
    ? `${granted.entity}.${granted.operation}`
    : `${granted.entity}.${granted.operation}${PATH_SEPARATOR}${granted.field}`

// Payload lets a UI control share its name with the field it shows, and that field holds data.
const isDataless = (granted: Granted, configured: ConfiguredFields): boolean =>
  granted.field !== undefined &&
  (configured[granted.entity] ?? []).some((field: ConfiguredField): boolean => field.path === granted.field) &&
  (configured[granted.entity] ?? []).every(
    (field: ConfiguredField): boolean => field.isDataless || field.path !== granted.field,
  )

/**
 * Every permission the report grants over something the configuration actually stores.
 * @param report the body of `/api/access` for the caller.
 * @param configured the fields of the built configuration, from `configuredFieldsIn`.
 * @returns the grants, in report order.
 */
export const dataBearingGrants = (report: AccessReport, configured: ConfiguredFields): readonly Granted[] =>
  grantedPermissions(report, configured).filter((granted: Granted): boolean => !isDataless(granted, configured))

// A field is matched by name and never by a wildcard the project could write for itself. An entry
// listing `*` covers only the fields of a map Payload itself collapsed, where every field is open and the
// declaration is therefore exact rather than blanket. It covers a field added to that map later as well, so the
// fields are named singly in a finding, and may be in an entry.
//
// The ONE pattern a project may write is a trailing `.**` on a non-empty, star-free prefix: `sizes.**`
// names the field and everything beneath it - `sizes`, `sizes.thumbnail.url`, and a `sizes.*` Payload
// collapsed. An upload collection with eight renditions reports fifty-seven paths under `sizes`, and a
// list that long is a list nobody rereads, which defeats the declaration it exists to be. The trade is
// stated rather than hidden: a field added under that one later is covered by the same declaration.
// Every other spelling - `**` alone, `**` mid-path, `*` under a prefix - is a literal name, and a
// literal Payload never reports covers nothing, which fails in the safe direction. A top-level field
// therefore still has to be named one by one.
const SUBTREE_DECLARATION: RegExp = /^([^*]+)\.\*\*$/

/**
 * Whether a declared field is a subtree, which covers what lies beneath the field too.
 * @param declared the field as an entry writes it.
 * @returns true for a path that ends in `.**`.
 */
export const isSubtreeDeclaration = (declared: string): boolean => SUBTREE_DECLARATION.test(declared)

const coversPath = (declared: string, field: string): boolean => {
  const prefix: string | undefined = SUBTREE_DECLARATION.exec(declared)?.[1]
  return prefix === undefined ? declared === field : field === prefix || field.startsWith(`${prefix}${PATH_SEPARATOR}`)
}

const coversGrant = (declared: string, granted: Granted): boolean =>
  declared === granted.wildcard || (granted.field !== undefined && coversPath(declared, granted.field))

const coversField = (entry: DeclaredAccess, granted: Granted): boolean =>
  (entry.fields ?? []).some((declared: string): boolean => coversGrant(declared, granted))

const isDeclared = (granted: Granted, declared: readonly DeclaredAccess[]): boolean =>
  declared.some((entry: DeclaredAccess): boolean => {
    return (
      entry.entity === granted.entity &&
      entry.operation === granted.operation &&
      (granted.field === undefined || coversField(entry, granted))
    )
  })

/**
 * The fields one entry covers among those the running application grants.
 * @param grants what the application grants, from `dataBearingGrants`.
 * @param entry the entry.
 * @returns the path of each field, in report order and without repeats.
 */
export const coveredFields = (grants: readonly Granted[], entry: DeclaredAccess): readonly string[] => [
  ...new Set(
    grants
      .filter((granted: Granted): boolean => isDeclared(granted, [entry]))
      .flatMap((granted: Granted): readonly string[] => (granted.field === undefined ? [] : [granted.field])),
  ),
]

/**
 * The grants the running application makes to a caller that the project has not recorded. Empty is
 * the only passing answer: a project that declares nothing is judged most strictly, and a declaration
 * narrows nothing else.
 * @param report the body of `/api/access` for the caller.
 * @param declared the entries that cover the caller: `publicAccess` for a stranger, and `signedInAccess`
 * beside it for a signed-in account.
 * @param configured the fields of the built configuration, from `configuredFieldsIn`. Defaulted to none, which
 * judges every reported path and names nothing beneath a field the report collapsed.
 * @returns one finding per undeclared grant, in report order.
 */
export const undeclaredGrants = (
  report: AccessReport,
  declared: readonly DeclaredAccess[],
  configured: ConfiguredFields = {},
): readonly string[] =>
  dataBearingGrants(report, configured)
    .filter((granted: Granted): boolean => !isDeclared(granted, declared))
    .map((granted: Granted): string => describeGrant(granted))

const isGranted = (entry: DeclaredAccess, granted: readonly Granted[]): boolean =>
  granted.some((grant: Granted): boolean => grant.entity === entry.entity && grant.operation === entry.operation)

const isCovering = (entry: DeclaredAccess, declared: string, granted: readonly Granted[]): boolean =>
  granted.some(
    (grant: Granted): boolean =>
      grant.entity === entry.entity && grant.operation === entry.operation && coversGrant(declared, grant),
  )

const describeDeclaration = (entry: DeclaredAccess, field?: string): string =>
  describeGrant({
    entity: entry.entity,
    operation: entry.operation,
    ...(field !== undefined && { field }),
  })

const NO_MATCHING_GRANT: string = 'covers no grant the application makes'

/**
 * Every declaration of one list the running application does not bear out: an entity and operation
 * it grants nobody, or a field path under a granted operation that no reported field matches.
 *
 * The mirror of `undeclaredGrants`, and the access-boundary twin of an exclusion that excludes nothing:
 * a declaration matching no grant records a decision with no effect, outlives the field it was written
 * for, and covers that field the day it is exposed again without anyone being asked. A `.**` subtree
 * counts as borne out while the field or anything beneath it is granted, which keeps the trade that
 * form makes; a subtree under which nothing is granted is a misspelling like any other.
 * @param report the body of `/api/access` for the caller the list is about.
 * @param declared the entries of the list.
 * @param configured the fields of the built configuration, from `configuredFieldsIn`. A declaration naming one
 * with nothing stored behind it is therefore reported stale and can be removed.
 * @param list the list the entries stand in, which a finding names.
 * @returns one finding per stale entry or field, in declaration order.
 */
export const staleDeclarations = (
  report: AccessReport,
  declared: readonly DeclaredAccess[],
  configured: ConfiguredFields = {},
  list: AccessList = 'publicAccess',
): readonly string[] => {
  const granted: readonly Granted[] = dataBearingGrants(report, configured)
  return declared.flatMap((entry: DeclaredAccess): readonly string[] => {
    if (!isGranted(entry, granted)) {
      return [
        `${list} entry "${describeDeclaration(entry)}" ${NO_MATCHING_GRANT}; the access rule ` +
          'was closed or the entity renamed, so remove the entry',
      ]
    }
    return (entry.fields ?? [])
      .filter((field: string): boolean => !isCovering(entry, field, granted))
      .map(
        (field: string): string =>
          `${list} entry "${describeDeclaration(entry, field)}" ${NO_MATCHING_GRANT}; the field ` +
          'was renamed, hidden or misspelt, so correct or remove it',
      )
  })
}
