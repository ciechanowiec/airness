// What a node project installs: every package from the registry configured for it, and the harness as the module's
// parents decide, read from the project's lockfile, its npm configuration, the harness's own manifest, and the versions
// airness:node-gate supplies from the module's parent chain.
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { isNextApp } from '#src/facets'
import { failed, type GateResult, passed } from '#src/gate-result'
import {
  HARNESS_VERSIONS_VARIABLE,
  MODULE_VARIABLE,
  MODULE_VERSION_VARIABLE,
  readHarnessVersions,
} from '#src/harness-packages'
import { asRecord, asStringRecord, readKey } from '#src/json-shapes'
import { layerPackagesFor } from '#src/layer'
import { harnessDirectory, type Member, readJson, readText } from '#src/project'
import { type CLibrary, cLibraryOf, memberDockerfiles } from '#src/run/dockerfiles'
import { accessibilityLevelFindings } from '#src/settings-findings'
import { coverageCandidates } from '#src/vitest/coverage-policy'
import { presentWorkingTreeFiles } from '#src/working-tree'
import { ROOT_MEMBER_PATH } from '#src/workspace'
import { shippedResolutions } from './harness-resolutions.js'
import {
  type InstallConfigInputs,
  rewriteFindings,
  supportedArchitectureFindings,
  workspaceCycleFindings,
} from './install-config.js'
import { installConfigOf } from './install-config-files.js'
import { type InstalledPackage, installedPackages } from './installed-packages.js'
import { LOCKFILE, type Lockfile, lockfileDefect, type ResolvedPackage, readLockfile } from './lockfile.js'
import { manifestFindings } from './manifest-policy.js'
import { isFromItsRegistry, type NpmConfig, npmConfigOf } from './npmrc.js'
import { securityOverrideCatalog } from './security-override-catalog.js'
import { type SecurityOverride, securityOverrideLockFindings } from './security-overrides.js'
import { wiringFindings } from './wiring-policy.js'

/**
 * The versions the harness decides by depending on them: the ones its own manifest depends on.
 * @returns each dependency of this package, by name.
 */
const harnessPins = (): Readonly<Record<string, string>> => {
  const manifest: unknown = readJson(path.join(harnessDirectory(), 'package.json'))
  return asStringRecord(readKey(manifest, 'dependencies'))
}

const C_LIBRARIES: readonly CLibrary[] = ['glibc', 'musl']

// The C libraries the images of a member run on. A member without a Dockerfile is held to the one of Alpine Linux.
const imageLibraries = (member: Member): readonly CLibrary[] => {
  const used: readonly CLibrary[] = memberDockerfiles(member).map(
    (file: string): CLibrary => cLibraryOf(readFileSync(path.join(member.root, file), 'utf8')),
  )
  return used.length === 0 ? ['musl'] : C_LIBRARIES.filter((library: CLibrary): boolean => used.includes(library))
}

// A Next.js application installs the Linux builds of native packages its image ships, which nothing else needs.
const platformFindings = (member: Member, installation: InstallConfigInputs): readonly string[] =>
  isNextApp(member) ? supportedArchitectureFindings(installation, imageLibraries(member)) : []

// What the member's manifest states beside the harness: its Node range and what its workspace states alike.
const statedFindings = (member: Member): readonly string[] =>
  manifestFindings({
    manifest: member.packageJson,
    root: member.path === ROOT_MEMBER_PATH ? undefined : readJson(path.join(member.projectRoot, 'package.json')),
    node: process.versions.node,
  })

/**
 * The project resolves every package from the registry configured for it, the member resolves the harness at its
 * parents' versions and the libraries the harness decides at its own, and its manifest states what the toolchain and
 * its workspace decide.
 */
export const wiring = (member: Member): GateResult => {
  const text: string | undefined = readText(path.join(member.projectRoot, LOCKFILE))
  const lockfile: Lockfile | undefined = text === undefined ? undefined : readLockfile(text)
  const config: NpmConfig = npmConfigOf(member.projectRoot)
  const installation: InstallConfigInputs = installConfigOf(member.projectRoot)
  const approved: readonly SecurityOverride[] = securityOverrideCatalog(
    layerPackagesFor(member.root, member.packageJson, readJson),
  )
  const installed: readonly string[] = wiringFindings({
    memberPath: member.path,
    manifest: member.packageJson,
    lockfile,
    lockfileDefect: lockfile === undefined ? lockfileDefect(text) : undefined,
    rewrites: [
      ...rewriteFindings(installation, approved),
      ...workspaceCycleFindings(installation),
      ...platformFindings(member, installation),
      ...(member.path === '.' || readKey(readKey(member.packageJson, 'airness'), 'vulnerabilityAllowlist') === undefined
        ? []
        : ['airness.vulnerabilityAllowlist belongs in the root package.json of the declared Node project']),
      ...(lockfile?.rewrites ?? []),
      ...accessibilityLevelFindings(member.packageJson),
      ...securityOverrideLockFindings(asRecord(installation.workspace)['overrides'], lockfile, approved),
    ],
    expected: readHarnessVersions(process.env[HARNESS_VERSIONS_VARIABLE]),
    moduleVersion: process.env[MODULE_VERSION_VARIABLE],
    module: process.env[MODULE_VARIABLE],
    pins: harnessPins(),
    harnessComparison: {
      resolutions: shippedResolutions(harnessDirectory()),
      installedPackages: (): readonly InstalledPackage[] => installedPackages(member.projectRoot) ?? [],
    },
    isFromItsRegistry: (resolved: ResolvedPackage): boolean => isFromItsRegistry(config, resolved),
    // pnpm links every direct dependency of a member into its own node_modules.
    installedManifest: (name: string): unknown =>
      readJson(path.join(member.root, 'node_modules', name, 'package.json')),
    hasSource:
      coverageCandidates(
        presentWorkingTreeFiles(member.root),
        member.settings,
        member.siblingPaths,
        member.hasOwnRuntime,
      ).length > 0,
  })
  const findings: readonly string[] = [...statedFindings(member), ...installed]
  return findings.length > 0
    ? failed(`${String(findings.length)} wiring defect(s)`, findings)
    : passed('every package comes from its registry, the harness at the versions the module and the harness decide')
}
