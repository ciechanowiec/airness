// The npm configuration pnpm reads for a node project: the user's `.npmrc`, the project's, and the
// environment, later sources winning. The gates read it for the registry each package comes from and for the
// settings that change what an install does. No gate asks a registry anything, so credentials are left out of account:
// `airness:npm-dependencies` reads the same configuration in Java for the registries it asks.
//
// A value is read as pnpm 12 reads it, which is not as npm does: quotation marks around a whole value are no part of it,
// and a hash or a semicolon after one starts no comment. The Java reader is held to the same cases,
// `npmrc-values.json` and `npmrc-files.json`.
//
// `${NAME}` is expanded in the user's file alone. pnpm refuses a registry address of a project's file that holds one,
// because the file is committed, so a variable in it stays as written and matches no address.
//
// The environment is read as pnpm 12 reads it, which is not as npm does: a setting comes from a
// `pnpm_config_` variable, an underscore in its name read as a dash, and no longer from an `npm_config_` one,
// so `npm_config_registry` changes nothing pnpm does. A scope's registry is read from neither, and the user file is
// named by `pnpm_config_userconfig`, else `npm_config_userconfig`. Reading what pnpm ignores would judge a registry
// pnpm never asked.
import { homedir } from 'node:os'
import path from 'node:path'
import { readText } from '#src/project'
import { isPlainVersion } from './lockfile.js'

/** The registry pnpm uses when nothing names another. */
const DEFAULT_REGISTRY: string = 'https://registry.npmjs.org/'

const PNPM_PREFIX: string = 'pnpm_config_'
const NPM_PREFIX: string = 'npm_config_'
const SCOPE_PREFIX: string = '@'
const COMMENT: RegExp = /^[#;]/u
const BYTE_ORDER_MARK: RegExp = /^\u{FEFF}/u
const INK: RegExp = /\P{White_Space}+/gu
const QUOTED_KEY: RegExp = /^"(?:[^"\\]|\\.)*"/su
const QUOTED: RegExp = /^(?:"[\s\S]*"|'[\s\S]*')$/u
const VARIABLE: RegExp = /\$\{([^}]+)\}/gu

/** The configuration, every key as written in an `.npmrc`. */
export type NpmConfig = ReadonlyMap<string, string>

const expandedFrom =
  (environment: NodeJS.ProcessEnv) =>
  (value: string): string =>
    value.replaceAll(VARIABLE, (_: string, name: string): string => environment[name] ?? '')

// A JSON string is decoded, and any other text is kept as written.
const decoded = (written: string): string => {
  try {
    const value: unknown = JSON.parse(written)
    return typeof value === 'string' ? value : written
  } catch {
    return written
  }
}

// A text without the Unicode white space around it, which is not the set `trim` removes. It is found by what
// is no white space, since an expression for a run of it at the end reads each run inside a line over and over.
const trimmed = (text: string): string => {
  const runs: readonly RegExpExecArray[] = [...text.matchAll(INK)]
  const first: RegExpExecArray | undefined = runs[0]
  const last: RegExpExecArray | undefined = runs.at(-1)
  return first === undefined || last === undefined ? '' : text.slice(first.index, last.index + last[0].length)
}

// A setting's name or value without the quotation marks around the whole of it: a text in double marks is a JSON string,
// which is how npm writes a value holding an equals sign, and one in single marks stands between them.
const unquoted = (written: string): string => {
  const text: string = trimmed(written)
  if (!QUOTED.test(text)) {
    return text
  }
  return text.startsWith("'") ? text.slice(1, -1) : decoded(text)
}

// The key and the value of a line, split at the first equals sign, or at the first after a key that is a JSON string.
const settingOf = (line: string): readonly (readonly [string, string])[] => {
  const end: number = QUOTED_KEY.exec(line)?.[0].length ?? 0
  const at: number = line.indexOf('=', end)
  return at > 0 && (end === 0 || trimmed(line.slice(end, at)) === '')
    ? [[unquoted(line.slice(0, at)), unquoted(line.slice(at + 1))]]
    : []
}

/**
 * Read the lines of one `.npmrc`.
 * @param text the file's text.
 * @param expand what a value is once its variables are expanded; the value as written when left out.
 * @returns each key with its value.
 */
const parseNpmrc = (text: string, expand: (value: string) => string = (value: string): string => value): NpmConfig =>
  new Map(
    text
      .replace(BYTE_ORDER_MARK, '')
      .split('\n')
      .map((line: string): string => trimmed(line))
      .filter((line: string): boolean => !COMMENT.test(line))
      .flatMap((line: string): readonly (readonly [string, string])[] => settingOf(line))
      .map(([key, value]: readonly [string, string]): readonly [string, string] => [key, expand(value)]),
  )

