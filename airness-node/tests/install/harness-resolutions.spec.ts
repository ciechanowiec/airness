import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { resolutionsOf, writeResolutions } from '#package/harness-resolutions'
import { type HarnessResolutions, shippedResolutions, staleHarnessFindings } from '@/install/harness-resolutions.js'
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
    expect(staleHarnessFindings(lockfile, HARNESS)).toStrictEqual([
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
    expect(staleHarnessFindings(lockfile, HARNESS).slice(-2)).toStrictEqual([
      'refresh what @airness/node installs with pnpm update --lockfile-only @typescript-eslint/utils, then run pnpm install',
      "raise the exact pins of the project's own package.json, which pnpm update leaves as they are, to what the harness resolves: minimatch 10.2.9, then run pnpm install",
    ])
    const pinnedOnly: Lockfile = withDirect(projectLock(['minimatch@10.2.6']), {
      name: 'minimatch',
      specifier: '10.2.6',
      version: '10.2.6',
      block: 'devDependencies',
    })
    expect(staleHarnessFindings(pinnedOnly, HARNESS).at(-1)).toMatch(/^raise the exact pins/u)
    expect(staleHarnessFindings(pinnedOnly, HARNESS).join('\n')).not.toContain('pnpm update --lockfile-only')
  })

  it('refreshes a package the project asks for through a range, which pnpm update moves', () => {
    const lockfile: Lockfile = withDirect(projectLock(['minimatch@10.2.6']), {
      name: 'minimatch',
      specifier: '^10.2.6',
      version: '10.2.6',
      block: 'devDependencies',
    })
    expect(staleHarnessFindings(lockfile, HARNESS).at(-1)).toBe(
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
    expect(staleHarnessFindings(lockfile, HARNESS)).toStrictEqual([])
  })

  it('leaves alone what only the project itself reaches', () => {
    expect(staleHarnessFindings(projectLock([], ['minimatch@10.2.6']), HARNESS)).toStrictEqual([])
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
    const inputs: WiringInputs = { ...unjudged, harnessResolutions: HARNESS }
    const stale: readonly string[] = wiringFindings(inputs).filter((finding: string): boolean =>
      finding.includes('minimatch'),
    )
    expect(stale).toHaveLength(2)
    expect(wiringFindings({ ...inputs, harnessResolutions: undefined })).toContain(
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
