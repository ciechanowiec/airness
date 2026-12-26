// The versions the harness's own lockfile resolves for the packages it installs into a project. A project that
// moves to a new harness release refreshes only what the new release's ranges no longer admit, so a package the
// harness's analyzers depend on through a range keeps the version the project's lockfile already held, however far
// the harness has moved past it, and with it any advisory the harness's own lockfile left behind. The harness ships
// these versions in its package, since a packed tarball never carries a lockfile, and the wiring gate compares the
// project's lockfile against them. The lockfile records what each dependent got and never what it asked for, so the
// ranges come from the manifests of the installed packages.
import path from 'node:path'
import { gt, major, prerelease, rcompare, satisfies, valid } from 'semver'
import { HARNESS_PACKAGE } from '#src/harness-packages'
import { asRecord, asText, isArray } from '#src/json-shapes'
import { readJson } from '#src/project'
import type { InstalledPackage } from './installed-packages.js'
import {
  type Coordinate,
  coordinateText,
  type DirectDependency,
  LOCKFILE,
  type Lockfile,
  reachableKeys,
  splitPackageKey,
  targetKey,
} from './lockfile.js'

/** The file under the package's `dist` directory that holds the harness's own resolutions. */
export const RESOLUTIONS_FILE: string = 'harness-resolutions.json'

/** The versions the harness's own lockfile resolves, by package name. */
export type HarnessResolutions = ReadonlyMap<string, readonly string[]>

// Whether a version is a plain release; a prerelease or anything else is never judged stale.
const isRelease = (version: string): boolean => valid(version) !== null && prerelease(version) === null

const byText = (left: string, right: string): number => left.localeCompare(right, 'en')

// The versions of each package, read from the parsed contents of the resolutions file.
const readResolutions = (value: unknown): HarnessResolutions =>
  new Map(
    Object.entries(asRecord(value)).map(([name, list]: readonly [string, unknown]): readonly [string, string[]] => [
      name,
      isArray(list) ? list.map((version: unknown): string => asText(version)) : [],
    ]),
  )

/**
 * The resolutions a harness package ships, which its build writes beside its compiled sources.
 * @param directory the harness package's directory.
 * @returns the versions of each package, or undefined when the package ships none.
 */
export const shippedResolutions = (directory: string): HarnessResolutions | undefined => {
  const value: unknown = readJson(path.join(directory, 'dist', RESOLUTIONS_FILE))
  return value === undefined ? undefined : readResolutions(value)
}

// Every snapshot key the harness package reaches in a project's lockfile, the harness itself included.
const harnessTree = (lockfile: Lockfile): ReadonlySet<string> =>
  reachableKeys(
    lockfile,
    lockfile.roots.filter((key: string): boolean => splitPackageKey(key).name === HARNESS_PACKAGE),
  )

/** What one package under the harness asks for another by. */
interface DependencyRequest {
  /** The coordinate of the package that asks. */
  readonly dependent: string
  /** The ranges its manifest names that admit the version it got; none when it is not installed on this host. */
  readonly ranges: readonly string[]
  /** Whether it asks through a peer dependency, whose version another package or the project provides. */
  readonly isPeer: boolean
}

/** A package behind the harness, with what every dependent under the harness asks for it by. */
interface OutdatedPackage extends Coordinate {
  /** The versions of its major the harness resolves past it, the newest first. */
  readonly newer: readonly string[]
  readonly requests: readonly DependencyRequest[]
}

/** An outdated package an update moves. */
interface StalePackage extends Coordinate {
  /** The version of the harness it is behind. */
  readonly harnessVersion: string
}

// Whether a declaration of the project's own holds a stale version: one that resolves to it and names no range that
// admits the harness's version, as an exact version, a catalog entry and an alias do.
const isHeld = (lockfile: Lockfile, stale: StalePackage): boolean =>
  [...lockfile.importers.values()]
    .flat()
    .some(
      ({ name, version, specifier }: DirectDependency): boolean =>
        coordinateText(splitPackageKey(targetKey(name, version))) === coordinateText(stale) &&
        !satisfies(stale.harnessVersion, specifier),
    )

