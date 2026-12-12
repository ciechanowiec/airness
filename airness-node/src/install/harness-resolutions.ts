// The versions the harness's own lockfile resolves for the packages it installs into a project. A project that
// moves to a new harness release refreshes only what the new release's ranges no longer admit, so a package the
// harness's analyzers depend on through a range keeps the version the project's lockfile already held, however far
// the harness has moved past it, and with it any advisory the harness's own lockfile left behind. The harness ships
// these versions in its package, since a packed tarball never carries a lockfile, and the wiring gate compares the
// project's lockfile against them.
import { HARNESS_PACKAGE } from '#src/harness-packages'
import { asRecord, asText, isArray } from '#src/json-shapes'
import { LOCKFILE, type Lockfile, reachableKeys, splitPackageKey } from './lockfile.js'

/** The file under the package's `dist` directory that holds the harness's own resolutions. */
export const RESOLUTIONS_FILE: string = 'harness-resolutions.json'

/** The versions the harness's own lockfile resolves, by package name. */
export type HarnessResolutions = ReadonlyMap<string, readonly string[]>

// A plain release, `major.minor.patch`; a prerelease or anything else is never judged stale.
const RELEASE: RegExp = /^(\d+)\.(\d+)\.(\d+)$/u

const release = (version: string): readonly number[] | undefined => {
  const parts: RegExpExecArray | null = RELEASE.exec(version)
  return parts === null ? undefined : parts.slice(1).map(Number)
}

const byText = (left: string, right: string): number => left.localeCompare(right, 'en')

const compare = (left: readonly number[], right: readonly number[]): number =>
  left.reduce(
    (order: number, part: number, index: number): number => (order === 0 ? part - (right[index] ?? 0) : order),
    0,
  )

/**
 * Read the resolutions the harness package ships.
 * @param value the parsed contents of the resolutions file.
 * @returns the versions of each package.
 */
export const readResolutions = (value: unknown): HarnessResolutions =>
  new Map(
    Object.entries(asRecord(value)).map(([name, list]: readonly [string, unknown]): readonly [string, string[]] => [
      name,
      isArray(list) ? list.map((version: unknown): string => asText(version)) : [],
    ]),
  )

// Every snapshot key the harness package reaches in a project's lockfile, the harness itself included.
const harnessTree = (lockfile: Lockfile): ReadonlySet<string> =>
  reachableKeys(
    lockfile,
    lockfile.roots.filter((key: string): boolean => splitPackageKey(key).name === HARNESS_PACKAGE),
  )

// The newest version of one major the harness resolves, when the project's version is older and not one of them.
const newerOf = (version: string, resolved: readonly string[]): string | undefined => {
  const own: readonly number[] | undefined = release(version)
  if (own === undefined || resolved.includes(version)) {
    return undefined
  }
  const newest: string | undefined = resolved
    .filter((candidate: string): boolean => release(candidate)?.[0] === own[0])
    .sort((left: string, right: string): number => compare(release(right) ?? [], release(left) ?? []))[0]
  return newest !== undefined && compare(release(newest) ?? [], own) > 0 ? newest : undefined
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
  const names: string = [...new Set(stale.map(([name]: readonly [string, string, string]): string => name))].join(' ')
  return [
    ...stale.map(
      ([name, version, newer]: readonly [string, string, string]): string =>
        `${LOCKFILE} resolves ${name} ${version} for ${HARNESS_PACKAGE}, older than the ${newer} the harness's own ` +
        'lockfile resolves',
    ),
    `refresh what ${HARNESS_PACKAGE} installs with pnpm update --lockfile-only ${names}, then run pnpm install`,
  ]
}
