// The packages an installed npm package carries inside itself. A publisher copies them into its own package, as Next.js
// does under dist/compiled or as bundledDependencies does under node_modules, so the lockfile names none of them. Each
// is a directory beneath the carrier that holds a package.json naming a package, or a legal file of its own, which
// says that other terms than the carrier's apply there.
import path from 'node:path'
import { valid } from 'semver'
import { directoriesBeneath } from '#src/file-walk'
import { asRecord, asText } from '#src/json-shapes'
import { MANIFEST, readJson } from '#src/project'
import type { InstalledPackage } from './installed-packages.js'
import { coordinateText } from './lockfile.js'
import { licenseOf } from './manifest-license.js'
import { legalFiles } from './package-notices.js'

/** One package another package carries. */
export interface CarriedPackage {
  /** The name its package.json states, empty for a directory that holds a legal file alone. */
  readonly name: string
  /** The version its package.json states, empty when it states none. */
  readonly version: string
  /** The license expression its package.json states, empty when it states none. */
  readonly license: string
  /** The package that carries it, as `<name>@<version>`. */
  readonly carrier: string
  /** Its directory within the carrier, with forward slashes. */
  readonly path: string
  /** The legal files directly in its directory, as installed, keyed by file name, an unreadable one with no text. */
  readonly notices: Readonly<Record<string, string>>
}

// What a publisher keeps for its own work: a manifest there describes a test case or a demonstration.
const DEVELOPMENT_DIRECTORY: RegExp =
  /^(?:__tests__|__fixtures__|tests?|specs?|fixtures?|examples?|benchmarks?|playground|demos?)$/iu

/** The package a directory belongs to: the nearest one around it that states a name, or the carrier itself. */
interface Holder {
  readonly name: string
  readonly license: string
  /** Its directory within the carrier, empty for the carrier itself. */
  readonly path: string
  readonly notices: Readonly<Record<string, string>>
}

// The manifest fields that name a file a consumer loads.
const ENTRY_FIELDS: readonly string[] = ['main', 'module', 'browser', 'types', 'typings', 'source', 'react-native']

const isWithin = (directory: string, parent: string): boolean =>
  parent.length === 0 || directory === parent || directory.startsWith(`${parent}/`)

// A stub beside the files it stands for, as the directories of web-streams-polyfill are: every entry it names lies
// outside its own directory, among the files of the package that holds it.
const isStub = (manifest: Readonly<Record<string, unknown>>, relative: string, holder: Holder): boolean => {
  const targets: readonly string[] = ENTRY_FIELDS.map((field: string): string => asText(manifest[field]))
    .filter((entry: string): boolean => entry.length > 0)
    .map((entry: string): string => path.posix.join(relative, entry))
  const license: string = licenseOf(manifest)
  return (
    targets.length > 0 &&
    targets.every(
      (target: string): boolean =>
        !(isWithin(target, relative) || target.startsWith('..')) && isWithin(target, holder.path),
    ) &&
    (license.length === 0 || license === holder.license)
  )
}

// A package splits its own entry points into directories with a manifest each, as dom-helpers/css is, or as sqids does
// under names such as sqids-esm.
const isOwnName = (name: string, relative: string, holder: Holder): boolean => {
  const inside: string = holder.path.length === 0 ? relative : relative.slice(holder.path.length + 1)
  return (
    name === holder.name ||
    name.startsWith(`${holder.name}/`) ||
    name === `${holder.name}-${inside.replaceAll('/', '-')}`
  )
}

const plain = (text: string): string => text.replaceAll(/\s+/gu, ' ').trim()

// A directory that repeats the legal files of the package it belongs to states no terms of its own.
const isRepeated = (notices: Readonly<Record<string, string>>, holder: Holder): boolean => {
  const known: ReadonlySet<string> = new Set(
    Object.values(holder.notices)
      .map((text: string): string => plain(text))
      .filter((text: string): boolean => text.length > 0),
  )
  return Object.values(notices).every((text: string): boolean => known.has(plain(text)))
}