// Every variable whose name starts with a prefix, in any case, with the prefix removed.
const variablesWith = (environment: NodeJS.ProcessEnv, prefix: string): readonly (readonly [string, string])[] =>
  Object.entries(environment)
    .filter(
      ([name, value]: readonly [string, string | undefined]): boolean =>
        name.toLowerCase().startsWith(prefix) && value !== undefined,
    )
    .map(([name, value]: readonly [string, string | undefined]): readonly [string, string] => [
      name.slice(prefix.length),
      String(value),
    ])

const USER_CONFIG: string = 'userconfig'

const userConfigWith = (environment: NodeJS.ProcessEnv, prefix: string): string | undefined =>
  variablesWith(environment, prefix).find(
    ([name]: readonly [string, string]): boolean => name.toLowerCase() === USER_CONFIG,
  )?.[1]

// The settings pnpm reads from the environment, each under the name an `.npmrc` gives it: every `pnpm_config_` setting
// but a scope's registry.
const environmentSettings = (environment: NodeJS.ProcessEnv): readonly (readonly [string, string])[] =>
  variablesWith(environment, PNPM_PREFIX)
    .filter(([name]: readonly [string, string]): boolean => !name.startsWith(SCOPE_PREFIX))
    .map(([name, value]: readonly [string, string]): readonly [string, string] => [
      name.toLowerCase().replaceAll('_', '-'),
      value,
    ])

/**
 * The configuration pnpm reads for a project: the user file, the project file, then the environment.
 * @param projectRoot the node project directory.
 * @param environment the process environment.
 * @returns the merged configuration.
 */
export const npmConfigOf = (projectRoot: string, environment: NodeJS.ProcessEnv = process.env): NpmConfig => {
  const userFile: string =
    userConfigWith(environment, PNPM_PREFIX) ??
    userConfigWith(environment, NPM_PREFIX) ??
    path.join(homedir(), '.npmrc')
  const user: string = readText(userFile) ?? ''
  const project: string = readText(path.join(projectRoot, '.npmrc')) ?? ''
  return new Map([
    ...parseNpmrc(user, expandedFrom(environment)),
    ...parseNpmrc(project),
    ...environmentSettings(environment),
  ])
}

const withSlash = (url: string): string => (url.endsWith('/') ? url : `${url}/`)

/**
 * The registry pnpm fetches a package from: its scope's registry, else the configured one, else npmjs.
 * @param config the configuration.
 * @param name the package name.
 * @returns the registry URL, ending in a slash.
 */
export const registryFor = (config: NpmConfig, name: string): string => {
  const scope: string | undefined = name.startsWith('@') ? name.slice(0, name.indexOf('/')) : undefined
  const scoped: string | undefined = scope === undefined ? undefined : config.get(`${scope}:registry`)
  return withSlash(scoped ?? config.get('registry') ?? DEFAULT_REGISTRY)
}

// An address in the one spelling every equal address shares. pnpm records a tarball as the registry publishes it, which
// can spell the scheme, the host or the port in another way than the configuration does.
const normalized = (address: string): string | undefined => (URL.canParse(address) ? new URL(address).href : undefined)

const isBelow = (address: string, registry: string): boolean => {
  const base: string | undefined = normalized(registry)
  return base !== undefined && (normalized(address)?.startsWith(base) ?? false)
}

/** What the lockfile records of where a package comes from. */
export interface RegistryResolution {
  readonly name: string
  readonly version: string
  readonly source: string
  readonly tarball: string
}

/**
 * Whether a package resolves from the registry configured for it: by name and version, or as a tarball below that
 * registry's URL, which pnpm records for a registry other than the default one. That the tarball is the one the registry
 * publishes for the version is checked by pnpm itself, which `airness:node-projects` lets no project turn off. pnpm
 * checks it only for a package locked by its version, so one locked by an address comes from no registry, even when the
 * address stands below it.
 * @param config the configuration.
 * @param resolved how the lockfile resolves the package.
 * @returns true when a registry serves the package.
 */
export const isFromItsRegistry = (config: NpmConfig, resolved: RegistryResolution): boolean =>
  isPlainVersion(resolved.version) &&
  (resolved.source === 'registry' ||
    (resolved.source === 'tarball' && isBelow(resolved.tarball, registryFor(config, resolved.name))))
