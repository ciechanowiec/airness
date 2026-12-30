// The evidence of the packages other packages carry, which the Java side joins to the npm inventory and to the npm bill
// of materials, so that the license check, the notices and both bills name the same ones. The inventory gate writes it
// for every member whose product is known from what it depends on. What a Next.js application ships is known only from
// its production build, so such a member stays pending until the build gate records what its build kept.
import path from 'node:path'
import { isNextApp } from '#src/facets'
import { asRecord, asText, isArray, isRecord } from '#src/json-shapes'
import { type Member, membersOf, readJson, readText, writeJson } from '#src/project'
import { type CarriedPackage, carriedPackages, isDevelopmentCopy } from './carried-packages.js'
import type { InstalledPackage } from './installed-packages.js'
import {
  coordinateText,
  type DirectDependency,
  LOCKFILE,
  type Lockfile,
  lockfileDigest,
  productionKeys,
  reachableKeys,
  splitPackageKey,
  targetKey,
} from './lockfile.js'
import type { ResolvedSet } from './resolved-set.js'

/** The evidence file, beside the inventory. */
export const CARRIED_FILE: string = 'carried.json'

const CARRIED_CONTRACT: number = 1
const LINK: string = 'link:'

/** One carried package a member ships. */
export interface ShippedCopy extends CarriedPackage {
  /** Whether its code reaches the product inside another file, whether or not its own files ship too. */
  readonly merged: boolean
}

/** What the production build of one Next.js member shipped. */
export interface MemberBuild {
  readonly member: string
  /** The standalone output, which the notices travel in, empty when the build made none. */
  readonly standalone: string
  /** The output directories whose scripts no source map explains, so what was merged into them is not known. */
  readonly unmapped: readonly string[]
  readonly packages: readonly ShippedCopy[]
}

/** An object read back from the evidence file. */
type Recorded = Readonly<Record<string, unknown>>

/** The evidence file. */
export interface CarriedEvidence {
  readonly contract: number
  /** The SHA-256 of the lockfile the carriers were read from. */
  readonly lockfile: string
  /** The Next.js members no production build has answered for, whose carried packages are therefore not listed. */
  readonly pending: readonly string[]
  /** What each built Next.js member shipped. */
  readonly builds: readonly Recorded[]
  /** What every other member ships, which its production dependencies carry. */
  readonly packages: readonly ShippedCopy[]
}

const isProduction = (dependency: DirectDependency): boolean => dependency.block !== 'devDependencies'

const productionOf = (lockfile: Lockfile, member: string): readonly DirectDependency[] =>
  (lockfile.importers.get(member) ?? []).filter((dependency: DirectDependency): boolean => isProduction(dependency))

// The members some members link in production, transitively, the given ones left out unless another links them.
const linkedFrom = (
  lockfile: Lockfile,
  members: readonly string[],
  seen: ReadonlySet<string> = new Set(),
): ReadonlySet<string> => {
  const linked: readonly string[] = members
    .flatMap((member: string): readonly string[] =>
      productionOf(lockfile, member)
        .filter((dependency: DirectDependency): boolean => dependency.version.startsWith(LINK))
        .map((dependency: DirectDependency): string => path.posix.join(member, dependency.version.slice(LINK.length))),
    )
    .filter((member: string): boolean => !seen.has(member))
  return linked.length === 0 ? seen : linkedFrom(lockfile, linked, new Set([...seen, ...linked]))
}

// The members whose product is what their dependencies say. A library a Next.js application links ships through that
// application's build, unless another product links it too.
const productMembers = (lockfile: Lockfile, apps: readonly string[]): readonly string[] => {
  const throughBuild: ReadonlySet<string> = linkedFrom(lockfile, apps)
  const products: readonly string[] = [...lockfile.importers.keys()].filter(
    (member: string): boolean => !(apps.includes(member) || throughBuild.has(member)),
  )
  return [...new Set([...products, ...linkedFrom(lockfile, products)])].filter(
    (member: string): boolean => !apps.includes(member),
  )
}

const coordinateOf = (key: string): string => coordinateText(splitPackageKey(key))

