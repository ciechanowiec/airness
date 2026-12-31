// What a node project's pnpm-lock.yaml resolves: each importer's direct dependencies, and every package
// of the resolved set. The gates that compare versions read the lockfile rather than package.json,
// because a specifier is a request and the lockfile is what pnpm installs.
import { createHash } from 'node:crypto'
import { parse, parseAllDocuments } from 'yaml'
import { asRecord, asText, isRecord } from '#src/json-shapes'

/** The lockfile's name, at the root of the node project. */
export const LOCKFILE: string = 'pnpm-lock.yaml'

/**
 * The digest that tells which lockfile a piece of evidence was read from.
 * @param text the lockfile's text.
 * @returns its SHA-256, in lower-case hexadecimal.
 */
export const lockfileDigest = (text: string): string => createHash('sha256').update(text).digest('hex')

/**
 * The order packages are listed in, the same on every machine whatever its language.
 * @param left one name.
 * @param right the other.
 * @returns a negative number where the first comes first.
 */
export const byText = (left: string, right: string): number => left.localeCompare(right, 'en')

/** The package.json block an importer declares a direct dependency in. */
export type DependencyBlock = 'dependencies' | 'devDependencies' | 'optionalDependencies'

const DEPENDENCY_BLOCKS: readonly DependencyBlock[] = ['dependencies', 'devDependencies', 'optionalDependencies']

// The blocks whose packages the product runs: a development dependency is installed for the build alone.
const PRODUCTION_BLOCKS: readonly DependencyBlock[] = ['dependencies', 'optionalDependencies']

/** One direct dependency of an importer. */
export interface DirectDependency {
  readonly name: string
  /** What the importer's package.json asked for. */
  readonly specifier: string
  /** What pnpm resolved, without the peer suffix: a version, or a protocol such as `link:`. */
  readonly version: string
  /** The block of the importer's package.json that declares it. */
  readonly block: DependencyBlock
}

/** Where pnpm fetched a package from, as its resolution records it. */
type PackageSource = 'registry' | 'tarball' | 'git' | 'directory' | 'unknown'

/** One package of the resolved set. */
export interface ResolvedPackage {
  readonly name: string
  readonly version: string
  /**
   * `registry` for a package fetched from a registry by name, version and integrity; `tarball` for one whose
   * resolution names a URL, which pnpm also writes for a registry other than the default one.
   */
  readonly source: PackageSource
  /** The tarball URL the resolution names, empty when it names none. */
  readonly tarball: string
  /** Whether the package declares the systems it installs on, so a host outside them leaves it out. */
  readonly isPlatformLimited: boolean
}

/** The lockfile, read. */
export interface Lockfile {
  /** Each importer's direct dependencies, keyed by its path relative to the lockfile, `.` for the root. */
  readonly importers: ReadonlyMap<string, readonly DirectDependency[]>
  readonly packages: readonly ResolvedPackage[]
  /** The snapshot keys the importers depend on directly, such as `vitest@5.0.5(@types/node@26.6.5)`. */
  readonly roots: readonly string[]
  /**
   * The snapshot keys the importers depend on directly through their `dependencies` and `optionalDependencies`:
   * where the packages the product runs start.
   */
  readonly productionRoots: readonly string[]
  /** Each snapshot key with the snapshot keys it depends on, optional dependencies included. */
  readonly edges: ReadonlyMap<string, readonly string[]>
  /** Security replacements are judged against the harness catalogue, with their selected graph edges. */
  readonly overrides?: unknown
  /**
   * What the lockfile records of an install-time rewrite: an override, a patch, a package extension or a
   * pnpmfile hook. Each one changes what a resolved name and version contain.
   */
  readonly rewrites: readonly string[]
}

// The top-level sections pnpm writes when an install-time rewrite took part in the resolution.
const REWRITE_SECTIONS: readonly string[] = ['patchedDependencies', 'packageExtensionsChecksum', 'pnpmfileChecksum']

// A snapshot key carries the hash of the patch applied to it, `name@1.0.0(patch_hash=...)`.
const PATCH_MARKER: string = 'patch_hash='

const PLATFORM_FIELDS: readonly string[] = ['os', 'cpu', 'libc']

// A resolved version carries the peers it was resolved with, `5.0.5(@types/node@26.6.5)`.
const withoutPeers = (version: string): string => {
  const peers: number = version.indexOf('(')
  return peers === -1 ? version : version.slice(0, peers)
}

/** One package by name and version, whatever peers it was resolved with. */
export interface Coordinate {
  readonly name: string
  readonly version: string
}

/**
 * The text that names a coordinate.
 * @param coordinate the package's name and version.
 * @returns the `name@version` text.
 */
export const coordinateText = (coordinate: Coordinate): string => `${coordinate.name}@${coordinate.version}`

const PLAIN_VERSION: RegExp = /^\d[\w.+-]*$/u

