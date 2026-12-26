import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { resolutionsOf, writeResolutions } from '#package/harness-resolutions'
import { type HarnessResolutions, shippedResolutions, staleHarnessFindings } from '@/install/harness-resolutions.js'
import type { InstalledPackage } from '@/install/installed-packages.js'
import type { DirectDependency, Lockfile } from '@/install/lockfile.js'
import { type WiringInputs, wiringFindings } from '@/install/wiring-policy.js'

const HARNESS_KEY: string = '@airness/node@2.0.0'

// A project lockfile whose harness reaches the given packages, and whose own dependency reaches another.
const projectLock = (harnessReaches: readonly string[], ownReaches: readonly string[] = []): Lockfile => ({
  importers: new Map([
    [
      '.',
      [
        { name: '@airness/node', specifier: '2.0.0', version: '2.0.0', block: 'devDependencies' },
        { name: 'left-pad', specifier: '1.3.0', version: '1.3.0', block: 'dependencies' },
      ],
    ],
  ]),
  packages: [],
  roots: [HARNESS_KEY, 'left-pad@1.3.0'],
  productionRoots: ['left-pad@1.3.0'],
  edges: new Map([
    [HARNESS_KEY, ['eslint@10.16.0(jiti@2.7.0)']],
    ['eslint@10.16.0(jiti@2.7.0)', harnessReaches],
    ['left-pad@1.3.0', ownReaches],
  ]),
  rewrites: [],
})

// The same lockfile, its root importer also declaring the given dependency.
const withDirect = (lockfile: Lockfile, dependency: DirectDependency): Lockfile => ({
  ...lockfile,
  importers: new Map([['.', [...(lockfile.importers.get('.') ?? []), dependency]]]),
})

// An installed package whose manifest declares the given blocks.
const installed = (
  name: string,
  version: string,
  blocks: Readonly<Record<string, Readonly<Record<string, string>>>>,
): InstalledPackage => ({ name, version, directory: `/store/${name}`, manifest: { name, version, ...blocks } })

// ESLint asks for every package of these cases through a range that admits what the harness resolves.
const RANGED: readonly InstalledPackage[] = [
  installed('eslint', '10.16.0', {
    dependencies: {
      '@typescript-eslint/utils': '^8.0.0',
      minimatch: '^10.2.0',
      'minimatch-next': 'npm:minimatch@^11.0.0',
    },
  }),
]

const findingsFor = (
  lockfile: Lockfile,
  packages: readonly InstalledPackage[] = RANGED,
  resolutions: HarnessResolutions = HARNESS,
): readonly string[] => staleHarnessFindings(lockfile, resolutions, (): readonly InstalledPackage[] => packages)

const HARNESS: HarnessResolutions = new Map([
  ['@airness/node', ['2.0.0']],
  ['eslint', ['10.16.0']],
  ['minimatch', ['10.2.9', '11.0.10', '11.1.0-rc.1', '9.0.5']],
  ['@typescript-eslint/utils', ['8.74.0']],
])

