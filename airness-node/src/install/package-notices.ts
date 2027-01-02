// The license, notice and copying files a directory of an installed npm package holds, read as text for the third-party
// notices of the software report: a bounded size, no NUL, and no name that suggests a secret.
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

const README: RegExp = /^readme(?:\.(?:md|markdown))?$/iu
const HEADING: RegExp = /^(?<level>#{1,6})\s+(?<title>\S.*)$/u
const LICENSING: RegExp = /\blicen[cs](?:es?|ing)\b/iu

const levelOf = (line: string): number => HEADING.exec(line)?.groups?.['level']?.length ?? Number.POSITIVE_INFINITY

// The section of a README about licenses, from its heading to the next one of its level or above, quoted as it stands.
const licensingSection = (text: string): string => {
  const lines: readonly string[] = text.split(/\r?\n/u)
  const start: number = lines.findIndex((line: string): boolean =>
    LICENSING.test(HEADING.exec(line)?.groups?.['title'] ?? ''),
  )
  const level: number = levelOf(lines[start] ?? '')
  const following: readonly string[] = lines.slice(start + 1)
  const next: number = following.findIndex((line: string): boolean => levelOf(line) <= level)
  const body: readonly string[] = next === -1 ? following : following.slice(0, next)
  return start === -1 ? '' : [lines[start], ...body].join('\n').trim()
}

// What the README of a package without a legal file says of its licenses. A package that wraps a prebuilt binary often
// names there, and nowhere else, the licenses of the libraries inside it.
const readmeNotice = (directory: string): readonly (readonly [string, string])[] =>
  readdirSync(directory, { withFileTypes: true })
    .filter((entry: Dirent): boolean => entry.isFile() && README.test(entry.name))
    .slice(0, 1)
    .map((entry: Dirent): readonly [string, string] => [
      `${entry.name}, its section on licenses`,
      licensingSection(textOf(path.join(directory, entry.name))),
    ])

/**
 * The notice files at the top level of an installed package, or, where it has none, the section of its README about
 * licenses.
 * @param directory the installed package's directory.
 * @returns each readable text keyed by the name of its file, sorted by name; a file that breaks a rule is left out.
 */
export const packageNotices = (directory: string): Readonly<Record<string, string>> => {
  const files: readonly (readonly [string, string])[] = Object.entries(legalFiles(directory))
  return Object.fromEntries(
    (files.length > 0 ? files : readmeNotice(directory)).filter(
      ([, text]: readonly [string, string]): boolean => text.length > 0,
    ),
  )
}
