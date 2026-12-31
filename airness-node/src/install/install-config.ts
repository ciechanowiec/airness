// The install-time settings a project could use to change what a resolved name and version contain, or
// where pnpm puts what it installs. The first kind would let a project keep the harness version and replace
// what it holds; the second would move the store the gates read the installed packages from.
import { asRecord, isArray, isRecord } from '#src/json-shapes'
import type { CLibrary } from '#src/run/dockerfiles'
import { WORKSPACE_FILE } from '#src/yaml-blocks'
import type { NpmConfig } from './npmrc.js'
import { type SecurityOverride, securityOverrideFindings } from './security-overrides.js'

/** What the install-config rules read at the project root. */
export interface InstallConfigInputs {
  /** The parsed pnpm-workspace.yaml, or undefined when the project has none. */
  readonly workspace: unknown
  /** The project's parsed package.json. */
  readonly manifest: unknown
  /** The npm configuration pnpm reads for the project. */
  readonly npmrc: NpmConfig
  /** The names of the files at the project root. */
  readonly files: readonly string[]
}

const WORKSPACE_REWRITES: readonly string[] = ['patchedDependencies', 'packageExtensions', 'pnpmfile', 'globalPnpmfile']
const MANIFEST_REWRITES: readonly string[] = ['overrides', 'resolutions']
const MANIFEST_PNPM_REWRITES: readonly string[] = ['overrides', 'patchedDependencies', 'packageExtensions']
const NPMRC_REWRITES: readonly string[] = ['pnpmfile', 'global-pnpmfile']
const PNPMFILES: readonly string[] = ['.pnpmfile.cjs', '.pnpmfile.mjs']

// pnpm installs a config dependency before the resolution and outside it, and loads pnpmfile hooks from it.
const CONFIG_DEPENDENCIES: string = 'configDependencies'

const CONFIG_DEPENDENCIES_REPAIR: string =
  'pnpm installs these packages outside the resolved set every supply-chain gate judges, and may load pnpmfile ' +
  'hooks from them; remove it'

const REWRITE_REPAIR: string =
  'it changes what a resolved package contains, so the harness could keep its version and run other code; remove it'

const present = (record: unknown, keys: readonly string[]): readonly string[] =>
  keys.filter((key: string): boolean => isRecord(record) && Object.hasOwn(record, key))

/**
 * Every install-time rewrite the project configures: overrides, patches, package extensions, pnpmfile hooks and
 * config dependencies.
 * @param inputs the project's configuration.
 * @returns one finding per rewrite.
 */
export const rewriteFindings = (
  inputs: InstallConfigInputs,
  approved: readonly SecurityOverride[] = [],
): readonly string[] => [
  ...securityOverrideFindings(asRecord(inputs.workspace)['overrides'], approved, WORKSPACE_FILE),
  ...present(inputs.workspace, WORKSPACE_REWRITES).map(
    (key: string): string => `${WORKSPACE_FILE} ${key}: ${REWRITE_REPAIR}`,
  ),
  ...present(inputs.workspace, [CONFIG_DEPENDENCIES]).map(
    (key: string): string => `${WORKSPACE_FILE} ${key}: ${CONFIG_DEPENDENCIES_REPAIR}`,
  ),
  ...present(inputs.manifest, MANIFEST_REWRITES).map((key: string): string => `package.json ${key}: ${REWRITE_REPAIR}`),
  ...present(asRecord(inputs.manifest)['pnpm'], MANIFEST_PNPM_REWRITES).map(
    (key: string): string => `package.json pnpm.${key}: ${REWRITE_REPAIR}`,
  ),
  ...NPMRC_REWRITES.filter((key: string): boolean => inputs.npmrc.has(key)).map(
    (key: string): string => `.npmrc ${key}: ${REWRITE_REPAIR}`,
  ),
  ...PNPMFILES.filter((file: string): boolean => inputs.files.includes(file)).map(
    (file: string): string => `${file}: a pnpmfile hook ${REWRITE_REPAIR}`,
  ),
]

/**
 * Every way the project leaves pnpm to install a cycle among its workspace members rather than refuse it.
 * @param inputs the project's configuration.
 * @returns one finding per defect.
 */