describe('the versions the harness resolves', () => {
  it('reads every package its production dependencies reach, with each version, in a stable order', () => {
    const own: Lockfile = {
      importers: new Map(),
      packages: [],
      roots: ['eslint@10.16.0', 'vitest@5.1.2'],
      productionRoots: ['eslint@10.16.0'],
      edges: new Map([
        ['eslint@10.16.0', ['minimatch@11.0.10', 'glob@13.0.0']],
        ['glob@13.0.0', ['minimatch@10.2.9', 'minimatch@11.0.10']],
        ['vitest@5.1.2', ['tinypool@2.0.0']],
      ]),
      rewrites: [],
    }
    const resolved: Readonly<Record<string, readonly string[]>> = resolutionsOf(own)
    expect(resolved).toStrictEqual({
      eslint: ['10.16.0'],
      glob: ['13.0.0'],
      minimatch: ['10.2.9', '11.0.10'],
    })
    expect(Object.keys(resolved)).toStrictEqual(['eslint', 'glob', 'minimatch'])
  })

  it('writes them beside the compiled sources of the package, and refuses an unreadable lockfile', () => {
    const directory: string = mkdtempSync(path.join(tmpdir(), 'harness-resolutions-'))
    try {
      mkdirSync(path.join(directory, 'dist'))
      writeFileSync(
        path.join(directory, 'pnpm-lock.yaml'),
        [
          "lockfileVersion: '9.0'",
          'importers:',
          '  .:',
          '    dependencies:',
          '      eslint:',
          '        specifier: 10.16.0',
          '        version: 10.16.0',
          'snapshots:',
          '  eslint@10.16.0:',
          '    dependencies:',
          '      minimatch: 11.0.10',
          '  minimatch@11.0.10: {}',
          '',
        ].join('\n'),
      )
      writeResolutions(directory)
      expect(JSON.parse(readFileSync(path.join(directory, 'dist', 'harness-resolutions.json'), 'utf8'))).toStrictEqual({
        eslint: ['10.16.0'],
        minimatch: ['11.0.10'],
      })
      writeFileSync(path.join(directory, 'pnpm-lock.yaml'), 'not: [a lockfile\n')
      expect((): void => {
        writeResolutions(directory)
      }).toThrow('pnpm-lock.yaml of the harness package is unreadable')
    } finally {
      rmSync(directory, { recursive: true, force: true })
    }
  })

  it('reads the resolutions a harness package ships, and none from a package that ships them not', () => {
    const directory: string = mkdtempSync(path.join(tmpdir(), 'shipped-resolutions-'))
    try {
      expect(shippedResolutions(directory)).toBeUndefined()
      mkdirSync(path.join(directory, 'dist'))
      writeFileSync(
        path.join(directory, 'dist', 'harness-resolutions.json'),
        '{"eslint": ["10.16.0"], "minimatch": ["10.2.9", "11.0.10"], "glob": "not a list"}\n',
      )
      expect(shippedResolutions(directory)).toStrictEqual(
        new Map([
          ['eslint', ['10.16.0']],
          ['minimatch', ['10.2.9', '11.0.10']],
          ['glob', []],
        ]),
      )
    } finally {
      rmSync(directory, { recursive: true, force: true })
    }
  })
})