/**
 * Whether a package's key names a release's version, as opposed to the URL that stands for one in the key of a package
 * declared by its address, or a version behind the name of a registry, such as `corp:1.0.0`.
 * @param version what stands for the version in the key.
 * @returns true for a version alone.
 */
export const isPlainVersion = (version: string): boolean => PLAIN_VERSION.test(version)

/**
 * How a finding names a package: with its version, or by its name alone when a URL, which can hold a credential, stands
 * for the version.
 * @param coordinate the package's name and version.
 * @returns the text.
 */
export const printedCoordinate = (coordinate: Coordinate): string =>
  isPlainVersion(coordinate.version) ? coordinateText(coordinate) : coordinate.name

/**
 * How a finding names what a package resolves to: a version, one of another package such as `next-fork@16.4.6`, or the
 * mere fact of a URL, which can hold a credential.
 * @param version what stands for the version in the lockfile.
 * @returns the text.
 */
export const printedVersion = (version: string): string => (version.includes('://') ? 'a URL' : version)

/**
 * Split a `name@version` key on the first `@` after its first character, since a scoped name starts with one, and the
 * version of a package declared by a URL is that URL, which can hold another.
 * @param key the key, such as `@airness/node@1.0.8`.
 * @returns the name and the version; the version is empty when the key has none.
 */
export const splitPackageKey = (key: string): Coordinate => {
  const plain: string = withoutPeers(key)
  const at: number = plain.indexOf('@', 1)
  return at > 0 ? { name: plain.slice(0, at), version: plain.slice(at + 1) } : { name: plain, version: '' }
}

const directDependencies = (importer: unknown): readonly DirectDependency[] =>
  DEPENDENCY_BLOCKS.flatMap((block: DependencyBlock): readonly DirectDependency[] =>
    Object.entries(asRecord(asRecord(importer)[block])).map(
      ([name, entry]: readonly [string, unknown]): DirectDependency => ({
        name,
        specifier: asText(asRecord(entry)['specifier']),
        version: withoutPeers(asText(asRecord(entry)['version'])),
        block,
      }),
    ),
  )

const sourceOf = (resolution: Record<string, unknown>): PackageSource => {
  if (resolution['type'] === 'git' || typeof resolution['repo'] === 'string') {
    return 'git'
  }
  if (typeof resolution['directory'] === 'string') {
    return 'directory'
  }
  // A resolution of a type this reading does not know, such as a future runtime or binary resolution, is no
  // registry release: classified as its own source, it fails every rule that requires a registry.
  if (resolution['type'] !== undefined) {
    return 'unknown'
  }
  return typeof resolution['tarball'] === 'string' ? 'tarball' : 'registry'
}

const resolvedPackage = (key: string, entry: unknown): ResolvedPackage => {
  const resolution: Record<string, unknown> = asRecord(asRecord(entry)['resolution'])
  return {
    ...splitPackageKey(key),
    source: sourceOf(resolution),
    tarball: asText(resolution['tarball']),
    isPlatformLimited: PLATFORM_FIELDS.some((field: string): boolean => asRecord(entry)[field] !== undefined),
  }
}

const EDGE_BLOCKS: readonly string[] = ['dependencies', 'optionalDependencies']

/**
 * The snapshot key a dependency names. An aliased dependency, `string-width-cjs: string-width@4.2.3`, names the
 * package it installs under the alias, so its value is the key itself. A plain version, and a protocol such as
 * `link:` or a tarball URL that may hold an `@` of its own, follows the dependency's name.
 * @param name the dependency's name, an alias for an aliased dependency.
 * @param value the version the lockfile records for it.
 * @returns the `name@version` snapshot key.
 */
export const targetKey = (name: string, value: string): string => {
  const plain: string = withoutPeers(value)
  const at: number = plain.indexOf('@', 1)
  return at > 0 && !plain.slice(0, at).includes(':') ? value : `${name}@${value}`
}

const edgesOf = (snapshot: unknown): readonly string[] =>
  EDGE_BLOCKS.flatMap((block: string): readonly string[] =>
    Object.entries(asRecord(asRecord(snapshot)[block])).map(([name, version]: readonly [string, unknown]): string =>
      targetKey(name, asText(version)),
    ),
  )

const LINK_MARKER: string = '@link:'

// Each `name@version` key an importer's blocks name, the version as the lockfile writes it, peers included.
const keysIn = (importer: unknown, blocks: readonly DependencyBlock[]): readonly string[] =>
  blocks.flatMap((block: DependencyBlock): readonly string[] =>
    Object.entries(asRecord(asRecord(importer)[block])).map(([name, entry]: readonly [string, unknown]): string =>
      targetKey(name, asText(asRecord(entry)['version'])),
    ),
  )

/**
 * Whether a key names a link to another importer, which no snapshot describes. The link's path may hold an `@` of
 * its own, as `link:packages/@acme/ui` does, so the protocol is found after the name rather than after the last `@`.
 * @param key the `name@version` key.
 * @returns whether the key is a workspace link.
 */
