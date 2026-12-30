// The license, notice and copying files a directory of an installed npm package holds, read as text for the third-party
// notices of the compliance report: a bounded size, no NUL, and no name that suggests a secret.
import { type Dirent, readdirSync, readFileSync } from 'node:fs'
import path from 'node:path'

const MAX_BYTES: number = 262_144

// Such as LICENSE, LICENCE.md, UNLICENSE and LICENSE_FOXIT, and after a prefix MIT-LICENSE.txt and THIRD-PARTY-NOTICES.
const NAME: RegExp = /^(?:(?:un)?licen[cs]es?|copying|notices?)(?:[-_.][a-z0-9]{1,20}){0,5}$/iu
const PREFIX: RegExp = /^(?:mit|bsd|isc|apache|mpl|ofl|a?gpl|lgpl|zlib|cc0|third-party)[-_.]/iu

// A script, a stylesheet or a template named after licenses is no legal file.
const TOOL_WORD: RegExp = /header|template|checker/iu
const CODE_EXTENSIONS: ReadonlySet<string> = new Set(
  'js jsx mjs cjs ts tsx mts cts json map css htm html yml yaml sh py rb tt'
    .split(' ')
    .map((extension: string): string => `.${extension}`),
)

const PRIVATE: RegExp = /key|secret|token|private|password|credential|cert/iu

const STRICT_UTF8: TextDecoder = new TextDecoder('utf-8', { fatal: true })

const isNoticeName = (name: string): boolean =>
  NAME.test(name.replace(PREFIX, '')) &&
  !(TOOL_WORD.test(name) || PRIVATE.test(name) || CODE_EXTENSIONS.has(path.extname(name).toLowerCase()))

// A symbolic link is no regular file of the directory entry, so it is left out with every other kind.
const isCandidate = (entry: Dirent): boolean => entry.isFile() && isNoticeName(entry.name)

// Old license files are often written in Latin-1, which any sequence of bytes is.
const decoded = (bytes: Buffer): string => {
  try {
    return STRICT_UTF8.decode(bytes)
  } catch {
    return bytes.toString('latin1')
  }
}

const textOf = (file: string): string => {
  const bytes: Buffer = readFileSync(file)
  const text: string = bytes.length > MAX_BYTES ? '' : decoded(bytes)
  return text.includes('\0') ? '' : text
}

/**
 * The legal files directly in a directory, with an empty text for one that cannot be read, which its reader must not
 * take for a file that is not there.
 * @param directory the directory.
 * @returns each file's text keyed by its name, sorted by name.
 */
export const legalFiles = (directory: string): Readonly<Record<string, string>> =>
  Object.fromEntries(
    readdirSync(directory, { withFileTypes: true })
      .filter((entry: Dirent): boolean => isCandidate(entry))
      .map((entry: Dirent): readonly [string, string] => [entry.name, textOf(path.join(directory, entry.name))])
      .filter(([, text]: readonly [string, string]): boolean => !text.startsWith('#!'))
      .toSorted((left: readonly [string, string], right: readonly [string, string]): number =>
        left[0].localeCompare(right[0], 'en'),
      ),
  )

/**
 * The notice files at the top level of an installed package.
 * @param directory the installed package's directory.
 * @returns each readable file's text keyed by its name, sorted by name; a file that breaks a rule is left out.
 */
export const packageNotices = (directory: string): Readonly<Record<string, string>> =>
  Object.fromEntries(
    Object.entries(legalFiles(directory)).filter(([, text]: readonly [string, string]): boolean => text.length > 0),
  )