// The coordinates the members' production dependencies reach, through every peer variant of a package they name.
const reachedBy = (lockfile: Lockfile, members: readonly string[]): ReadonlySet<string> => {
  const named: ReadonlySet<string> = new Set(
    members
      .flatMap((member: string): readonly DirectDependency[] => productionOf(lockfile, member))
      .map((dependency: DirectDependency): string => coordinateOf(targetKey(dependency.name, dependency.version))),
  )
  const roots: readonly string[] = [...lockfile.edges.keys()].filter((key: string): boolean =>
    named.has(coordinateOf(key)),
  )
  return new Set([...reachableKeys(lockfile, roots)].map((key: string): string => coordinateOf(key)))
}

const installedAmong = (set: ResolvedSet, coordinates: ReadonlySet<string>): readonly InstalledPackage[] =>
  set.installed.filter((entry: InstalledPackage): boolean => coordinates.has(coordinateText(entry)))

/**
 * Every installed package some member's product runs, any of which a production build can take a carried package from.
 * @param set the resolved set.
 * @returns the packages.
 */
export const productionPackages = (set: ResolvedSet): readonly InstalledPackage[] =>
  installedAmong(set, productionKeys(set.lockfile))

/**
 * The evidence before any production build: what every member but the Next.js applications ships, and which
 * apps a build must still answer for. A private project's bundler merges what it ships.
 * @param projectRoot the node project.
 * @param set its resolved set.
 * @returns the evidence.
 */
export const carriedBeforeBuild = (projectRoot: string, set: ResolvedSet): CarriedEvidence => {
  const members: readonly Member[] = membersOf(projectRoot)
  const apps: readonly string[] = members
    .filter((member: Member): boolean => isNextApp(member))
    .map((member: Member): string => member.path)
  const isMerged: boolean = asRecord(members[0]?.packageJson)['private'] === true
  const carriers: readonly InstalledPackage[] = installedAmong(
    set,
    reachedBy(set.lockfile, productMembers(set.lockfile, apps)),
  )
  return {
    contract: CARRIED_CONTRACT,
    lockfile: lockfileDigest(readText(path.join(projectRoot, LOCKFILE)) ?? ''),
    pending: apps,
    builds: [],
    packages: carriers
      .flatMap((carrier: InstalledPackage): readonly CarriedPackage[] => carriedPackages(carrier))
      .filter((carried: CarriedPackage): boolean => !isDevelopmentCopy(carried))
      .map((carried: CarriedPackage): ShippedCopy => ({ ...carried, merged: isMerged })),
  }
}

// The builds of the other members, kept only from evidence of this lockfile, since a gate can run on its own.
const earlierBuilds = (file: string, lockfile: string): readonly Recorded[] => {
  const record: Record<string, unknown> = asRecord(readJson(file))
  const builds: unknown = record['builds']
  const isCurrent: boolean = record['contract'] === CARRIED_CONTRACT && record['lockfile'] === lockfile
  return isCurrent && isArray(builds) && builds.every(isRecord) ? builds : []
}

/**
 * Record what a member's production build shipped, in place of what an earlier build of it did.
 * @param directory the evidence directory.
 * @param before the evidence before any build.
 * @param build what the build shipped.
 */
export const recordBuild = (directory: string, before: CarriedEvidence, build: MemberBuild): void => {
  const file: string = path.join(directory, CARRIED_FILE)
  const memberOf = (each: Recorded): string => asText(each['member'])
  const others: readonly Recorded[] = earlierBuilds(file, before.lockfile).filter(
    (earlier: Recorded): boolean => memberOf(earlier) !== build.member && before.pending.includes(memberOf(earlier)),
  )
  const builds: readonly Recorded[] = [...others, { ...build }].toSorted((left: Recorded, right: Recorded): number =>
    memberOf(left).localeCompare(memberOf(right), 'en'),
  )
  const answered: ReadonlySet<string> = new Set(builds.map((each: Recorded): string => memberOf(each)))
  writeJson(file, {
    ...before,
    pending: before.pending.filter((member: string): boolean => !answered.has(member)),
    builds,
  })
}
