import { existsSync } from 'node:fs'
import path from 'node:path'
// The Next.js facet's production build, which the bundle gate then measures and the e2e gate serves. It runs
// the member's own `next`, so the build is of the framework version the member locked, and records the build
// it produced, so the later gates judge this build of this tree and no other. Next writes its output to the
// member's ignored build directory, so the working tree stays as it was.
import { fromRun } from '#src/exec'
import { isNextApp } from '#src/facets'
import { failed, type GateContext, type GateResult, notApplicable, passed } from '#src/gate-result'
import { carriedBeforeBuild, productionPackages, recordBuild } from '#src/install/carried-evidence'
import { readResolvedSet } from '#src/install/gate-install-scripts'
import { installConfigOf } from '#src/install/install-config-files'
import type { ResolvedSet } from '#src/install/resolved-set'
import { asRecord } from '#src/json-shapes'
import { MANIFEST, type Member, membersOf, readJson } from '#src/project'
import { ROOT_MEMBER_PATH } from '#src/workspace'
import { runApp } from './app-process.js'
import { developmentCopies } from './development-copies.js'
import { developmentDrawings } from './development-drawings.js'
import { memberBin } from './member-tools.js'
import { buildDirectoryOf, forgetBuild, nextEnvironment, stampBuild, UNRESOLVED_NEXT } from './next-build.js'
import { type ShippedCarried, shippedCarried } from './shipped-carried.js'
import {
  type LgplPackage,
  lgplPackagesOf,
  lgplProblems,
  type NoticesLocation,
  noticesLocationOf,
  packedOutputsOf,
  STANDALONE_DIRECTORY,
} from './shipped-licenses.js'
import { withPretest } from './test-invocation.js'

// The directory of a Next.js build whose files the server hands to the browser as they are.
const STATIC_DIRECTORY: string = 'static'
const NO_CONTEXT: GateContext = { evidenceDirectory: undefined }
const LGPL_SUMMARY: string = 'packages licensed under LGPL alone are not shipped as their own unmodified package'
const COPIES_SUMMARY: string = 'the product ships files of packages the node project installs for development only'

/** What a Next.js build ships: its standalone server and the directory of its static files. */
interface NextOutput {
  readonly standalone: string
  readonly static: string
}

// Hold every package the node project ships under LGPL alone to shipping as installed, and every file the product ships
// to a package the notices name. A gate run outside airness:node-gate knows no module, so it does neither.
const shipLicenses = (member: Member, context: GateContext, next: NextOutput | undefined): GateResult | undefined => {
  const location: NoticesLocation | undefined = noticesLocationOf(context.evidenceDirectory)
  if (location === undefined) {
    return undefined
  }
  const packages: readonly LgplPackage[] | { readonly problem: string } = lgplPackagesOf(location)
  if ('problem' in packages) {
    return failed('the components the module ships cannot be read', [packages.problem])
  }
  const shipped: readonly string[] = [...packedOutputsOf(location), ...(next === undefined ? [] : [next.static])]
  const breaches: readonly (readonly [string, readonly string[]])[] = [
    [LGPL_SUMMARY, lgplProblems(member.projectRoot, next?.standalone, packages)],
    [
      COPIES_SUMMARY,
      [...developmentCopies(member.projectRoot, shipped), ...developmentDrawings(member.projectRoot, shipped)],
    ],
  ]
  const broken: readonly (readonly [string, readonly string[]])[] = breaches.filter(
    ([, problems]: readonly [string, readonly string[]]): boolean => problems.length > 0,
  )
  const first: readonly [string, readonly string[]] | undefined = broken[0]
  return first === undefined
    ? undefined
    : failed(
        first[0],
        broken.flatMap(([, problems]: readonly [string, readonly string[]]): readonly string[] => problems),
      )
}