describe('a project lockfile that keeps what the harness moved past', () => {
  it('names each stale package under the harness and the command that refreshes them', () => {
    const lockfile: Lockfile = projectLock([
      '@typescript-eslint/utils@8.72.2(typescript@6.0.3)',
      'minimatch@10.2.6',
      'minimatch@11.0.4',
    ])
    expect(findingsFor(lockfile)).toStrictEqual([
      "pnpm-lock.yaml resolves @typescript-eslint/utils 8.72.2 for @airness/node, older than the 8.74.0 the harness's own lockfile resolves",
      "pnpm-lock.yaml resolves minimatch 10.2.6 for @airness/node, older than the 10.2.9 the harness's own lockfile resolves",
      "pnpm-lock.yaml resolves minimatch 11.0.4 for @airness/node, older than the 11.0.10 the harness's own lockfile resolves",
      'refresh what @airness/node installs with pnpm update --lockfile-only @typescript-eslint/utils minimatch, then run pnpm install',
    ])
  })

  it('names the pin to raise for a package the project pins exactly, which pnpm update cannot move', () => {
    const lockfile: Lockfile = withDirect(
      projectLock(['@typescript-eslint/utils@8.72.2(typescript@6.0.3)', 'minimatch@10.2.6']),
      { name: 'minimatch', specifier: '10.2.6', version: '10.2.6', block: 'devDependencies' },
    )
    expect(findingsFor(lockfile).slice(-2)).toStrictEqual([
      'refresh what @airness/node installs with pnpm update --lockfile-only @typescript-eslint/utils, then run pnpm install',
      "raise the project's own declarations, in package.json or the catalog of pnpm-workspace.yaml, which pnpm update leaves as they are, to what the harness resolves: minimatch 10.2.9, then run pnpm install",
    ])
    const pinnedOnly: Lockfile = withDirect(projectLock(['minimatch@10.2.6']), {
      name: 'minimatch',
      specifier: '10.2.6',
      version: '10.2.6',
      block: 'devDependencies',
    })
    expect(findingsFor(pinnedOnly).at(-1)).toMatch(/^raise the project's own declarations/u)
    expect(findingsFor(pinnedOnly).join('\n')).not.toContain('pnpm update --lockfile-only')
  })

  it('refreshes a package the project asks for through a range, which pnpm update moves', () => {
    const lockfile: Lockfile = withDirect(projectLock(['minimatch@10.2.6']), {
      name: 'minimatch',
      specifier: '^10.2.6',
      version: '10.2.6',
      block: 'devDependencies',
    })
    expect(findingsFor(lockfile).at(-1)).toBe(
      'refresh what @airness/node installs with pnpm update --lockfile-only minimatch, then run pnpm install',
    )
  })

  it.each([
    ['minimatch', '=10.2.6', '10.2.6'],
    ['minimatch', '~10.2.6', '10.2.6'],
    ['minimatch', 'catalog:', '10.2.6'],
    ['minimatch', 'npm:minimatch@10.2.6', '10.2.6'],
    ['matcher', 'npm:minimatch@10.2.6', 'minimatch@10.2.6'],
  ])('names the declaration to raise when the project holds the version by %s: %s', (name, specifier, version) => {
    const lockfile: Lockfile = withDirect(projectLock(['minimatch@10.2.6']), {
      name,
      specifier,
      version,
      block: 'devDependencies',
    })
    const past: HarnessResolutions = new Map([['minimatch', ['10.3.0']]])
    const findings: readonly string[] = findingsFor(lockfile, RANGED, past)
    expect(findings).toHaveLength(2)
    expect(findings.at(-1)).toContain('to what the harness resolves: minimatch 10.3.0, then run pnpm install')
  })

  it('names each held major of one package to raise', () => {
    const lockfile: Lockfile = withDirect(
      withDirect(projectLock(['minimatch@10.2.6', 'minimatch@11.0.4']), {
        name: 'minimatch',
        specifier: '10.2.6',
        version: '10.2.6',
        block: 'devDependencies',
      }),
      { name: 'next', specifier: 'npm:minimatch@11.0.4', version: 'minimatch@11.0.4', block: 'devDependencies' },
    )
    expect(findingsFor(lockfile).at(-1)).toContain('minimatch 10.2.9, minimatch 11.0.10, then')
  })

  it('refreshes a package the project pins at another version than the one under the harness', () => {
    const lockfile: Lockfile = withDirect(projectLock(['minimatch@10.2.6']), {
      name: 'minimatch',
      specifier: '9.0.5',
      version: '9.0.5',
      block: 'devDependencies',
    })
    expect(findingsFor(lockfile).at(-1)).toBe(
      'refresh what @airness/node installs with pnpm update --lockfile-only minimatch, then run pnpm install',
    )
  })

  it('accepts a version the harness resolves too, a newer one, and a major the harness does not resolve', () => {
    const lockfile: Lockfile = projectLock([
      'minimatch@9.0.5',
      'minimatch@11.0.12',
      'minimatch@3.1.2',
      '@typescript-eslint/utils@8.74.0-alpha.1',
      'unheard-of@1.0.0',
    ])
    expect(findingsFor(lockfile)).toStrictEqual([])
  })

  it('leaves alone what only the project itself reaches', () => {
    expect(findingsFor(projectLock([], ['minimatch@10.2.6']))).toStrictEqual([])
  })

  it('is judged by the wiring gate unless the member is the harness repository or the versions are not given', () => {
    const unjudged: WiringInputs = {
      memberPath: '.',
      manifest: { name: 'shop' },
      lockfile: projectLock(['minimatch@10.2.6']),
      expected: new Map([['@airness/node', '2.0.0']]),
      pins: {},
      hasSource: false,
      rewrites: [],
    }
    const inputs: WiringInputs = {
      ...unjudged,
      harnessComparison: { resolutions: HARNESS, installedPackages: (): readonly InstalledPackage[] => RANGED },
    }
    const stale: readonly string[] = wiringFindings(inputs).filter((finding: string): boolean =>
      finding.includes('minimatch'),
    )
    expect(stale).toHaveLength(2)
    expect(
      wiringFindings({ ...inputs, harnessComparison: { resolutions: undefined, installedPackages: () => [] } }),
    ).toContain(
      'the installed @airness/node ships no dist/harness-resolutions.json, the versions its own lockfile resolves; ' +
        'install the released package again',
    )
    expect(wiringFindings(unjudged).some((finding: string): boolean => finding.includes('minimatch'))).toBe(false)
    const own: DirectDependency = {
      name: '@airness/node',
      specifier: 'link:.',
      version: 'link:.',
      block: 'devDependencies',
    }
    const harnessRepository: WiringInputs = {
      ...inputs,
      manifest: { name: '@airness/node', version: '2.0.0' },
      module: 'eu.ciechanowiec:airness-node',
      moduleVersion: '2.0.0',
      lockfile: { ...projectLock(['minimatch@10.2.6']), importers: new Map([['.', [own]]]) },
    }
    expect(wiringFindings(harnessRepository).some((finding: string): boolean => finding.includes('minimatch'))).toBe(
      false,
    )
  })
})

// The harness reaches Vite through a range, Vite holds rolldown to one minor release, and rolldown pins the types
// exactly, which the harness itself resolves twice: for its own rolldown and for its newer parser.
const BUNDLED: HarnessResolutions = new Map([
  ['vite', ['8.4.0']],
  ['rolldown', ['1.3.4']],
  ['@oxc-project/types', ['0.160.0', '0.162.0']],
])

const bundledLock = (vite: string, rolldown: string, types: string): Lockfile => {
  const lockfile: Lockfile = projectLock([`vite@${vite}(jiti@2.7.0)`])
  return {
    ...lockfile,
    edges: new Map([
      ...lockfile.edges,
      [`vite@${vite}(jiti@2.7.0)`, [`rolldown@${rolldown}`]],
      [`rolldown@${rolldown}`, [`@oxc-project/types@${types}`]],
    ]),
  }
}

const bundledPackages = (
  vite: string,
  rolldown: string,
  types: string,
  rolldownRange: string,
): readonly InstalledPackage[] => [
  installed('eslint', '10.16.0', { dependencies: { vite: '^7.0.0 || ^8.0.0' } }),
  installed('vite', vite, { dependencies: { rolldown: rolldownRange } }),
  installed('rolldown', rolldown, { dependencies: { '@oxc-project/types': `=${types}` } }),
]

describe('a version the dependents under the harness hold', () => {
  it('leaves alone an exact pin by a dependent newer than the harness resolves, which no update moves', () => {
    expect(
      findingsFor(
        bundledLock('8.4.2', '1.4.0', '0.161.0'),
        bundledPackages('8.4.2', '1.4.0', '0.161.0', '~1.4.0'),
        BUNDLED,
      ),
    ).toStrictEqual([])
  })

  it('names the older dependent beside the package it pins exactly, so that the update moves both', () => {
    expect(
      findingsFor(
        bundledLock('8.4.0', '1.3.2', '0.159.0'),
        bundledPackages('8.4.0', '1.3.2', '0.159.0', '~1.3.2'),
        BUNDLED,
      ),
    ).toStrictEqual([
      "pnpm-lock.yaml resolves @oxc-project/types 0.159.0 for @airness/node, older than the 0.162.0 the harness's own lockfile resolves",
      "pnpm-lock.yaml resolves rolldown 1.3.2 for @airness/node, older than the 1.3.4 the harness's own lockfile resolves",
      'refresh what @airness/node installs with pnpm update --lockfile-only @oxc-project/types rolldown, then run pnpm install',
    ])
  })

  it('names every dependent up to the one a range lets move', () => {
    expect(
      findingsFor(
        bundledLock('8.3.0', '1.2.0', '0.150.0'),
        bundledPackages('8.3.0', '1.2.0', '0.150.0', '~1.2.0'),
        BUNDLED,
      ).at(-1),
    ).toBe(
      'refresh what @airness/node installs with pnpm update --lockfile-only @oxc-project/types rolldown vite, then run pnpm install',
    )
  })

  it('leaves alone an older dependent that is itself held by one the harness is not past', () => {
    expect(
      findingsFor(
        bundledLock('8.4.0', '1.2.0', '0.150.0'),
        bundledPackages('8.4.0', '1.2.0', '0.150.0', '1.2.0'),
        BUNDLED,
      ),
    ).toStrictEqual([])
  })

  it('reports a package stale through one range though another dependent pins it', () => {
    const lockfile: Lockfile = projectLock(['minimatch@10.2.6', 'glob@13.0.0'])
    const reached: Lockfile = {
      ...lockfile,
      edges: new Map([...lockfile.edges, ['glob@13.0.0', ['minimatch@10.2.6']]]),
    }
    const glob: InstalledPackage = installed('glob', '13.0.0', { dependencies: { minimatch: '10.2.6' } })
    expect(findingsFor(reached, [...RANGED, glob])).toHaveLength(2)
  })

  it('names the newest version a range admits rather than one past it', () => {
    const resolutions: HarnessResolutions = new Map([['minimatch', ['10.2.9', '10.3.0']]])
    const packages: readonly InstalledPackage[] = [
      installed('eslint', '10.16.0', { optionalDependencies: { minimatch: '~10.2.0' } }),
    ]
    expect(findingsFor(projectLock(['minimatch@10.2.6']), packages, resolutions)[0]).toContain('older than the 10.2.9 ')
  })

  it('reads a peer range only where no other package under the harness provides the version', () => {
    const peer: InstalledPackage = installed('eslint', '10.16.0', { peerDependencies: { minimatch: '^10.0.0' } })
    const alone: Lockfile = projectLock(['minimatch@10.2.6'])
    expect(findingsFor(alone, [peer])).toHaveLength(2)
    const provided: Lockfile = {
      ...alone,
      edges: new Map([...alone.edges, [HARNESS_KEY, ['eslint@10.16.0(jiti@2.7.0)', 'minimatch@10.2.6']]]),
    }
    const provider: InstalledPackage = installed('@airness/node', '2.0.0', { dependencies: { minimatch: '10.2.6' } })
    expect(findingsFor(provided, [peer, provider])).toStrictEqual([])
  })

  it('leaves alone what a newer package pins though a stale one asks for it as a peer', () => {
    const lockfile: Lockfile = projectLock(['plugin@1.1.0', 'holder@2.0.1'])
    const reached: Lockfile = {
      ...lockfile,
      edges: new Map([
        ...lockfile.edges,
        ['plugin@1.1.0', ['minimatch@10.2.6']],
        ['holder@2.0.1', ['minimatch@10.2.6']],
      ]),
    }
    const packages: readonly InstalledPackage[] = [
      installed('eslint', '10.16.0', { dependencies: { plugin: '^1.0.0', holder: '^2.0.0' } }),
      installed('plugin', '1.1.0', { peerDependencies: { minimatch: '^10.0.0' } }),
      installed('holder', '2.0.1', { dependencies: { minimatch: '10.2.6' } }),
    ]
    const resolutions: HarnessResolutions = new Map([...HARNESS, ['plugin', ['1.2.0']], ['holder', ['2.0.0']]])
    expect(findingsFor(reached, packages, resolutions).at(-1)).toBe(
      'refresh what @airness/node installs with pnpm update --lockfile-only plugin, then run pnpm install',
    )
  })

  it('ends on packages behind the harness that depend on each other', () => {
    const lockfile: Lockfile = bundledLock('8.4.0', '1.3.2', '0.159.0')
    const cyclic: Lockfile = {
      ...lockfile,
      edges: new Map([...lockfile.edges, ['@oxc-project/types@0.159.0', ['rolldown@1.3.2']]]),
    }
    const types: InstalledPackage = installed('@oxc-project/types', '0.159.0', { dependencies: { rolldown: '1.3.2' } })
    expect(
      findingsFor(cyclic, [...bundledPackages('8.4.0', '1.3.2', '0.159.0', '~1.3.2'), types], BUNDLED).at(-1),
    ).toBe(
      'refresh what @airness/node installs with pnpm update --lockfile-only @oxc-project/types rolldown, then run pnpm install',
    )
  })

  it('claims nothing for a package whose dependent this host does not install', () => {
    expect(findingsFor(projectLock(['minimatch@10.2.6']), [])).toStrictEqual([])
  })

  it('reads the installed packages only when a version is behind the harness', () => {
    expect(
      staleHarnessFindings(projectLock(['minimatch@10.2.9']), HARNESS, (): readonly InstalledPackage[] => {
        throw new Error('nothing is behind')
      }),
    ).toStrictEqual([])
  })
})
