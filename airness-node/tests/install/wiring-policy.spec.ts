import { describe, expect, it } from 'vitest'
import type { DirectDependency, Lockfile, ResolvedPackage } from '@/install/lockfile.js'
import { type WiringInputs, wiringFindings } from '@/install/wiring-policy.js'

const PINS: Readonly<Record<string, string>> = {
  vitest: '5.0.5',
  '@vitest/coverage-v8': '5.0.5',
  yaml: '2.9.1',
  'happy-dom': '21.0.4',
  jsdom: '31.0.1',
  '@next/eslint-plugin-next': '16.4.6',
}

const SUITE: readonly DirectDependency[] = [
  { name: 'vitest', specifier: '5.0.5', version: '5.0.5', block: 'devDependencies' },
  { name: '@vitest/coverage-v8', specifier: '5.0.5', version: '5.0.5', block: 'devDependencies' },
]

const HARNESS: DirectDependency = {
  name: '@airness/node',
  specifier: '2.0.0',
  version: '2.0.0',
  block: 'devDependencies',
}

const lockfileOf = (
  importers: Readonly<Record<string, readonly DirectDependency[]>>,
  packages: readonly ResolvedPackage[],
): Lockfile => ({
  importers: new Map(Object.entries(importers)),
  packages,
  roots: [],
  productionRoots: [],
  edges: new Map(),
  rewrites: [],
})

// The harness at one version, as the lockfile resolves it.
const resolvedHarness = (version: string): ResolvedPackage => ({
  name: '@airness/node',
  version,
  source: 'registry',
  tarball: '',
  isPlatformLimited: false,
})

const CONFORMING: WiringInputs = {
  memberPath: '.',
  manifest: { name: 'shop' },
  lockfile: lockfileOf({ '.': [HARNESS, ...SUITE] }, [resolvedHarness('2.0.0')]),
  expected: new Map([['@airness/node', '2.0.0']]),
  pins: PINS,
  hasSource: true,
  rewrites: [],
}

// The two ways a member names a version: written out, or through a catalog. The lockfile records what each
// resolved, in whichever block the member declares it.
const EVERY_BLOCK: readonly (readonly [DirectDependency['block'], string | undefined])[] = (
  ['dependencies', 'devDependencies', 'optionalDependencies'] as const
).flatMap((block: DirectDependency['block']) => [[block, undefined] as const, [block, 'catalog:'] as const])

const everyDeclaration = (dependency: Omit<DirectDependency, 'block'>): readonly (readonly DirectDependency[])[] =>
  EVERY_BLOCK.map(([block, specifier]): readonly DirectDependency[] => [
    HARNESS,
    ...SUITE,
    { ...dependency, specifier: specifier ?? dependency.specifier, block },
  ])

const findingsOf = (dependencies: readonly DirectDependency[], inputs: Partial<WiringInputs> = {}): readonly string[] =>
  wiringFindings({
    ...CONFORMING,
    ...inputs,
    lockfile: lockfileOf({ '.': dependencies }, [resolvedHarness('2.0.0')]),
  })

/** One library held to a major, a version within it and one outside it. */
interface MajorRow {
  readonly name: string
  readonly within: string
  readonly outside: string
}

const MAJORS: Readonly<Record<string, { readonly what: string; readonly major: number }>> = {
  next: { what: 'Next.js rules', major: 16 },
  tailwindcss: { what: 'Stylelint, Biome and Tailwind token rules', major: 4 },
}

const STORYBOOK_MONOREPO: unknown = {
  repository: { type: 'git', url: 'https://github.com/storybookjs/storybook.git', directory: 'code/frameworks' },
}

const monorepoManifest = (): unknown => STORYBOOK_MONOREPO

const storybookFinding = (name: string): string =>
  `${name} resolves to 10.6.9, but the harness runs Storybook 11.0.2, at which Storybook releases every ` +
  'package of its repository; declare it at exactly 11.0.2'

