// No directory under a source root holds more authored script files than one directory can cover. A directory
// covers one area, and the files of the more specific areas within it sit in directories beneath it. A file the
// project or a layer names as generated, or as an entry point its framework runs of its own accord, is the
// framework's to place and is not counted: a migrations directory grows by one file a migration.
import path from 'node:path'
import { hasExtension, isWithinSourceRoots, SCRIPT_EXTENSIONS } from '#src/file-roles'
import { matchesAnyGlob } from '#src/source-selection'

const directoryOf = (file: string): string => path.posix.dirname(file)

/** The most authored script files one directory under a source root may hold. */
const DIRECTORY_LIMIT: number = 40

/**
 * The directories under the source roots that hold more authored script files than the limit, one finding each.
 * @param files the member-relative files of the member.
 * @param sourceRoots the member's source roots, its tests among them.
 * @param placed the patterns of the files a framework places: the generated artefacts and the production entries.
 * @returns the findings, in the order of the directories.
 */
export const oversizedDirectoryFindings = (
  files: readonly string[],
  sourceRoots: readonly string[],
  placed: readonly string[],
): readonly string[] => {
  const counted: readonly string[] = files.filter(
    (file: string): boolean =>
      hasExtension(file, SCRIPT_EXTENSIONS) && isWithinSourceRoots(file, sourceRoots) && !matchesAnyGlob(file, placed),
  )
  return [...new Set(counted.map((file: string): string => directoryOf(file)))]
    .map((directory: string): [string, number] => [
      directory,
      counted.filter((file: string): boolean => directoryOf(file) === directory).length,
    ])
    .filter(([, count]: [string, number]): boolean => count > DIRECTORY_LIMIT)
    .toSorted(([first]: [string, number], [second]: [string, number]): number => first.localeCompare(second, 'en'))
    .map(
      ([directory, count]: [string, number]): string =>
        `${directory} holds ${String(count)} source files; split it into directories for the specific areas within it`,
    )
}