export const workspaceCycleFindings = (inputs: InstallConfigInputs): readonly string[] => {
  const workspace: Record<string, unknown> = asRecord(inputs.workspace)
  return [
    ...(workspace['disallowWorkspaceCycles'] === true
      ? []
      : [
          `${WORKSPACE_FILE} disallowWorkspaceCycles: must be true; without it pnpm installs members that depend ` +
            'on each other in a cycle, whose build order and caching no tool can decide',
        ]),
    ...(workspace['ignoreWorkspaceCycles'] === undefined
      ? []
      : [`${WORKSPACE_FILE} ignoreWorkspaceCycles: silences the cycle pnpm refuses; remove it`]),
    ...['disallow-workspace-cycles', 'ignore-workspace-cycles']
      .filter((key: string): boolean => inputs.npmrc.has(key))
      .map((key: string): string => `.npmrc ${key}: overrides the cycle setting of ${WORKSPACE_FILE}; remove it`),
  ]
}

// The platforms a Next.js application installs native packages for beside this machine's own: Linux, on both processor
// families an image is built for. The C library is the one its image runs on.
const SUPPORTED_ARCHITECTURES: Readonly<Record<string, readonly string[]>> = {
  os: ['current', 'linux'],
  cpu: ['current', 'x64', 'arm64'],
}

const containsAll = (settings: Record<string, unknown>, key: string, required: readonly string[]): boolean => {
  const listed: unknown = settings[key]
  return isArray(listed) && required.every((entry: string): boolean => listed.includes(entry))
}

/**
 * Whether the workspace installs the Linux builds of native packages a Next.js application's image ships. Without
 * them pnpm installs only this machine's builds, so the third-party notices and the LGPL check judge those instead.
 * @param inputs the project's configuration.
 * @param libraries the C libraries the application's images run on, `musl` or `glibc`.
 * @returns one finding when an entry is missing.
 */
export const supportedArchitectureFindings = (
  inputs: InstallConfigInputs,
  libraries: readonly CLibrary[],
): readonly string[] => {
  const settings: Record<string, unknown> = asRecord(asRecord(inputs.workspace)['supportedArchitectures'])
  const isComplete: boolean = Object.entries({
    ...SUPPORTED_ARCHITECTURES,
    libc: ['current', ...libraries],
  }).every(([key, required]: readonly [string, readonly string[]]): boolean => containsAll(settings, key, required))
  return isComplete
    ? []
    : [
        `${WORKSPACE_FILE} supportedArchitectures: must list os current and linux, cpu current, x64 and arm64, and ` +
          `libc current and ${libraries.join(' and ')}, the C library the image runs on; without them pnpm installs ` +
          'only the builds of native packages for this machine, so the third-party notices and the LGPL check judge ' +
          'those rather than the Linux builds an image ships',
      ]
}

// Each setting that moves or reshapes the virtual store, and the value that leaves it where it belongs.
const LAYOUT: readonly { readonly workspace: string; readonly npmrc: string; readonly allowed?: string | boolean }[] = [
  { workspace: 'nodeLinker', npmrc: 'node-linker', allowed: 'isolated' },
  { workspace: 'virtualStoreDir', npmrc: 'virtual-store-dir' },
  { workspace: 'modulesDir', npmrc: 'modules-dir' },
  { workspace: 'enableGlobalVirtualStore', npmrc: 'enable-global-virtual-store', allowed: false },
]

// A setting compared as it reads in either file: `false` in YAML and `false` in an `.npmrc` are one value.
const settingText = (value: unknown): string =>
  typeof value === 'string' || typeof value === 'boolean' ? String(value) : JSON.stringify(value)

const isAllowed = (value: unknown, allowed: string | boolean | undefined): boolean =>
  allowed !== undefined && settingText(value) === String(allowed)

/**
 * Every setting that moves the virtual store the gates read installed packages from, or replaces it.
 * @param inputs the project's configuration.
 * @returns one finding per setting.
 */
export const layoutFindings = (inputs: InstallConfigInputs): readonly string[] =>
  LAYOUT.flatMap((setting): readonly string[] => {
    const workspace: unknown = asRecord(inputs.workspace)[setting.workspace]
    const npmrc: string | undefined = inputs.npmrc.get(setting.npmrc)
    return [
      ...(workspace === undefined || isAllowed(workspace, setting.allowed)
        ? []
        : [`${WORKSPACE_FILE} ${setting.workspace}: moves the store the gates read; remove it`]),
      ...(npmrc === undefined || isAllowed(npmrc, setting.allowed)
        ? []
        : [`.npmrc ${setting.npmrc}: moves the store the gates read; remove it`]),
    ]
  })
