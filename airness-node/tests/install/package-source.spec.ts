// Every package a project resolves comes from the registry configured for it, a harness package included.
import { describe, expect, it } from 'vitest'
import { type Lockfile, type ResolvedPackage, readLockfile } from '@/install/lockfile.js'
import { isFromItsRegistry, type NpmConfig } from '@/install/npmrc.js'
import { missingFindings } from '@/install/resolved-set.js'
import { type WiringInputs, wiringFindings } from '@/install/wiring-policy.js'
import { projectNpmConfig } from '../helpers/npmrc-file.js'
import { PROCESS_TIME } from '../helpers/process-time.js'

const harnessAt = (source: ResolvedPackage['source'], tarball: string = ''): ResolvedPackage => ({
  name: '@airness/node',
  version: '2.0.0',
  source,
  tarball,
  isPlatformLimited: false,
})

const lockfileWith = (packages: readonly ResolvedPackage[]): Lockfile => ({
  importers: new Map([
    ['.', [{ name: '@airness/node', specifier: '2.0.0', version: '2.0.0', block: 'devDependencies' }]],
  ]),
  packages,
  roots: [],
  productionRoots: [],
  edges: new Map(),
  rewrites: [],
})

const config: NpmConfig = projectNpmConfig('@airness:registry=http://127.0.0.1:4873/\n')

const inputsFor = (...packages: readonly ResolvedPackage[]): WiringInputs => ({
  memberPath: '.',
  manifest: { name: 'shop' },
  lockfile: lockfileWith(packages),
  expected: new Map([['@airness/node', '2.0.0']]),
  pins: {},
  hasSource: false,
  rewrites: [],
  isFromItsRegistry: (resolved: ResolvedPackage): boolean => isFromItsRegistry(config, resolved),
})

const forked = (source: ResolvedPackage['source'], tarball: string = ''): ResolvedPackage => ({
  ...harnessAt(source, tarball),
  name: 'forked',
  version: '1.0.0',
})

const sourceFinding = (resolved: string, from: string): string =>
  `pnpm-lock.yaml resolves ${resolved} from ${from} rather than from the registry configured for it; ` +
  'install the released package from its registry'

describe('wiring: where a package comes from', PROCESS_TIME, () => {
  it('accepts the harness from a registry, by name or as a tarball below its scope registry', () => {
    expect(wiringFindings(inputsFor(harnessAt('registry')))).toEqual([])
    expect(
      wiringFindings(inputsFor(harnessAt('tarball', 'http://127.0.0.1:4873/@airness/node/-/node-2.0.0.tgz'))),
    ).toEqual([])
  })

  it('refuses the harness from git, a directory, or a tarball elsewhere, at the right version', () => {
    for (const [harness, from] of [
      [harnessAt('git'), 'a git'],
      [harnessAt('directory'), 'a directory'],
      [
        harnessAt('tarball', 'https://example.invalid/node-2.0.0.tgz'),
        'a tarball (https://example.invalid/node-2.0.0.tgz)',
      ],
    ] as const) {
      expect(wiringFindings(inputsFor(harness))).toEqual([sourceFinding('@airness/node@2.0.0', from)])
    }
  })

  it('refuses any other package from git, a directory, a tarball elsewhere or a source it does not know', () => {
    expect(wiringFindings(inputsFor(harnessAt('registry'), forked('registry')))).toEqual([])
    for (const [other, from] of [
      [forked('git'), 'a git'],
      [forked('directory'), 'a directory'],
      [forked('unknown'), 'a unknown'],
      [forked('tarball', 'file:../forked-1.0.0.tgz'), 'a tarball'],
      [forked('tarball', 'not a url'), 'a tarball'],
    ] as const) {
      expect(wiringFindings(inputsFor(harnessAt('registry'), other))).toEqual([sourceFinding('forked@1.0.0', from)])
    }
  })

  it('refuses a package locked by anything but its version, even below its registry', () => {
    // pnpm compares a tarball with the one the registry publishes only for a package locked by its version, so either
    // key would install another package under the name of this one.
    const other: string = 'http://127.0.0.1:4873/other/-/other-2.0.0.tgz'
    const packages: readonly ResolvedPackage[] =
      readLockfile(
        `importers: {}\npackages:\n  '@airness/node@2.0.0':\n    resolution: {integrity: sha512-x}\n` +
          `  '@airness/forked@${other}':\n    resolution: {tarball: '${other}'}\n` +
          `  '@airness/named@corp:1.0.0':\n    resolution: {integrity: sha512-x}\n`,
      )?.packages ?? []
    expect(wiringFindings(inputsFor(...packages))).toEqual([
      sourceFinding('@airness/forked', `a tarball (${other})`),
      sourceFinding('@airness/named', 'a registry'),
    ])
  })

  it('names where a tarball stands without anything that can hold a credential', () => {
    // Assembled, so no literal reads as an address with a credential in it.
    const userinfo: string = ['reader', 'hidden'].join(':')
    const tarball: string = `https://${userinfo}@example.invalid:8443/forked-1.0.0.tgz?sig=hidden#hidden`
    expect(wiringFindings(inputsFor(harnessAt('registry'), forked('tarball', tarball)))).toEqual([
      sourceFinding('forked@1.0.0', 'a tarball (https://example.invalid:8443/forked-1.0.0.tgz)'),
    ])
    // The lockfile pnpm writes for a package declared by that address, which stands in the key for the version.
    const [declared] =
      readLockfile(`importers: {}\npackages:\n  'forked@${tarball}':\n    resolution: {tarball: '${tarball}'}\n`)
        ?.packages ?? []
    expect(declared?.name).toBe('forked')
    expect(wiringFindings(inputsFor(harnessAt('registry'), ...(declared === undefined ? [] : [declared])))).toEqual([
      sourceFinding('forked', 'a tarball (https://example.invalid:8443/forked-1.0.0.tgz)'),
    ])
    expect(missingFindings(declared === undefined ? [] : [declared]).join('\n')).not.toContain('hidden')
  })

  it('prints no URL that stands for a version, which can hold a credential', () => {
    const tarball: string = `https://${['reader', 'hidden'].join(':')}@example.invalid/package.tgz`
    const names: readonly string[] = ['vitest', 'next', 'storybook']
    const importer: string = names
      .map((name: string): string => `      ${name}:\n        specifier: '${tarball}'\n        version: '${tarball}'\n`)
      .join('')
    const lockfile: Lockfile | undefined = readLockfile(
      `importers:\n  .:\n    devDependencies:\n${importer}packages:\n  '@airness/node@${tarball}':\n` +
        `    resolution: {tarball: '${tarball}'}\n`,
    )
    const inputs: WiringInputs = {
      ...inputsFor(),
      lockfile,
      pins: { vitest: '5.0.5', '@next/eslint-plugin-next': '16.4.6' },
    }
    for (const expected of [new Map([['@airness/node', '2.0.0']]), new Map<string, string>()]) {
      const findings: string = wiringFindings({ ...inputs, expected }).join('\n')
      expect(findings).toContain('pnpm-lock.yaml resolves @airness/node a URL, but')
      for (const name of names) {
        expect(findings).toContain(`${name} resolves to a URL, but`)
      }
      expect(findings).not.toContain('hidden')
    }
  })
})