// The name of the package a directory holds, empty for an entry point of the package around it.
const foreignName = (manifest: Readonly<Record<string, unknown>>, relative: string, holder: Holder): string => {
  const stated: string = asText(manifest['name'])
  return isOwnName(stated, relative, holder) ? '' : stated
}

// A carried manifest is no registry's word, so its name and version count only in the form npm publishes them. What is
// left out leaves the package identified by its place, and judged all the same.
const PACKAGE_NAME: RegExp = /^(?:@[\w.!~*'()-]+\/)?[\w.!~*'()-]+$/u

const versionOf = (manifest: Readonly<Record<string, unknown>>): string =>
  valid(asText(manifest['version']), { loose: true }) ?? ''

const carriedAt = (carrier: InstalledPackage, relative: string, holder: Holder): CarriedPackage | undefined => {
  const directory: string = path.join(carrier.directory, relative)
  const manifest: Record<string, unknown> = asRecord(readJson(path.join(directory, MANIFEST)))
  const notices: Readonly<Record<string, string>> = legalFiles(directory)
  const stated: string = foreignName(manifest, relative, holder)
  const name: string = PACKAGE_NAME.test(stated) ? stated : ''
  const isLicensed: boolean = Object.keys(notices).length > 0
  // npm publishes no private package, so one without a legal file is a part of the carrier's own work, as a stub is.
  const isOwnWork: boolean = manifest['private'] === true || isStub(manifest, relative, holder)
  const isCarried: boolean = stated.length > 0 ? isLicensed || !isOwnWork : isLicensed && !isRepeated(notices, holder)
  return isCarried
    ? {
        name,
        version: name.length > 0 ? versionOf(manifest) : '',
        license: licenseOf(manifest),
        carrier: coordinateText(carrier),
        path: relative,
        notices,
      }
    : undefined
}

/**
 * The carried package a file or directory of the carrier belongs to: the deepest one around it, since a carried package
 * can carry others.
 * @param location the path within the carrier.
 * @param carried the packages the carrier carries.
 * @returns the package, or undefined for the carrier's own.
 */
export const holderOf = (location: string, carried: readonly CarriedPackage[]): CarriedPackage | undefined =>
  carried
    .filter((each: CarriedPackage): boolean => location.startsWith(`${each.path}/`))
    .toSorted((left: CarriedPackage, right: CarriedPackage): number => right.path.length - left.path.length)[0]

/**
 * Every package an installed package carries, wherever it keeps it.
 * @param carrier the installed package.
 * @returns the carried packages, sorted by path.
 */
export const carriedPackages = (carrier: InstalledPackage): readonly CarriedPackage[] => {
  const own: Holder = {
    name: carrier.name,
    license: licenseOf(carrier.manifest),
    path: '',
    notices: legalFiles(carrier.directory),
  }
  // The walk names a directory before the ones inside it, so its holder is known by the time it is judged.
  return directoriesBeneath(carrier.directory)
    .reduce<readonly CarriedPackage[]>((found: readonly CarriedPackage[], relative: string) => {
      const holder: Holder =
        holderOf(
          relative,
          found.filter((each: CarriedPackage): boolean => each.name.length > 0),
        ) ?? own
      const carried: CarriedPackage | undefined = carriedAt(carrier, relative, holder)
      return carried === undefined ? found : [...found, carried]
    }, [])
    .toSorted((left: CarriedPackage, right: CarriedPackage): number => left.path.localeCompare(right.path, 'en'))
}

/**
 * Whether a carried package lies where its carrier keeps tests, examples or benchmarks, which no product runs.
 * @param carried the carried package.
 * @returns true for one in such a directory.
 */
export const isDevelopmentCopy = (carried: CarriedPackage): boolean =>
  carried.path.split('/').some((segment: string): boolean => DEVELOPMENT_DIRECTORY.test(segment))
