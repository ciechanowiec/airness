// Writes the versions the harness's own lockfile resolves for what it installs into a project, beside the compiled
// sources, so the package ships them: a packed tarball never carries a lockfile, and the wiring gate compares a
// project's lockfile against these. The build runs it after the compiler, from the package's own directory.
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { RESOLUTIONS_FILE } from '#src/install/harness-resolutions'
import { LOCKFILE, type Lockfile, productionKeys, readLockfile, splitPackageKey } from '#src/install/lockfile'
import { writeJson } from '#src/project'

/** One resolved package, by name and version. */
interface Coordinate {
  readonly name: string
  readonly version: string
}

const byText = (left: string, right: string): number => left.localeCompare(right, 'en')

/**
 * What the harness installs into a project, read from its own lockfile: every package its production
 * dependencies reach, with each version the lockfile resolves for it.
 * @param lockfile the harness's own lockfile.
 * @returns the versions of each package, sorted, keyed by name in sorted order.
 */
export const resolutionsOf = (lockfile: Lockfile): Readonly<Record<string, readonly string[]>> => {
  const coordinates: readonly Coordinate[] = [...productionKeys(lockfile)].map(
    (key: string): Coordinate => splitPackageKey(key),
  )
  const names: readonly string[] = [
    ...new Set(coordinates.map((coordinate: Coordinate): string => coordinate.name)),
  ].sort(byText)
  const versionsOf = (name: string): readonly string[] =>
    [
      ...new Set(
        coordinates
          .filter((coordinate: Coordinate): boolean => coordinate.name === name)
          .map((coordinate: Coordinate): string => coordinate.version),
      ),
    ].sort(byText)
  return Object.fromEntries(names.map((name: string): readonly [string, readonly string[]] => [name, versionsOf(name)]))
}

/**
 * Write the resolutions of the package in a directory beside its compiled sources.
 * @param directory the package's directory, holding its lockfile and its `dist` directory.
 */
export const writeResolutions = (directory: string): void => {
  const text: string = readFileSync(path.join(directory, LOCKFILE), 'utf8')
  const lockfile: Lockfile | undefined = readLockfile(text)
  if (lockfile === undefined) {
    throw new Error(`${LOCKFILE} of the harness package is unreadable`)
  }
  writeJson(path.join(directory, 'dist', RESOLUTIONS_FILE), resolutionsOf(lockfile))
}

if (import.meta.main) {
  writeResolutions(process.cwd())
}