export const isLink = (key: string): boolean => withoutPeers(key).includes(LINK_MARKER)

// An importer's dependency on another importer is a link, which no snapshot describes.
const rootsOf = (importers: Record<string, unknown>): readonly string[] =>
  Object.values(importers).flatMap((importer: unknown): readonly string[] =>
    keysIn(importer, DEPENDENCY_BLOCKS).filter((key: string): boolean => !isLink(key)),
  )

// The production roots: what every importer's production blocks name. Every workspace member is a root, so a
// link from one member to another adds nothing the linked member does not name itself.
const productionRootsOf = (importers: Record<string, unknown>): readonly string[] => [
  ...new Set(
    Object.values(importers).flatMap((importer: unknown): readonly string[] =>
      keysIn(importer, PRODUCTION_BLOCKS).filter((key: string): boolean => !isLink(key)),
    ),
  ),
]

/**
 * The packages the product runs: what the production roots reach through the snapshot edges, each as a
 * `name@version` coordinate without peers. A package reached through a development dependency as well stays
 * in, since the product needs it all the same.
 * @param lockfile the lockfile.
 * @returns the production coordinates.
 */
export const productionKeys = (lockfile: Lockfile): ReadonlySet<string> =>
  new Set(
    [...reachableKeys(lockfile, lockfile.productionRoots)].map((key: string): string =>
      coordinateText(splitPackageKey(key)),
    ),
  )

/**
 * The snapshot keys some starting keys reach through the snapshot edges, the starting keys included.
 * @param lockfile the lockfile.
 * @param starts the snapshot keys to start from.
 * @returns every key reached, peers included.
 */
export const reachableKeys = (lockfile: Lockfile, starts: readonly string[]): ReadonlySet<string> => {
  const visit = (level: readonly string[], seen: ReadonlySet<string>): ReadonlySet<string> => {
    const fresh: readonly string[] = [...new Set(level)].filter((key: string): boolean => !seen.has(key))
    if (fresh.length === 0) {
      return seen
    }
    return visit(
      fresh.flatMap((key: string): readonly string[] => lockfile.edges.get(key) ?? []),
      new Set([...seen, ...fresh]),
    )
  }
  return visit(starts, new Set())
}

const rewritesIn = (document: Record<string, unknown>): readonly string[] => [
  ...REWRITE_SECTIONS.filter((section: string): boolean => document[section] !== undefined).map(
    (section: string): string => `${LOCKFILE} records ${section}`,
  ),
  ...Object.keys(asRecord(document['snapshots']))
    .filter((key: string): boolean => key.includes(PATCH_MARKER))
    .map((key: string): string => `${LOCKFILE} resolves the patched ${splitPackageKey(key).name}`),
]

/**
 * Read a lockfile's text.
 * @param text the contents of pnpm-lock.yaml.
 * @returns the importers and the resolved set, or undefined when the text is no lockfile.
 */
export const readLockfile = (text: string): Lockfile | undefined => {
  const document: unknown = ((): unknown => {
    try {
      return parse(text)
    } catch {
      return undefined
    }
  })()
  if (!(isRecord(document) && isRecord(document['importers']))) {
    return undefined
  }
  return {
    importers: new Map(
      Object.entries(document['importers']).map(
        ([importer, entry]: readonly [string, unknown]): readonly [string, readonly DirectDependency[]] => [
          importer,
          directDependencies(entry),
        ],
      ),
    ),
    packages: Object.entries(asRecord(document['packages'])).map(
      ([key, entry]: readonly [string, unknown]): ResolvedPackage => resolvedPackage(key, entry),
    ),
    roots: rootsOf(document['importers']),
    productionRoots: productionRootsOf(document['importers']),
    edges: new Map(
      Object.entries(asRecord(document['snapshots'])).map(
        ([key, snapshot]: readonly [string, unknown]): readonly [string, readonly string[]] => [key, edgesOf(snapshot)],
      ),
    ),
    rewrites: rewritesIn(document),
    overrides: document['overrides'],
  }
}

/**
 * Why a lockfile's text yields no lockfile, for the finding of a gate that needs one.
 * @param text the contents of pnpm-lock.yaml, or undefined when the project has none.
 * @returns the cause, naming the lockfile.
 */
export const lockfileDefect = (text: string | undefined): string => {
  if (text === undefined) {
    return `${LOCKFILE} is missing; run pnpm install to write it`
  }
  // Unlike parse, parseAllDocuments records a syntax error in the document it occurs in rather than throwing.
  const documents: number = parseAllDocuments(text).length
  return documents > 1
    ? `${LOCKFILE} holds ${String(documents)} YAML documents: pnpm writes a document before the lockfile for ` +
        'configDependencies or a package manager it installs, which the harness refuses; remove them and run pnpm install'
    : `${LOCKFILE} is unreadable: it is no lockfile pnpm wrote; run pnpm install to write it again`
}
