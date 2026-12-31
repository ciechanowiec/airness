import { describe, expect, it } from 'vitest'
import {
  type InstallConfigInputs,
  layoutFindings,
  rewriteFindings,
  supportedArchitectureFindings,
  workspaceCycleFindings,
} from '@/install/install-config.js'

const NONE: InstallConfigInputs = { workspace: undefined, manifest: {}, npmrc: new Map(), files: [] }

describe('the install configuration', () => {
  it('leaves the store where it belongs by default and with the allowed values', () => {
    expect(layoutFindings(NONE)).toEqual([])
    expect(
      layoutFindings({
        ...NONE,
        workspace: { nodeLinker: 'isolated', enableGlobalVirtualStore: false },
        npmrc: new Map([['enable-global-virtual-store', 'false']]),
      }),
    ).toEqual([])
  })

  it('refuses every setting that moves or replaces the store, in either file', () => {
    expect(
      layoutFindings({
        ...NONE,
        workspace: { nodeLinker: 'hoisted', virtualStoreDir: '.store', modulesDir: 1, enableGlobalVirtualStore: true },
        npmrc: new Map([['virtual-store-dir', '.store']]),
      }),
    ).toEqual([
      'pnpm-workspace.yaml nodeLinker: moves the store the gates read; remove it',
      'pnpm-workspace.yaml virtualStoreDir: moves the store the gates read; remove it',
      '.npmrc virtual-store-dir: moves the store the gates read; remove it',
      'pnpm-workspace.yaml modulesDir: moves the store the gates read; remove it',
      'pnpm-workspace.yaml enableGlobalVirtualStore: moves the store the gates read; remove it',
    ])
  })

  it('names no rewrite in a project that configures none', () => {
    expect(rewriteFindings({ ...NONE, files: ['package.json', 'pnpm-lock.yaml'] })).toEqual([])
  })

  it('refuses config dependencies, which pnpm installs outside the resolved set', () => {
    expect(rewriteFindings({ ...NONE, workspace: { configDependencies: { 'is-number': '7.0.0' } } })).toEqual([
      'pnpm-workspace.yaml configDependencies: pnpm installs these packages outside the resolved set every ' +
        'supply-chain gate judges, and may load pnpmfile hooks from them; remove it',
    ])
  })

  it('accepts a workspace that has pnpm refuse a cycle among its members', () => {
    expect(workspaceCycleFindings({ ...NONE, workspace: { disallowWorkspaceCycles: true } })).toEqual([])
  })

  it.each([undefined, {}, { disallowWorkspaceCycles: false }, { disallowWorkspaceCycles: 'true' }])(
    'refuses a workspace %j that leaves a cycle to pnpm',
    (workspace: unknown) => {
      expect(workspaceCycleFindings({ ...NONE, workspace })).toEqual([
        expect.stringMatching(/^pnpm-workspace\.yaml disallowWorkspaceCycles: must be true; /u),
      ])
    },
  )

  it('refuses every setting that silences or overrides the refusal, in either file', () => {
    expect(
      workspaceCycleFindings({
        ...NONE,
        workspace: { disallowWorkspaceCycles: true, ignoreWorkspaceCycles: true },
        npmrc: new Map([
          ['disallow-workspace-cycles', 'false'],
          ['ignore-workspace-cycles', 'true'],
        ]),
      }),
    ).toEqual([
      'pnpm-workspace.yaml ignoreWorkspaceCycles: silences the cycle pnpm refuses; remove it',
      '.npmrc disallow-workspace-cycles: overrides the cycle setting of pnpm-workspace.yaml; remove it',
      '.npmrc ignore-workspace-cycles: overrides the cycle setting of pnpm-workspace.yaml; remove it',
    ])
  })
})

const REQUIRED_ARCHITECTURES: Readonly<Record<string, readonly string[]>> = {
  os: ['current', 'linux'],
  cpu: ['current', 'x64', 'arm64'],
  libc: ['current', 'musl'],
}

const withArchitectures = (key: string, entries: unknown): unknown => ({
  supportedArchitectures: { ...REQUIRED_ARCHITECTURES, [key]: entries },
})

describe('the platforms a Next.js application installs native packages for', () => {
  it("are complete when the workspace names the Linux builds an Alpine image ships beside this machine's", () => {
    const workspace: unknown = { supportedArchitectures: REQUIRED_ARCHITECTURES }
    expect(supportedArchitectureFindings({ ...NONE, workspace }, ['musl'])).toEqual([])
  })

  it('may name more than the Linux builds an image ships', () => {
    const workspace: unknown = withArchitectures('libc', ['current', 'musl', 'glibc'])
    expect(supportedArchitectureFindings({ ...NONE, workspace }, ['musl'])).toEqual([])
  })

  it('name the C library the image runs on, and both where two images differ', () => {
    const workspace: unknown = { supportedArchitectures: REQUIRED_ARCHITECTURES }
    expect(supportedArchitectureFindings({ ...NONE, workspace }, ['glibc']).join('\n')).toContain(
      'libc current and glibc, the C library the image runs on',
    )
    expect(supportedArchitectureFindings({ ...NONE, workspace }, ['glibc', 'musl'])).toHaveLength(1)
  })

  it.each([
    { case: 'a workspace without them', workspace: { disallowWorkspaceCycles: true } },
    { case: 'no workspace file', workspace: undefined },
    { case: 'a setting that is no mapping', workspace: { supportedArchitectures: ['linux'] } },
    { case: 'libc without musl', workspace: withArchitectures('libc', ['current']) },
    { case: 'cpu without arm64', workspace: withArchitectures('cpu', ['current', 'x64']) },
    { case: 'os given as one string', workspace: withArchitectures('os', 'linux') },
  ])('are incomplete in $case, which the finding names', ({ workspace }: { readonly workspace: unknown }) => {
    expect(supportedArchitectureFindings({ ...NONE, workspace }, ['musl'])).toEqual([
      expect.stringMatching(/^pnpm-workspace\.yaml supportedArchitectures: must list os current and linux, /u),
    ])
  })
})
