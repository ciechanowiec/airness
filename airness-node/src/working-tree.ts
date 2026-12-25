import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, lstatSync, readFileSync, readlinkSync } from 'node:fs'
import path from 'node:path'
import { MAX_OUTPUT_BYTES } from './exec.js'

const isLink = (full: string): boolean => lstatSync(full, { throwIfNoEntry: false })?.isSymbolicLink() ?? false

// Whether a directory, or one above it below the root, is a symbolic link.
const isBehindLink = (root: string, directory: string): boolean =>
  directory !== '.' && (isLink(path.join(root, directory)) || isBehindLink(root, path.dirname(directory)))

// The index keeps the files of a directory a link has since replaced until the change is staged, and each still
// resolves, through the link, to a file listed under its own path. Git carries the link and never what is behind it.
const withoutLinked = (root: string, files: readonly string[]): readonly string[] => {
  const linked: ReadonlySet<string> = new Set(
    [...new Set(files.map((file: string): string => path.dirname(file)))].filter((directory: string): boolean =>
      isBehindLink(root, directory),
    ),
  )
  return files.filter((file: string): boolean => !linked.has(path.dirname(file)))
}

/**
 * Enumerate tracked and non-ignored untracked paths on each call, including indexed deletions. A path below a
 * symbolic link is left out.
 */
export const workingTreeFiles = (root: string): readonly string[] =>
  withoutLinked(root, [
    ...new Set(
      execFileSync('git', ['ls-files', '-z', '--cached', '--others', '--exclude-standard'], {
        cwd: root,
        encoding: 'utf8',
        maxBuffer: MAX_OUTPUT_BYTES,
        stdio: ['ignore', 'pipe', 'pipe'],
      })
        .split('\0')
        .filter((file: string): boolean => file !== ''),
    ),
  ]).toSorted((left: string, right: string): number => left.localeCompare(right, 'en'))

/** Analyzer inputs omit absent paths; fingerprints still retain indexed deletions as evidence. */
export const presentWorkingTreeFiles = (root: string): readonly string[] =>
  workingTreeFiles(root).filter((file: string): boolean => existsSync(path.join(root, file)))

const fileState = (root: string, file: string): readonly (string | number)[] => {
  const full: string = path.join(root, file)
  const stat: ReturnType<typeof lstatSync> | undefined = lstatSync(full, {
    throwIfNoEntry: false,
  })
  if (stat === undefined) {
    return [file, 'absent']
  }
  if (stat.isSymbolicLink()) {
    return [file, 'symlink', readlinkSync(full)]
  }
  return stat.isFile()
    ? [file, 'file', stat.mode, createHash('sha256').update(readFileSync(full)).digest('hex')]
    : [file, 'directory']
}

/** Fingerprint paths, file kinds, modes, and bytes without following symbolic links. */
export const workingTreeFingerprint = (root: string): string =>
  createHash('sha256')
    .update(
      JSON.stringify(workingTreeFiles(root).map((file: string): readonly (string | number)[] => fileState(root, file))),
    )
    .digest('hex')

/**
 * The untracked paths Git ignores under the root, a directory named once with its trailing slash rather than
 * file by file. A commit never carries them, so an analyzer that walks the directory itself, rather than reading
 * the files a commit would carry, passes over them: build output such as a static site a server builds before a
 * later gate runs. Outside a repository nothing is known to be ignored, so nothing is passed over.
 * @param root the directory whose ignored paths to list, which the paths are relative to.
 * @returns the ignored paths, sorted.
 */
export const ignoredWorkingTreePaths = (root: string): readonly string[] => {
  try {
    return execFileSync('git', ['ls-files', '-z', '--others', '--ignored', '--exclude-standard', '--directory'], {
      cwd: root,
      encoding: 'utf8',
      maxBuffer: MAX_OUTPUT_BYTES,
      stdio: ['ignore', 'pipe', 'pipe'],
    })
      .split('\0')
      .filter((file: string): boolean => file !== '')
      .toSorted((left: string, right: string): number => left.localeCompare(right, 'en'))
  } catch {
    return []
  }
}

/** Untracked inputs participate in a delta just as staged and committed inputs do. */
export const untrackedWorkingTreeFiles = (root: string): readonly string[] =>
  execFileSync('git', ['ls-files', '-z', '--others', '--exclude-standard'], {
    cwd: root,
    encoding: 'utf8',
    stdio: ['ignore', 'pipe', 'pipe'],
  })
    .split('\0')
    .filter((file: string): boolean => file.length > 0)
