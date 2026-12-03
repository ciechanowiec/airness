// The npm packages the Payload layer refuses by name, which its own gate finds in the lockfile beside the generic
// blocklist. The framework-neutral entries (MongoDB drivers, Elastic, Ghostscript wrappers and the rest) are the
// generic layer's; these exist because of Payload: its MongoDB adapter, and the drivers of database servers
// Payload has no adapter for, which a project could reach only to run a second, proprietary database beside its
// own.

/** One refused package, with why it is refused and what to use instead. */
export interface BlockedPackage {
  readonly name: string
  readonly reason: string
  readonly replacement: string
}

const MONGODB_REASON: string =
  'the MongoDB server is SSPL, which is not an open-source licence, and this adapter exists only to reach it'
const PROPRIETARY_DATABASE_REASON: string = 'a proprietary database server, for which Payload has no adapter'

/** The packages the Payload layer refuses. */
const BLOCKED_PACKAGES: readonly BlockedPackage[] = [
  { name: '@payloadcms/db-mongodb', reason: MONGODB_REASON, replacement: '@payloadcms/db-postgres' },
  { name: 'mssql', reason: PROPRIETARY_DATABASE_REASON, replacement: 'pg, through @payloadcms/db-postgres' },
  { name: 'tedious', reason: PROPRIETARY_DATABASE_REASON, replacement: 'pg, through @payloadcms/db-postgres' },
  { name: 'oracledb', reason: PROPRIETARY_DATABASE_REASON, replacement: 'pg, through @payloadcms/db-postgres' },
  { name: 'ibm_db', reason: PROPRIETARY_DATABASE_REASON, replacement: 'pg, through @payloadcms/db-postgres' },
]

/**
 * Every refused package the lockfile resolves.
 * @param resolved the names of the packages the lockfile resolves.
 * @returns one finding per refused package, naming its reason and its replacement.
 */
export const findBlockedPackages = (resolved: readonly string[]): readonly string[] =>
  BLOCKED_PACKAGES.filter((blocked: BlockedPackage): boolean => resolved.includes(blocked.name)).map(
    (blocked: BlockedPackage): string =>
      `${blocked.name} is refused by the Payload layer: ${blocked.reason}. Use ${blocked.replacement} instead, ` +
      'and remove whatever depends on it',
  )
