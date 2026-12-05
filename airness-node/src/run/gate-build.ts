import path from 'node:path'
import { clockedEnvironment } from '#src/browser/clock-environment'
// The Next.js facet's production build, which the bundle gate then measures and the e2e gate serves. It runs
// the member's own `next`, so the build is of the framework version the member locked, and records the build
// it produced, so the later gates judge this build of this tree and no other. Next writes its output to the
// member's ignored build directory, so the working tree stays as it was.
import { fromRun } from '#src/exec'
import { isNextApp } from '#src/facets'
import { failed, type GateContext, type GateResult, notApplicable } from '#src/gate-result'
import { asRecord } from '#src/json-shapes'
import { MANIFEST, type Member, membersOf, readJson } from '#src/project'
import { ROOT_MEMBER_PATH } from '#src/workspace'
import { runApp } from './app-process.js'
import { memberBin } from './member-tools.js'
import { buildDirectoryOf, forgetBuild, NEXT_ENVIRONMENT, stampBuild } from './next-build.js'
import {
  carryNotices,
  type LgplPackage,
  lgplPackagesOf,
  lgplProblems,
  type NoticesLocation,
  noticesLocationOf,
} from './shipped-licenses.js'
import { withPretest } from './test-invocation.js'

const STANDALONE_DIRECTORY: string = 'standalone'
const NO_CONTEXT: GateContext = { evidenceDirectory: undefined }
const LGPL_SUMMARY: string = 'packages licensed under LGPL alone are not shipped as their own unmodified package'

// Carry the module's third-party notices into the standalone output, and hold every package the node project ships
// under LGPL alone to shipping as installed. A gate run outside airness:node-gate knows no module, so it does neither.
const shipLicenses = (member: Member, context: GateContext, standalone: string | undefined): GateResult | undefined => {
  const location: NoticesLocation | undefined = noticesLocationOf(context.evidenceDirectory)
  if (location === undefined) {
    return undefined
  }
  if (standalone !== undefined) {
    carryNotices(location, standalone)
  }
  const packages: readonly LgplPackage[] | { readonly problem: string } = lgplPackagesOf(location)
  if ('problem' in packages) {
    return failed('the components the module ships cannot be read', [packages.problem])
  }
  const problems: readonly string[] = lgplProblems(member.projectRoot, standalone, packages)
  return problems.length === 0 ? undefined : failed(LGPL_SUMMARY, problems)
}

const buildApp = (member: Member, context: GateContext): GateResult => {
  const next: string | undefined = memberBin(member, 'next')
  if (next === undefined) {
    return failed('next could not be resolved from the member', [
      'the member declares next but resolves no installed copy; airness:node-dependencies installs it',
    ])
  }
  const built: GateResult = fromRun(
    runApp(member, [next, 'build'], {
      cwd: member.root,
      env: {
        ...NEXT_ENVIRONMENT,
        ...clockedEnvironment(member, '--no-deprecation'),
      },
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
  return shipLicenses(member, context, path.join(directory.directory, STANDALONE_DIRECTORY)) ?? built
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
 * Produce the production build of a Next.js application, record it, carry the module's third-party notices into its
 * standalone output, and hold every package shipped under LGPL alone to shipping as its own unmodified package.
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
