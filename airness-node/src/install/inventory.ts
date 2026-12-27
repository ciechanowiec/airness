// The npm dependency evidence the repository's dependency policies read: every package the node project's
// lockfile resolves, with its version, its declared license, whether a member depends on it directly, whether
// this host installed it, whether the product runs it, and the notice files each such package ships. It judges
// nothing; the policies and the compliance report that read it do.

import { createHash } from 'node:crypto'
import { asRecord, asText, isArray } from '#src/json-shapes'
import type { InstalledPackage } from './installed-packages.js'
import {
  coordinateText,
  isLink,
  type Lockfile,
  productionKeys,
  type ResolvedPackage,
  splitPackageKey,
} from './lockfile.js'
import { packageNotices } from './package-notices.js'
import type { ResolvedSet } from './resolved-set.js'

/** The evidence file the inventory writes beside its result. */
export const INVENTORY_FILE: string = 'dependencies.json'

/** The version of the evidence file's shape. */
const INVENTORY_CONTRACT: number = 3

/** One package of the inventory. */
export interface InventoryEntry {
  readonly name: string
  readonly version: string
  /** The license expression the package declares, empty when it declares none. */
  readonly license: string
  /** Whether a member of the project declares it. */
  readonly direct: boolean
  /** Whether this host installed it; a package limited to other systems is resolved but not installed. */
  readonly installed: boolean
  /** Whether a member's `dependencies` or `optionalDependencies` reach it, so the product runs it. */
  readonly production: boolean
  /** The notice files an installed production package ships, keyed by file name; empty for any other. */
  readonly notices: Readonly<Record<string, string>>
  /** The packages a production package depends on, each as `<name>@<version>`, sorted; empty for any other. */
  readonly requires: readonly string[]
}

/** The evidence file. */
export interface Inventory {
  readonly contract: number
  /** The SHA-256 of the lockfile the packages were read from, which tells an outdated inventory from a current one. */
  readonly lockfile: string
  readonly packages: readonly InventoryEntry[]
}

// `license` is an SPDX expression, or an object in an old manifest; `licenses` is the older list form.
const licenseOf = (manifest: unknown): string => {
  const record: Record<string, unknown> = asRecord(manifest)
  const declared: unknown = record['license']
  if (typeof declared === 'string') {
    return declared
  }
  if (declared !== undefined) {
    return asText(asRecord(declared)['type'])
  }
  const licenses: unknown = record['licenses']
  return (isArray(licenses) ? licenses : [])
    .map((entry: unknown): string => asText(asRecord(entry)['type']))
    .filter((type: string): boolean => type.length > 0)
    .join(' OR ')
}

const byText = (left: string, right: string): number => left.localeCompare(right, 'en')

const coordinateOf = (key: string): string => coordinateText(splitPackageKey(key))

// The coordinates of snapshot keys, which importers and packages depend by, rather than the names they declare, since
// an aliased dependency declares one name and installs another.
const coordinatesOf = (keys: readonly string[]): ReadonlySet<string> =>
  new Set(keys.map((key: string): string => coordinateOf(key)))

// What each package depends on. Two snapshots of one package that differ only in the peers they were resolved with are
// one package here, so its dependencies are the union of theirs, and a link to a workspace member is no package.
const requirementsOf = (lockfile: Lockfile): ReadonlyMap<string, readonly string[]> => {
  const snapshots: readonly (readonly [string, readonly string[]])[] = [...lockfile.edges].map(
    ([key, targets]: readonly [string, readonly string[]]): readonly [string, readonly string[]] => [
      coordinateOf(key),
      targets.filter((target: string): boolean => !isLink(target)),
    ],
  )
  const requiredBy = (coordinate: string): readonly string[] =>
    snapshots
      .filter(([owner]: readonly [string, unknown]): boolean => owner === coordinate)
      .flatMap(([, targets]: readonly [string, readonly string[]]): readonly string[] => targets)
  return new Map(
    snapshots.map(([coordinate]: readonly [string, unknown]): readonly [string, readonly string[]] => [
      coordinate,
      [...coordinatesOf(requiredBy(coordinate))].toSorted(byText),
    ]),
  )
}

/**
 * Every package the lockfile resolves, with the license of its installed manifest and, for a production package, its
 * notice files and what it depends on, and the packages limited to other systems listed as not installed, without a
 * license.
 * @param set the project's resolved set.
 * @returns the packages.
 */
export const inventoriedPackages = (set: ResolvedSet): readonly InventoryEntry[] => {
  const direct: ReadonlySet<string> = coordinatesOf(set.lockfile.roots)
  const production: ReadonlySet<string> = productionKeys(set.lockfile)
  const isProduction = (name: string, version: string): boolean => production.has(`${name}@${version}`)
  const requirements: ReadonlyMap<string, readonly string[]> = requirementsOf(set.lockfile)
  return [
    ...set.installed.map(
      (entry: InstalledPackage): InventoryEntry => ({
        name: entry.name,
        version: entry.version,
        license: licenseOf(entry.manifest),
        direct: direct.has(`${entry.name}@${entry.version}`),
        installed: true,
        production: isProduction(entry.name, entry.version),
        notices: isProduction(entry.name, entry.version) ? packageNotices(entry.directory) : {},
        requires: isProduction(entry.name, entry.version)
          ? (requirements.get(`${entry.name}@${entry.version}`) ?? [])
          : [],
      }),
    ),
    ...set.elsewhere.map(
      (resolved: ResolvedPackage): InventoryEntry => ({
        name: resolved.name,
        version: resolved.version,
        license: '',
        direct: direct.has(`${resolved.name}@${resolved.version}`),
        installed: false,
        production: isProduction(resolved.name, resolved.version),
        notices: {},
        requires: [],
      }),
    ),
  ]
}

/**
 * The inventory of a node project.
 * @param set the project's resolved set.
 * @param lockfile the text of the lockfile the set was read from.
 * @returns the evidence.
 */
export const inventoryOf = (set: ResolvedSet, lockfile: string): Inventory => ({
  contract: INVENTORY_CONTRACT,
  lockfile: createHash('sha256').update(lockfile).digest('hex'),
  packages: inventoriedPackages(set),
})
