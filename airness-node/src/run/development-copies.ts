// The third-party notices name the npm packages a node project depends on in production, so a product may carry a
// package's files only when the package is one of them. A file the product ships that is byte for byte a file of an
// installed package was copied from it, by a build that emits fonts and images as they are or by a script of the
// project's own. When every installed package holding that file is a development-only one, the product ships what
// the notices leave out. Small files are passed over, since unrelated packages share them by chance, and so are a
// package's license, readme and manifest files, whose text a product may carry of its own.
import { createHash } from 'node:crypto'
import { type Dirent, existsSync, readdirSync, readFileSync, statSync } from 'node:fs'
import path from 'node:path'
import { type InstalledPackage, installedPackages } from '#src/install/installed-packages'
import { LOCKFILE, type Lockfile, productionKeys, readLockfile } from '#src/install/lockfile'
import { readText } from '#src/project'
import { NODE_MODULES } from './shipped-licenses.js'

/** The smallest file judged: below it, unrelated packages hold the same bytes by chance. */
const MINIMUM_BYTES: number = 1024

const OWN_DOCUMENT: RegExp =
  /^(?:licen[cs]e|notice|copying|readme|changelog|history|authors|third[-_]?party)(?:[._-].*)?$|^package\.json$/iu

/** One regular file and its size. */
export interface SizedFile {
  readonly file: string
  readonly size: number
}

/** One installed file of a size some shipped file has, with its digest and whether a production package holds it. */
interface Candidate {
  readonly digest: string
  readonly production: boolean
  /** The file within its package, and the package. */
  readonly where: string
}

const entriesOf = (directory: string): readonly Dirent[] => readdirSync(directory, { withFileTypes: true })

/**
 * Every regular file beneath a directory, through no link and into no nested node_modules.
 * @param directory an existing directory.
 * @returns the files with their sizes, in directory order.
 */
export const filesUnder = (directory: string): readonly SizedFile[] =>
  entriesOf(directory).flatMap((entry: Dirent): readonly SizedFile[] => {
    const file: string = path.join(directory, entry.name)
    if (entry.isDirectory()) {
      return entry.name === NODE_MODULES ? [] : filesUnder(file)
    }
    return entry.isFile() ? [{ file, size: statSync(file).size }] : []
  })

const digestOf = (file: string): string => createHash('sha256').update(readFileSync(file)).digest('hex')

/**
 * The packages the product runs, by name and version.
 * @param projectRoot the node project directory.
 * @returns the packages, or undefined when the lockfile is unreadable.
 */
export const productionOf = (projectRoot: string): ReadonlySet<string> | undefined => {
  const text: string | undefined = readText(path.join(projectRoot, LOCKFILE))
  const lockfile: Lockfile | undefined = text === undefined ? undefined : readLockfile(text)
  return lockfile === undefined ? undefined : productionKeys(lockfile)
}

// The installed files of a size some shipped file has, which are few, so each shipped file looks its bytes up in them.
const candidatesOf = (
  installed: readonly InstalledPackage[],
  production: ReadonlySet<string>,
  sizes: ReadonlySet<number>,
): readonly Candidate[] =>
  installed.flatMap((entry: InstalledPackage): readonly Candidate[] => {
    const key: string = `${entry.name}@${entry.version}`
    return filesUnder(entry.directory)
      .filter((file: SizedFile): boolean => sizes.has(file.size) && !OWN_DOCUMENT.test(path.basename(file.file)))
      .map(
        (file: SizedFile): Candidate => ({
          digest: digestOf(file.file),
          production: production.has(key),
          where: `${path.relative(entry.directory, file.file)} of ${key}`,
        }),
      )
  })

// The development package file a shipped file copies, when no production package holds the same bytes.
const developmentSource = (holders: readonly Candidate[]): string | undefined =>
  holders.some((holder: Candidate): boolean => holder.production)
    ? undefined
    : holders.find((holder: Candidate): boolean => !holder.production)?.where

/**
 * Every shipped file that only a development-only package of the node project holds.
 * @param projectRoot the node project directory, whose lockfile and store are read.
 * @param shipped the directories the product carries whole, which need not exist.
 * @returns one finding per such file, in directory order, none when the project's lockfile or store is unreadable.
 */
export const developmentCopies = (projectRoot: string, shipped: readonly string[]): readonly string[] => {
  const files: readonly SizedFile[] = shipped
    .filter((directory: string): boolean => existsSync(directory))
    .flatMap((directory: string): readonly SizedFile[] => filesUnder(directory))
    .filter((file: SizedFile): boolean => file.size >= MINIMUM_BYTES)
  if (files.length === 0) {
    return []
  }
  const production: ReadonlySet<string> | undefined = productionOf(projectRoot)
  const installed: readonly InstalledPackage[] | undefined = installedPackages(projectRoot)
  if (production === undefined || installed === undefined) {
    return []
  }
  const candidates: readonly Candidate[] = candidatesOf(
    installed,
    production,
    new Set(files.map((file: SizedFile): number => file.size)),
  )
  return files.flatMap((file: SizedFile): readonly string[] => {
    const digest: string = digestOf(file.file)
    const source: string | undefined = developmentSource(
      candidates.filter((candidate: Candidate): boolean => candidate.digest === digest),
    )
    return source === undefined
      ? []
      : [
          `${path.relative(projectRoot, file.file)} is byte for byte ${source}, which the node project installs ` +
            'for development only; declare the package in dependencies, so the third-party notices name it',
        ]
  })
}