// Record which packages the application's dependencies carry its build shipped, for airness:shipped-packages to judge
// and to name in the notices. Merged code is known by source maps alone, so scripts without any are named.
const recordCarried = (member: Member, evidence: string, directory: string, standalone: string): GateResult => {
  const read: ResolvedSet | readonly string[] = readResolvedSet(member.projectRoot, installConfigOf(member.projectRoot))
  if (!('installed' in read)) {
    return failed('the packages the shipped packages carry cannot be read', read)
  }
  const shipped: ShippedCarried = shippedCarried(directory, standalone, productionPackages(read))
  recordBuild(evidence, carriedBeforeBuild(member.projectRoot, read), {
    member: member.path,
    standalone: existsSync(standalone) ? standalone : '',
    unmapped: shipped.unmapped,
    packages: shipped.packages,
  })
  const gap: string =
    shipped.unmapped.length === 0
      ? ''
      : `; no source map explains its ${shipped.unmapped.join(' and ')} scripts, so what was merged into them alone is not listed`
  return passed(
    `the production build succeeds and ships ${String(shipped.packages.length)} package(s) its dependencies carry${gap}`,
  )
}

const buildApp = (member: Member, context: GateContext): GateResult => {
  const next: string | undefined = memberBin(member, 'next')
  if (next === undefined) {
    return UNRESOLVED_NEXT
  }
  const built: GateResult = fromRun(
    runApp(member, [next, 'build'], {
      cwd: member.root,
      env: nextEnvironment(member),
    }),
    'the production build succeeds',
    'the production build failed',
  )
  if (!built.ok) {
    return built
  }
  const directory: { readonly directory: string } | { readonly problem: string } = buildDirectoryOf(member)
  if ('problem' in directory) {
    return failed('the build directory of the Next.js application could not be read', [directory.problem])
  }
  const problem: string | undefined = stampBuild(member, directory.directory)
  if (problem !== undefined) {
    return failed('the production build cannot be recorded', [problem])
  }
  if (context.evidenceDirectory === undefined) {
    return built
  }
  const output: NextOutput = {
    standalone: path.join(directory.directory, STANDALONE_DIRECTORY),
    static: path.join(directory.directory, STATIC_DIRECTORY),
  }
  // Recorded before the licenses are judged, since a report-only build goes on past a breach to an image that needs the
  // notices too.
  const recorded: GateResult = recordCarried(member, context.evidenceDirectory, directory.directory, output.standalone)
  return recorded.ok ? (shipLicenses(member, context, output) ?? recorded) : recorded
}

// A private node project with no Next.js application keeps no package of its own in what it ships, since its
// bundler merges every package it uses into the product, so any it ships under LGPL alone fails. A published one is a
// library whose consumers resolve its dependencies themselves, so it ships none. Its project root answers once.
const isPrivate = (projectRoot: string): boolean =>
  asRecord(readJson(path.join(projectRoot, MANIFEST)))['private'] === true

const unbuilt = (member: Member, context: GateContext): GateResult => {
  const isAnswering: boolean =
    member.path === ROOT_MEMBER_PATH &&
    isPrivate(member.projectRoot) &&
    !membersOf(member.projectRoot).some((each: Member): boolean => isNextApp(each))
  const shipped: GateResult | undefined = isAnswering ? shipLicenses(member, context, undefined) : undefined
  return shipped ?? notApplicable('the member is no Next.js application, so the facet has nothing to build')
}

/**
 * Produce the production build of a Next.js application, record it and what it ships of the packages its dependencies
 * carry, hold every package shipped under LGPL alone to shipping as its own unmodified package, and every
 * file the product ships to a package the notices name.
 * @param member the member.
 * @param context where airness:node-gate keeps the gate's result, beneath the module's build directory.
 * @returns the verdict.
 */
export const build = (member: Member, context: GateContext = NO_CONTEXT): GateResult => {
  if (!isNextApp(member)) {
    return unbuilt(member, context)
  }
  forgetBuild(member)
  return withPretest(member, (): GateResult => buildApp(member, context))
}