describe('wiring', () => {
  it('passes the harness at the parent version with the suite libraries at the harness versions', () => {
    expect(wiringFindings(CONFORMING)).toEqual([])
  })

  it('fails without a lockfile, or without the member in it', () => {
    expect(wiringFindings({ ...CONFORMING, lockfile: undefined })).toEqual([
      'pnpm-lock.yaml is missing or unreadable; the harness compares the versions a lockfile resolves',
    ])
    expect(
      wiringFindings({
        ...CONFORMING,
        lockfile: undefined,
        lockfileDefect: 'pnpm-lock.yaml holds 2 YAML documents',
        rewrites: ['pnpm-workspace.yaml configDependencies: remove it'],
      }),
    ).toEqual([
      'pnpm-lock.yaml holds 2 YAML documents; the harness compares the versions a lockfile resolves',
      'pnpm-workspace.yaml configDependencies: remove it',
    ])
    expect(wiringFindings({ ...CONFORMING, memberPath: 'gate' })).toEqual([
      'pnpm-lock.yaml has no importer for gate; run pnpm install to bring the lockfile up to date',
    ])
  })

  it('fails when the parent versions were not supplied', () => {
    expect(wiringFindings({ ...CONFORMING, expected: undefined }).join('\n')).toContain('the versions of the module')
  })

  it('fails a project that resolves no harness', () => {
    expect(wiringFindings({ ...CONFORMING, lockfile: lockfileOf({ '.': SUITE }, []) })).toEqual([
      'pnpm-lock.yaml resolves no @airness/node; declare it as a development dependency and run pnpm install',
    ])
  })

  it('fails a resolved harness whose version is not the parent version, or that no parent names', () => {
    const lockfile: Lockfile = lockfileOf({ '.': SUITE }, [resolvedHarness('1.9.0')])
    expect(wiringFindings({ ...CONFORMING, lockfile })).toEqual([
      "pnpm-lock.yaml resolves @airness/node 1.9.0, but the module's Airness parent names 2.0.0; install 2.0.0",
    ])
    expect(wiringFindings({ ...CONFORMING, lockfile, expected: new Map() })).toEqual([
      "pnpm-lock.yaml resolves @airness/node 1.9.0, but no parent in the module's chain names a version of it",
    ])
  })

  it('refuses a harness installed from a local path, but not the harness linking itself', () => {
    const linked: DirectDependency = {
      name: '@airness/node',
      specifier: 'link:../node',
      version: 'link:../node',
      block: 'devDependencies',
    }
    const local: WiringInputs = {
      ...CONFORMING,
      lockfile: lockfileOf({ '.': [linked, ...SUITE] }, [resolvedHarness('2.0.0')]),
    }
    expect(wiringFindings(local)).toEqual([
      'package.json declares @airness/node as "link:../node"; install the released package by its version, ' +
        'which is what the gates are proven against',
    ])
    const self: DirectDependency = {
      name: '@airness/node',
      specifier: 'link:.',
      version: 'link:.',
      block: 'devDependencies',
    }
    const harness: WiringInputs = {
      ...CONFORMING,
      manifest: { name: '@airness/node', version: '2.0.0' },
      lockfile: lockfileOf({ '.': [self, ...SUITE] }, []),
      moduleVersion: '2.0.0',
      module: 'eu.ciechanowiec:airness-node',
    }
    expect(wiringFindings(harness)).toEqual([])
    expect(wiringFindings({ ...harness, manifest: { name: '@airness/node', version: '2.0.1' } })).toEqual([
      "package.json versions @airness/node 2.0.1, but the module that builds it is 2.0.0; release the package at the module's version",
      "pnpm-lock.yaml resolves @airness/node 2.0.1, but the module's Airness parent names 2.0.0; install 2.0.0",
    ])
  })

  it('holds a library the harness decides to the harness version, and leaves the others alone', () => {
    const drifted: readonly DirectDependency[] = [
      HARNESS,
      { name: 'vitest', specifier: '^5.0.0', version: '5.0.4', block: 'devDependencies' },
      { name: '@vitest/coverage-v8', specifier: '5.0.5', version: '5.0.5', block: 'devDependencies' },
      { name: 'yaml', specifier: '2.8.0', version: '2.8.0', block: 'devDependencies' },
    ]
    expect(
      wiringFindings({ ...CONFORMING, lockfile: lockfileOf({ '.': drifted }, [resolvedHarness('2.0.0')]) }),
    ).toEqual(['vitest resolves to 5.0.4, but the harness runs 5.0.5; declare it at exactly 5.0.5'])
  })

  it.each(['happy-dom', 'jsdom'])(
    'holds %s, which Vitest loads from the member, to the harness version',
    (name: string) => {
      const pin: string = String(PINS[name])
      expect(
        everyDeclaration({ name, specifier: pin, version: pin }).map((dependencies) => findingsOf(dependencies)),
      ).toEqual(EVERY_BLOCK.map(() => []))
      expect(
        everyDeclaration({ name, specifier: '20.0.0', version: '20.0.0' }).map((dependencies) =>
          findingsOf(dependencies),
        ),
      ).toEqual(
        EVERY_BLOCK.map(() => [
          `${name} resolves to 20.0.0, but the harness runs ${pin}; declare it at exactly ${pin}`,
        ]),
      )
    },
  )

  it.each([
    { name: 'next', within: '16.4.6', outside: '15.5.4' },
    { name: 'next', within: '16.0.0', outside: '17.0.0' },
    { name: 'next', within: '16.4.6', outside: '17.0.0-canary.3' },
    { name: 'tailwindcss', within: '4.3.5', outside: '3.4.17' },
    { name: 'tailwindcss', within: '4.0.0', outside: '5.0.0' },
  ])('holds $name to the major the harness is written for, passing $within and refusing $outside', (row: MajorRow) => {
    const { what, major } = MAJORS[row.name] ?? { what: '', major: 0 }
    expect(
      everyDeclaration({ name: row.name, specifier: row.within, version: row.within }).map((dependencies) =>
        findingsOf(dependencies),
      ),
    ).toEqual(EVERY_BLOCK.map(() => []))
    expect(
      everyDeclaration({ name: row.name, specifier: row.outside, version: row.outside }).map((dependencies) =>
        findingsOf(dependencies),
      ),
    ).toEqual(
      EVERY_BLOCK.map(() => [
        `${row.name} resolves to ${row.outside}, but the harness's ${what} are written for ${row.name} ` +
          `${String(major)}; declare an exact ${String(major)}.x release`,
      ]),
    )
  })

  it('refuses a framework the harness holds to a major when an alias installs something else under its name', () => {
    expect(
      findingsOf([
        HARNESS,
        ...SUITE,
        { name: 'next', specifier: 'npm:next-fork@16.4.6', version: 'next-fork@16.4.6', block: 'dependencies' },
      ]),
    ).toEqual([
      "next resolves to next-fork@16.4.6, but the harness's Next.js rules are written for next 16; " +
        'declare an exact 16.x release',
    ])
  })

  it('asks nothing of a member that declares none of the libraries the harness holds once declared', () => {
    expect(findingsOf([HARNESS, ...SUITE])).toEqual([])
  })

  it.each(['storybook', '@storybook/nextjs-vite', '@storybook/addon-a11y'])(
    'holds %s, released with Storybook, to the harness release in any block',
    (name: string) => {
      const inMonorepo: Partial<WiringInputs> = { installedManifest: monorepoManifest }
      expect(
        everyDeclaration({ name, specifier: '11.0.2', version: '11.0.2' }).map((dependencies) =>
          findingsOf(dependencies, inMonorepo),
        ),
      ).toEqual(EVERY_BLOCK.map(() => []))
      expect(
        everyDeclaration({ name, specifier: '10.6.9', version: '10.6.9' }).map((dependencies) =>
          findingsOf(dependencies, inMonorepo),
        ),
      ).toEqual(EVERY_BLOCK.map(() => [storybookFinding(name)]))
    },
  )

  it('refuses a Storybook framework left behind when Storybook itself moved', () => {
    expect(
      findingsOf(
        [
          HARNESS,
          ...SUITE,
          { name: 'storybook', specifier: '11.0.2', version: '11.0.2', block: 'devDependencies' },
          { name: '@storybook/nextjs-vite', specifier: '10.6.9', version: '10.6.9', block: 'devDependencies' },
        ],
        { installedManifest: monorepoManifest },
      ),
    ).toEqual([storybookFinding('@storybook/nextjs-vite')])
  })

  it('leaves a package of the Storybook scope that another repository releases at its own version', () => {
    expect(
      findingsOf(
        [
          HARNESS,
          ...SUITE,
          { name: '@storybook/test-runner', specifier: '0.24.2', version: '0.24.2', block: 'devDependencies' },
        ],
        { installedManifest: (): unknown => ({ repository: 'https://github.com/storybookjs/test-runner' }) },
      ),
    ).toEqual([])
  })

  it('judges a library the harness decides by the name a member declares it under, though an alias installs another', () => {
    const aliased: readonly DirectDependency[] = [
      HARNESS,
      { name: 'vitest', specifier: 'npm:vitest-fork@5.0.5', version: 'vitest-fork@5.0.5', block: 'devDependencies' },
      { name: '@vitest/coverage-v8', specifier: '5.0.5', version: '5.0.5', block: 'devDependencies' },
    ]
    expect(
      wiringFindings({ ...CONFORMING, lockfile: lockfileOf({ '.': aliased }, [resolvedHarness('2.0.0')]) }),
    ).toEqual(['vitest resolves to vitest-fork@5.0.5, but the harness runs 5.0.5; declare it at exactly 5.0.5'])
  })

  it('asks a member with source for the suite libraries, and a member without none', () => {
    const bare: Lockfile = lockfileOf({ '.': [HARNESS] }, [resolvedHarness('2.0.0')])
    expect(wiringFindings({ ...CONFORMING, lockfile: bare })).toEqual([
      "vitest is not declared; the tests gate runs the member's own copy, so declare it as a development " +
        'dependency at 5.0.5',
      "@vitest/coverage-v8 is not declared; the tests gate runs the member's own copy, so declare it as a " +
        'development dependency at 5.0.5',
    ])
    expect(wiringFindings({ ...CONFORMING, lockfile: bare, hasSource: false })).toEqual([])
    expect(wiringFindings({ ...CONFORMING, lockfile: bare, pins: {} }).join('\n')).toContain('at the harness version')
  })

  it('judges a nested member by its own importer only', () => {
    const lockfile: Lockfile = lockfileOf({ '.': [HARNESS, ...SUITE], gate: [] }, [resolvedHarness('2.0.0')])
    expect(
      wiringFindings({ ...CONFORMING, memberPath: 'gate', lockfile, hasSource: false, expected: undefined }),
    ).toEqual([])
  })

  it('reports every install-time rewrite at the project root, whatever versions resolve', () => {
    const rewrites: readonly string[] = ['pnpm-workspace.yaml overrides: it changes what a resolved package contains']
    expect(wiringFindings({ ...CONFORMING, rewrites })).toEqual(rewrites)
    expect(wiringFindings({ ...CONFORMING, rewrites, expected: undefined })[0]).toBe(rewrites[0])
  })

  it('lets a harness package link itself in its own repository, and no other', () => {
    const self: DirectDependency = {
      name: '@airness/node',
      specifier: 'link:.',
      version: 'link:.',
      block: 'devDependencies',
    }
    const harness: WiringInputs = {
      ...CONFORMING,
      manifest: { name: '@airness/node', version: '2.0.0' },
      lockfile: lockfileOf({ '.': [self, ...SUITE] }, []),
      moduleVersion: '2.0.0',
      module: 'eu.ciechanowiec:airness-node',
    }
    expect(wiringFindings(harness)).toEqual([])
    expect(wiringFindings({ ...harness, manifest: { name: 'shop' } }).join('\n')).toContain(
      'package.json declares @airness/node as "link:."',
    )
  })

  it('holds a harness package whose chain does not name it to the version of the module that builds it', () => {
    const self: DirectDependency = {
      name: '@airness/node',
      specifier: 'link:.',
      version: 'link:.',
      block: 'devDependencies',
    }
    const library: WiringInputs = {
      ...CONFORMING,
      manifest: { name: '@airness/node', version: '2.0.0-SNAPSHOT' },
      lockfile: lockfileOf({ '.': [self, ...SUITE] }, []),
      expected: new Map(),
      moduleVersion: '2.0.0-SNAPSHOT',
      module: 'eu.ciechanowiec:airness-node',
    }
    expect(wiringFindings(library)).toEqual([])
    expect(wiringFindings({ ...library, moduleVersion: '2.0.1' })).toEqual([
      "package.json versions @airness/node 2.0.0-SNAPSHOT, but the module that builds it is 2.0.1; release the package at the module's version",
    ])
    expect(wiringFindings({ ...library, moduleVersion: undefined }).join('\n')).toContain(
      "the module's own version was not supplied in AIRNESS_MODULE_VERSION",
    )
  })

  it('refuses a consumer posing as a harness package, at the root and in any member', () => {
    const self: DirectDependency = {
      name: '@airness/node',
      specifier: 'link:.',
      version: 'link:.',
      block: 'devDependencies',
    }
    const poser: WiringInputs = {
      ...CONFORMING,
      manifest: { name: '@airness/node', version: '2.0.0' },
      lockfile: lockfileOf({ '.': [self, ...SUITE] }, [resolvedHarness('2.0.0')]),
      moduleVersion: '2.0.0',
      module: 'com.example:shop',
    }
    const posing: string =
      'package.json names the package @airness/node, which only the module eu.ciechanowiec:airness-node builds, and ' +
      'this module is com.example:shop; give the package a name of its own'
    const linked: string =
      'package.json declares @airness/node as "link:."; install the released package by its version, which is what the ' +
      'gates are proven against'
    expect(wiringFindings(poser)).toEqual([posing, linked])
    const member: Lockfile = lockfileOf({ '.': [HARNESS, ...SUITE], gate: [self] }, [resolvedHarness('2.0.0')])
    expect(wiringFindings({ ...poser, memberPath: 'gate', lockfile: member, hasSource: false })).toEqual([
      posing,
      linked,
    ])
    expect(wiringFindings({ ...poser, module: undefined })[0]).toContain('not named in AIRNESS_MODULE')
  })
})
