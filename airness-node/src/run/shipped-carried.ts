// Which of the packages other packages carry a finished Next.js build ships. The build traces the files its server
// needs, so a carried package it kept lies in the standalone output, or in the trace files of a build that makes none.
// Its bundler also merges carried code into chunks of its own, and a carrier such as Next.js ships bundles that merged
// it before: only a source map names the origin of either. The legal files are read from the installed carrier, since
// the trace keeps few of them.
import { type Dirent, existsSync, readdirSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { filesBeneath } from '#src/file-walk'
import type { ShippedCopy } from '#src/install/carried-evidence'
import { type CarriedPackage, carriedPackages, holderOf } from '#src/install/carried-packages'
import { type InstalledPackage, isStoreEntryOf } from '#src/install/installed-packages'
import { asRecord, asText, isArray } from '#src/json-shapes'
import { readJson } from '#src/project'

/** What a build shipped of the carried packages. */
export interface ShippedCarried {
  readonly packages: readonly ShippedCopy[]
  /** The output directories whose scripts no source map explains, so code merged into them names no origin. */
  readonly unmapped: readonly string[]
}

/** The versions of each installed package, by its name. */
type CarriersByName = ReadonlyMap<string, readonly InstalledPackage[]>

const byNameOf = (carriers: readonly InstalledPackage[]): CarriersByName =>
  new Map(
    [...new Set(carriers.map((carrier: InstalledPackage): string => carrier.name))].map((name: string) => [
      name,
      carriers.filter((carrier: InstalledPackage): boolean => carrier.name === name),
    ]),
  )

const TRACE_SUFFIX: string = '.nft.json'
const MAP_SUFFIX: string = '.map'
const SCRIPT_SUFFIX: string = '.js'
// What a build writes for its server and for the browser, beside caches and the standalone copy of the same files.
const OUTPUT_DIRECTORIES: readonly string[] = ['server', 'static']

const INSTALLED_FILE: RegExp =
  /(?:^|\/)node_modules\/(?:\.pnpm\/(?<entry>[^/]+)\/node_modules\/)?(?<name>(?:@[^/]+\/)?[^/]+)\/(?<file>.+)$/u
const BUNDLED_SOURCE: RegExp = /^webpack:\/\/[^/]*\/(?:\.\/)?(?<file>[^?]+)/u

/** A file of an installed package, named by the package and the path within it. */
interface PackageFile {
  readonly carrier: InstalledPackage
  readonly file: string
}

// The files directly in the build directory, where Next.js keeps the trace of its server.
const filesIn = (directory: string): readonly string[] =>
  readdirSync(directory, { withFileTypes: true })
    .filter((entry: Dirent): boolean => entry.isFile())
    .map((entry: Dirent): string => path.join(directory, entry.name))

const decoded = (source: string): string => {
  try {
    return decodeURIComponent(source)
  } catch {
    return source
  }
}

// The first node_modules of a path is the project's, and a later one belongs to what the package carries.
const packageFilesOf = (location: string, carriers: CarriersByName): readonly PackageFile[] => {
  const groups: Readonly<Record<string, string | undefined>> = INSTALLED_FILE.exec(location)?.groups ?? {}
  const { entry, name = '', file = '' } = groups
  return (carriers.get(name) ?? [])
    .filter((carrier: InstalledPackage): boolean => entry === undefined || isStoreEntryOf(entry, carrier))
    .map((carrier: InstalledPackage): PackageFile => ({ carrier, file }))
}

// The files a trace names, each relative to the trace itself.
const tracedFiles = (trace: string): readonly string[] => {
  const files: unknown = asRecord(readJson(trace))['files']
  return (isArray(files) ? files : []).map((file: unknown): string => asText(file))
}

// Source maps hold megabytes of strict JSON, which the tolerant reader of configuration files takes seconds over.
const readMap = (file: string): unknown => {
  try {
    return existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : undefined
  } catch {
    return undefined
  }
}

const listIn = (record: Readonly<Record<string, unknown>>, field: string): readonly unknown[] => {
  const list: unknown = record[field]
  return isArray(list) ? list : []
}

// A source map holds its sources, or sections with a map each, as Turbopack writes it. The maps are read level by level
// rather than by a call each, since a package can nest them deeper than the stack reaches.
const sourcesByLevel = function* sourcesByLevel(map: unknown): Generator<readonly string[]> {
  // eslint-disable-next-line functional/no-let -- one level confined to this walk, which recursion would risk the stack on
  let level: readonly Record<string, unknown>[] = [asRecord(map)]
  while (level.length > 0) {
    yield level
      .flatMap((each: Record<string, unknown>): readonly unknown[] => listIn(each, 'sources'))
      .map((source: unknown): string => decoded(asText(source)))
    level = level
      .flatMap((each: Record<string, unknown>): readonly unknown[] => listIn(each, 'sections'))
      .map((section: unknown): Record<string, unknown> => asRecord(asRecord(section)['map']))
  }
}

const sourcesOf = (map: unknown): readonly string[] => [...sourcesByLevel(map)].flat()

// A bundle the carrier's publisher built names its sources from the carrier's root, or relative to the bundle.
const carrierSource = (bundle: string, source: string): string =>
  BUNDLED_SOURCE.exec(source)?.groups?.['file'] ?? path.posix.join(path.posix.dirname(bundle), source)

const keyOf = (found: PackageFile): string => `${found.carrier.directory}\0${found.file}`

const distinct = (files: readonly PackageFile[]): readonly PackageFile[] => [
  ...new Map(files.map((found: PackageFile): readonly [string, PackageFile] => [keyOf(found), found])).values(),
]

// What the bundles among some shipped files merged when their publisher built them. A package that ships source maps of
// its own names its own sources there, which merges nothing.
const mergedByPublisher = (
  shipped: readonly PackageFile[],
  carried: readonly CarriedPackage[],
): readonly PackageFile[] =>
  shipped.flatMap(({ carrier, file }: PackageFile): readonly PackageFile[] =>
    sourcesOf(readMap(path.join(carrier.directory, `${file}${MAP_SUFFIX}`)))
      .map((source: string): PackageFile => ({ carrier, file: carrierSource(file, source) }))
      .filter((source: PackageFile): boolean => holderOf(source.file, carried)?.path !== holderOf(file, carried)?.path),
  )

const heldPaths = (files: readonly PackageFile[], carried: readonly CarriedPackage[]): ReadonlySet<string> =>
  new Set(files.map((found: PackageFile): string => holderOf(found.file, carried)?.path ?? ''))

// What one carrier ships of the packages it carries, by the files the build kept and by the files it merged.
const shippedOf = (
  carrier: InstalledPackage,
  kept: readonly PackageFile[],
  bundled: readonly PackageFile[],
): readonly ShippedCopy[] => {
  const isOfCarrier = (found: PackageFile): boolean => found.carrier === carrier
  const own: readonly PackageFile[] = kept.filter((found: PackageFile): boolean => isOfCarrier(found))
  const inside: readonly PackageFile[] = bundled.filter((found: PackageFile): boolean => isOfCarrier(found))
  if (own.length === 0 && inside.length === 0) {
    return []
  }
  const carried: readonly CarriedPackage[] = carriedPackages(carrier)
  const keptPaths: ReadonlySet<string> = heldPaths(own, carried)
  const mergedPaths: ReadonlySet<string> = heldPaths(
    [...inside, ...mergedByPublisher(distinct([...own, ...inside]), carried)],
    carried,
  )
  return carried
    .filter((each: CarriedPackage): boolean => keptPaths.has(each.path) || mergedPaths.has(each.path))
    .map((each: CarriedPackage): ShippedCopy => ({ ...each, merged: mergedPaths.has(each.path) }))
}

// The output directories whose scripts no source map explains, as the browser's are unless the application asks for maps.
const unmappedAmong = (directory: string): readonly string[] =>
  OUTPUT_DIRECTORIES.filter((name: string): boolean => {
    const files: readonly string[] = filesBeneath(path.join(directory, name))
    return (
      files.some((file: string): boolean => file.endsWith(SCRIPT_SUFFIX)) &&
      !files.some((file: string): boolean => file.endsWith(MAP_SUFFIX))
    )
  })

/**
 * The carried packages a finished build ships.
 * @param directory the build directory.
 * @param standalone the standalone output, which can be absent.
 * @param carriers the installed packages the product runs.
 * @returns the packages, each with whether its code also ships inside another file.
 */
export const shippedCarried = (
  directory: string,
  standalone: string,
  carriers: readonly InstalledPackage[],
): ShippedCarried => {
  const output: readonly string[] = OUTPUT_DIRECTORIES.flatMap((name: string): readonly string[] =>
    filesBeneath(path.join(directory, name)).map((file: string): string => path.join(directory, name, file)),
  )
  const kept: readonly string[] = existsSync(standalone)
    ? filesBeneath(standalone)
    : [...filesIn(directory), ...output]
        .filter((file: string): boolean => file.endsWith(TRACE_SUFFIX))
        .flatMap((trace: string): readonly string[] => tracedFiles(trace))
  const maps: readonly string[] = output.filter((file: string): boolean => file.endsWith(MAP_SUFFIX))
  const byName: CarriersByName = byNameOf(carriers)
  const located = (locations: readonly string[]): readonly PackageFile[] =>
    distinct(
      [...new Set(locations)].flatMap((location: string): readonly PackageFile[] => packageFilesOf(location, byName)),
    )
  const files: readonly PackageFile[] = located(kept)
  const bundled: readonly PackageFile[] = located(
    maps.flatMap((map: string): readonly string[] => sourcesOf(readMap(map))),
  )
  return {
    packages: carriers.flatMap((carrier: InstalledPackage): readonly ShippedCopy[] =>
      shippedOf(carrier, files, bundled),
    ),
    unmapped: unmappedAmong(directory),
  }
}