// The versions of one major the harness resolves that are newer than the project's, the newest first, when the
// project's version is not one of the harness's own.
const newerOf = (version: string, resolved: readonly string[]): readonly string[] =>
  isRelease(version) && !resolved.includes(version)
    ? resolved
        .filter(
          (candidate: string): boolean =>
            isRelease(candidate) && major(candidate) === major(version) && gt(candidate, version),
        )
        .toSorted((left: string, right: string): number => rcompare(left, right))
    : []

// The ranges one block of a manifest asks for a package by, under its own name or an alias, `npm:name@range`.
const rangesIn = (manifest: unknown, block: string, wanted: Coordinate): readonly string[] => {
  const alias: string = `npm:${wanted.name}@`
  return Object.entries(asRecord(asRecord(manifest)[block]))
    .flatMap(([name, value]: readonly [string, unknown]): readonly string[] => {
      const specifier: string = asText(value)
      if (specifier.startsWith(alias)) {
        return [specifier.slice(alias.length)]
      }
      return name === wanted.name ? [specifier] : []
    })
    .filter((range: string): boolean => satisfies(wanted.version, range))
}

const requestOf = (dependent: string, manifest: unknown, wanted: Coordinate): DependencyRequest => {
  const own: readonly string[] = ['dependencies', 'optionalDependencies'].flatMap((block: string): readonly string[] =>
    rangesIn(manifest, block, wanted),
  )
  const peers: readonly string[] = rangesIn(manifest, 'peerDependencies', wanted)
  return own.length === 0 && peers.length > 0
    ? { dependent, ranges: peers, isPeer: true }
    : { dependent, ranges: own, isPeer: false }
}

// Every package under the harness that is behind it.
const outdatedPackages = (
  lockfile: Lockfile,
  resolutions: HarnessResolutions,
  installedPackages: () => readonly InstalledPackage[],
): readonly OutdatedPackage[] => {
  const tree: readonly string[] = [...harnessTree(lockfile)]
  const newerThan = ({ name, version }: Coordinate): readonly string[] => newerOf(version, resolutions.get(name) ?? [])
  const behind: readonly Coordinate[] = [
    ...new Set(tree.map((key: string): string => coordinateText(splitPackageKey(key)))),
  ]
    .sort(byText)
    .map((text: string): Coordinate => splitPackageKey(text))
    .filter((coordinate: Coordinate): boolean => newerThan(coordinate).length > 0)
  if (behind.length === 0) {
    return []
  }
  const manifests: ReadonlyMap<string, unknown> = new Map(
    installedPackages().map((installed: InstalledPackage): readonly [string, unknown] => [
      coordinateText(installed),
      installed.manifest,
    ]),
  )
  return behind.map(
    (wanted: Coordinate): OutdatedPackage => ({
      ...wanted,
      newer: newerThan(wanted),
      requests: tree
        .filter((key: string): boolean =>
          (lockfile.edges.get(key) ?? []).some(
            (target: string): boolean => coordinateText(splitPackageKey(target)) === coordinateText(wanted),
          ),
        )
        .map((key: string): DependencyRequest => {
          const dependent: string = coordinateText(splitPackageKey(key))
          return requestOf(dependent, manifests.get(dependent), wanted)
        }),
    }),
  )
}

// The requests that decide a package's version. A peer request moves nothing while another package under the harness
// provides the version, so it counts only where none does.
const decidingRequests = ({ requests }: OutdatedPackage): readonly DependencyRequest[] => {
  const provided: readonly DependencyRequest[] = requests.filter(
    (request: DependencyRequest): boolean => !request.isPeer,
  )
  return provided.length === 0 ? requests : provided
}

