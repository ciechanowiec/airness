// The versions the harness's own lockfile resolves for the packages it installs into a project. A project that
// moves to a new harness release refreshes only what the new release's ranges no longer admit, so a package the
// harness's analyzers depend on through a range keeps the version the project's lockfile already held, however far
// the harness has moved past it, and with it any advisory the harness's own lockfile left behind. The harness ships
// these versions in its package, since a packed tarball never carries a lockfile, and the wiring gate compares the
// project's lockfile against them.
import path from 'node:path'
import { HARNESS_PACKAGE } from '#src/harness-packages'
import { asRecord, asText, isArray } from '#src/json-shapes'
import { readJson } from '#src/project'
import { type DirectDependency, LOCKFILE, type Lockfile, reachableKeys, splitPackageKey } from './lockfile.js'

/** The file under the package's `dist` directory that holds the harness's own resolutions. */
export const RESOLUTIONS_FILE: string = 'harness-resolutions.json'

/** The versions the harness's own lockfile resolves, by package name. */
export type HarnessResolutions = ReadonlyMap<string, readonly string[]>

// A plain release, `major.minor.patch`; a prerelease or anything else is never judged stale.
const RELEASE: RegExp = /^(?<major>\d+)\.(?<minor>\d+)\.(?<patch>\d+)$/u

/** A plain release's numbers. */
interface Release {
  readonly major: number
  readonly minor: number
  readonly patch: number
}

const release = (version: string): Release | undefined => {
  const parts: Record<string, string> | undefined = RELEASE.exec(version)?.groups
  return parts === undefined
    ? undefined
    : { major: Number(parts['major']), minor: Number(parts['minor']), patch: Number(parts['patch']) }
}

const compare = (left: Release, right: Release): number =>
  left.major - right.major || left.minor - right.minor || left.patch - right.patch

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

// The packages a project's own package.json pins exactly, which pnpm update leaves at the pinned version.
const pinnedNames = (lockfile: Lockfile): ReadonlySet<string> =>
  new Set(
    [...lockfile.importers.values()].flatMap((dependencies: readonly DirectDependency[]): readonly string[] =>
      dependencies
        .filter((dependency: DirectDependency): boolean => dependency.specifier === dependency.version)
        .map((dependency: DirectDependency): string => dependency.name),
    ),
  )

// The newest version of one major the harness resolves, when the project's version is older and not one of them.
const newerOf = (version: string, resolved: readonly string[]): string | undefined => {
  const own: Release | undefined = release(version)
  if (own === undefined || resolved.includes(version)) {
    return undefined
  }
  return resolved
    .flatMap((candidate: string): readonly (readonly [string, Release])[] => {
      const parsed: Release | undefined = release(candidate)
      return parsed?.major === own.major && compare(parsed, own) > 0 ? [[candidate, parsed]] : []
    })
    .toSorted((left: readonly [string, Release], right: readonly [string, Release]): number =>
      compare(right[1], left[1]),
    )
    .map(([candidate]: readonly [string, Release]): string => candidate)[0]
}

/**
 * The packages a project's lockfile resolves under the harness at a version older than the harness's own lockfile
 * resolves for that major.
 * @param lockfile the project's lockfile.
 * @param resolutions the versions the harness's own lockfile resolves.
 * @returns one finding per stale package, and the command that refreshes them all.
 */
export const staleHarnessFindings = (lockfile: Lockfile, resolutions: HarnessResolutions): readonly string[] => {
  const stale: readonly (readonly [string, string, string])[] = [
    ...new Set(
      [...harnessTree(lockfile)].map((key: string): string => {
        const { name, version } = splitPackageKey(key)
        return `${name}@${version}`
      }),
    ),
  ]
    .sort(byText)
    .flatMap((coordinate: string): readonly (readonly [string, string, string])[] => {
      const { name, version } = splitPackageKey(coordinate)
      const newer: string | undefined = newerOf(version, resolutions.get(name) ?? [])
      return newer === undefined ? [] : [[name, version, newer]]
    })
  if (stale.length === 0) {
    return []
  }
  const pinned: ReadonlySet<string> = pinnedNames(lockfile)
  const names: readonly string[] = [...new Set(stale.map(([name]: readonly [string, string, string]): string => name))]
  const refreshed: readonly string[] = names.filter((name: string): boolean => !pinned.has(name))
  const raised: ReadonlyMap<string, string> = new Map(
    stale
      .filter(([name]: readonly [string, string, string]): boolean => pinned.has(name))
      .map(([name, , newer]: readonly [string, string, string]): readonly [string, string] => [name, newer]),
  )
  const pins: string = [...raised]
    .map(([name, newer]: readonly [string, string]): string => `${name} ${newer}`)
    .join(', ')
  return [
    ...stale.map(
      ([name, version, newer]: readonly [string, string, string]): string =>
        `${LOCKFILE} resolves ${name} ${version} for ${HARNESS_PACKAGE}, older than the ${newer} the harness's own ` +
        'lockfile resolves',
    ),
    ...(refreshed.length === 0
      ? []
      : [
          `refresh what ${HARNESS_PACKAGE} installs with pnpm update --lockfile-only ${refreshed.join(' ')}, then run ` +
            'pnpm install',
        ]),
    ...(raised.size === 0
      ? []
      : [
          "raise the exact pins of the project's own package.json, which pnpm update leaves as they are, to what the " +
            `harness resolves: ${pins}, then run pnpm install`,
        ]),
  ]
}
