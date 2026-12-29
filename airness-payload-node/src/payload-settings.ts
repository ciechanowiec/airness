// The facts a Payload member may declare under the `airnessPayload` key of its package.json. The node layer's
// settings live under `airness`; these exist only because Payload does, so they belong to this layer. Every
// default is strict: a member that declares nothing grants no permission to a stranger or to every account, keeps no
// upload on the local disk, and the analysis placeholders are the two variables Payload itself requires.
import { readFileSync } from 'node:fs'
import { asRecord, asStringRecord, asText, isArray, readKey } from '@airness/node/json-shapes'

/** The key of package.json a Payload member declares its Payload settings under. */
const PAYLOAD_SETTINGS_KEY: string = 'airnessPayload'

/** The two lists a project declares access in: what a stranger may do, and what every signed-in account may. */
export type AccessList = 'publicAccess' | 'signedInAccess'

/**
 * One permission a project grants a stranger, or every signed-in account, on purpose, with the reason it does.
 *
 * The access-boundary sweep asks the running application what it grants each of the two callers and fails
 * on what it finds. Some grants are the point of the site, so a project records those here and the sweep
 * passes them. An entry missing any field is dropped, which restores the finding rather than widening the
 * sweep.
 */
export interface DeclaredAccess {
  /** The collection or global slug, as Payload itself reports it, or `admin` for the admin panel. */
  readonly entity: string
  /** The operation granted: create, read, update, delete, readVersions or unlock, or `access` to the admin panel. */
  readonly operation: string
  readonly reason: string
  /**
   * The fields of that entity the caller reaches through this operation, each named by the path that
   * reaches it (`sessions.id`, or `layout.priceTable.price` inside a block). `*` stands for the fields of a
   * map Payload collapsed because every one was open. A path ending in `.**` declares that field and every
   * one beneath it.
   */
  readonly fields?: readonly string[]
}

/**
 * One upload collection a project keeps on the server's local disk on purpose, with the reason it does, such as
 * a single server whose upload directory is a persistent, backed-up volume. An entry missing a field is dropped,
 * which restores the finding rather than excusing a collection nobody chose to keep there.
 */
export interface LocalStorage {
  /** The upload collection's slug. */
  readonly collection: string
  readonly reason: string
}

/**
 * One upload collection whose pictures a project stores with the metadata the camera wrote, on purpose, with the
 * reason it does, such as an archive of photographs whose capture data is the point. An entry missing a field is
 * dropped, which restores the finding rather than excusing a collection nobody chose to keep the metadata of.
 */
export interface KeptMetadata {
  /** The upload collection's slug. */
  readonly collection: string
  readonly reason: string
}

/** The Payload settings a gate reads, every field populated. */
export interface PayloadSettings {
  /** The anonymous permissions the project grants on purpose. */
  readonly publicAccess: readonly DeclaredAccess[]
  /** The permissions the project grants every signed-in account on purpose, beyond the anonymous ones. */
  readonly signedInAccess: readonly DeclaredAccess[]
  /** The upload collections the project keeps on the local disk on purpose. */
  readonly localStorage: readonly LocalStorage[]
  /** The upload collections whose pictures the project keeps with their metadata on purpose. */
  readonly keptMetadata: readonly KeptMetadata[]
  /**
   * Placeholder environment for the gates that import the configuration without running the application. A
   * Payload configuration validates `process.env` at module scope, so it cannot load in a bare shell. The
   * values are never connected to; they only let the module evaluate.
   */
  readonly analysisEnv: Readonly<Record<string, string>>
}

// The two variables Payload itself requires of every project, as this package's manifest names them under
// airness.layer.analysisEnvironment for the node gates that import the configuration, such as knip. Inert
// placeholders: no host is contacted and no token is signed with them.
const manifest: unknown = JSON.parse(readFileSync(new URL('../package.json', import.meta.url), 'utf8'))
const layer: unknown = readKey(readKey(manifest, 'airness'), 'layer')
const DEFAULT_ANALYSIS_ENV: Readonly<Record<string, string>> = asStringRecord(
  readKey(readKey(layer, 'analysisEnvironment'), 'defaults'),
)

const asTexts = (raw: unknown): readonly string[] =>
  isArray(raw) ? raw.filter((entry: unknown): entry is string => typeof entry === 'string') : []

// Dropped on any missing field: a granted permission is a decision the project must record, and a
// typo must re-expose the finding rather than excuse a permission nobody chose. A malformed `fields` falls
// back to declaring no field, since the entity-level grant beside it was stated correctly.
const asDeclaredAccess = (raw: unknown): readonly DeclaredAccess[] =>
  isArray(raw)
    ? raw.flatMap((entry: unknown): readonly DeclaredAccess[] => {
        const record: Record<string, unknown> = asRecord(entry)
        const entity: string = asText(record['entity']).trim()
        const operation: string = asText(record['operation']).trim()
        const reason: string = asText(record['reason']).trim()
        return entity.length > 0 && operation.length > 0 && reason.length > 0
          ? [{ entity, operation, reason, fields: asTexts(record['fields']) }]
          : []
      })
    : []

// Both declarations that excuse an upload collection name it and say why, so one reader serves both.
const asCollectionReasons = (raw: unknown): readonly (LocalStorage & KeptMetadata)[] =>
  isArray(raw)
    ? raw.flatMap((entry: unknown): readonly (LocalStorage & KeptMetadata)[] => {
        const record: Record<string, unknown> = asRecord(entry)
        const collection: string = asText(record['collection']).trim()
        const reason: string = asText(record['reason']).trim()
        return collection.length > 0 && reason.length > 0 ? [{ collection, reason }] : []
      })
    : []

/**
 * Read the Payload settings a member declared.
 * @param packageJson the member's parsed package.json.
 * @returns the effective settings.
 */
export const readPayloadSettings = (packageJson: unknown): PayloadSettings => {
  const block: unknown = readKey(packageJson, PAYLOAD_SETTINGS_KEY)
  return {
    publicAccess: asDeclaredAccess(readKey(block, 'publicAccess')),
    signedInAccess: asDeclaredAccess(readKey(block, 'signedInAccess')),
    localStorage: asCollectionReasons(readKey(block, 'localStorage')),
    keptMetadata: asCollectionReasons(readKey(block, 'keptMetadata')),
    analysisEnv: { ...DEFAULT_ANALYSIS_ENV, ...asStringRecord(readKey(block, 'analysisEnv')) },
  }
}