// The newest version the harness resolves that a dependent's range admits.
const admittedVersion = (outdated: OutdatedPackage): string | undefined =>
  outdated.newer.find((candidate: string): boolean =>
    decidingRequests(outdated).some((request: DependencyRequest): boolean =>
      request.ranges.some((range: string): boolean => satisfies(candidate, range)),
    ),
  )

// Adds to the packages known to move the outdated ones a moving dependent asks for, until no more join.
const movable = (outdated: readonly OutdatedPackage[], moving: ReadonlySet<string>): ReadonlySet<string> => {
  const joined: ReadonlySet<string> = new Set([
    ...moving,
    ...outdated
      .filter((entry: OutdatedPackage): boolean =>
        decidingRequests(entry).some((request: DependencyRequest): boolean => moving.has(request.dependent)),
      )
      .map((entry: OutdatedPackage): string => coordinateText(entry)),
  ])
  return joined.size === moving.size ? moving : movable(outdated, joined)
}

const stalePackages = (outdated: readonly OutdatedPackage[]): readonly StalePackage[] => {
  const admitted: ReadonlyMap<string, string> = new Map(
    outdated.flatMap((entry: OutdatedPackage): readonly (readonly [string, string])[] => {
      const version: string | undefined = admittedVersion(entry)
      return version === undefined ? [] : [[coordinateText(entry), version]]
    }),
  )
  const moving: ReadonlySet<string> = movable(outdated, new Set(admitted.keys()))
  return outdated.flatMap((entry: OutdatedPackage): readonly StalePackage[] => {
    const harnessVersion: string | undefined = admitted.get(coordinateText(entry)) ?? entry.newer[0]
    return harnessVersion === undefined || !moving.has(coordinateText(entry))
      ? []
      : [{ name: entry.name, version: entry.version, harnessVersion }]
  })
}

/**
 * The packages a project's lockfile resolves under the harness at a version older than the harness's own lockfile
 * resolves for that major, and that an update can move: the range of a dependent admits a newer version the harness
 * resolves, or a dependent is itself reported, so the findings name it too. Any other version is left out, whether
 * or not its dependents are behind the harness, since no update is known to move it.
 * @param lockfile the project's lockfile.
 * @param resolutions the versions the harness's own lockfile resolves.
 * @param installedPackages reads the packages installed for the project, called only when a version is behind.
 * @returns one finding per stale package, the command that refreshes them, and the declarations the project raises.
 */
export const staleHarnessFindings = (
  lockfile: Lockfile,
  resolutions: HarnessResolutions,
  installedPackages: () => readonly InstalledPackage[],
): readonly string[] => {
  const stale: readonly StalePackage[] = stalePackages(outdatedPackages(lockfile, resolutions, installedPackages))
  if (stale.length === 0) {
    return []
  }
  const refreshed: readonly string[] = [
    ...new Set(
      stale
        .filter((entry: StalePackage): boolean => !isHeld(lockfile, entry))
        .map((entry: StalePackage): string => entry.name),
    ),
  ]
  const raised: readonly string[] = stale
    .filter((entry: StalePackage): boolean => isHeld(lockfile, entry))
    .map((entry: StalePackage): string => `${entry.name} ${entry.harnessVersion}`)
  return [
    ...stale.map(
      ({ name, version, harnessVersion }: StalePackage): string =>
        `${LOCKFILE} resolves ${name} ${version} for ${HARNESS_PACKAGE}, older than the ${harnessVersion} the harness's own ` +
        'lockfile resolves',
    ),
    ...(refreshed.length === 0
      ? []
      : [
          `refresh what ${HARNESS_PACKAGE} installs with pnpm update --lockfile-only ${refreshed.join(' ')}, then run ` +
            'pnpm install',
        ]),
    ...(raised.length === 0
      ? []
      : [
          "raise the project's own declarations, in package.json or the catalog of pnpm-workspace.yaml, which pnpm " +
            `update leaves as they are, to what the harness resolves: ${raised.join(', ')}, then run pnpm install`,
        ]),
  ]
}
