// The evidence of carried packages before and after a production build, against real workspaces and stores.
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  CARRIED_FILE,
  type CarriedEvidence,
  carriedBeforeBuild,
  type MemberBuild,
  productionPackages,
  recordBuild,
  type ShippedCopy,
} from '@/install/carried-evidence.js'
import { readResolvedSet } from '@/install/gate-install-scripts.js'
import { installConfigOf } from '@/install/install-config-files.js'
import type { InstalledPackage } from '@/install/installed-packages.js'
import type { ResolvedSet } from '@/install/resolved-set.js'
import { installIntoStore, type StoredPackage } from '../helpers/package-store.js'
import { removeProject, temporaryProject } from '../helpers/temporary-project.js'

// Every package carries one of its own name with a suffix, under a file name the store helper need not nest.
const NAMES: readonly string[] = ['next', 'server', 'shared', 'widgets', 'tool']
const STORED: readonly StoredPackage[] = NAMES.map((name: string): StoredPackage => ({ name, version: '1.0.0' }))

const CARRIED_FILES: Readonly<Record<string, string>> = Object.fromEntries(
  NAMES.flatMap((name: string): readonly (readonly [string, string])[] => [
    [
      `node_modules/.pnpm/${name}@1.0.0/node_modules/${name}/dist/inner/package.json`,
      JSON.stringify({ name: `${name}-inner`, license: 'MIT' }),
    ],
    [
      `node_modules/.pnpm/${name}@1.0.0/node_modules/${name}/test/case/package.json`,
      JSON.stringify({ name: `${name}-case` }),
    ],
  ]),
)

const importer = (name: string, block: string, dependencies: Readonly<Record<string, string>>): string =>
  [
    `  ${name}:`,
    `    ${block}:`,
    ...Object.entries(dependencies).flatMap(([dependency, version]: readonly [string, string]): readonly string[] => [
      `      ${dependency}:`,
      `        specifier: ${version}`,
      `        version: ${version}`,
    ]),
  ].join('\n')

const lockfileOf = (importers: readonly string[]): string =>
  [
    "lockfileVersion: '9.0'",
    'importers:',
    ...importers,
    'packages:',
    ...NAMES.map((name: string): string => `  ${name}@1.0.0:\n    resolution: {integrity: sha512-abc}`),
    'snapshots:',
    '  next@1.0.0: {}',
    '  server@1.0.0(tool@1.0.0):\n    dependencies:\n      shared: 1.0.0',
    '  shared@1.0.0: {}',
    '  widgets@1.0.0: {}',
    '  tool@1.0.0: {}',
    '',
  ].join('\n')

const manifest = (name: string, dependencies: Readonly<Record<string, string>> = {}): string =>
  JSON.stringify({ name, private: true, dependencies })

const WORKSPACE: Readonly<Record<string, string>> = {
  'package.json': manifest('shop'),
  'pnpm-workspace.yaml': 'packages:\n  - apps/*\n  - libs/*\n',
  'apps/web/package.json': manifest('web', { next: '1.0.0' }),
  'apps/api/package.json': manifest('api', { server: '1.0.0' }),
  'libs/ui/package.json': manifest('ui', { widgets: '1.0.0' }),
  'pnpm-lock.yaml': lockfileOf([
    importer('.', 'devDependencies', { tool: '1.0.0' }),
    importer('apps/web', 'dependencies', { next: '1.0.0', '"@shop/ui"': 'link:../../libs/ui' }),
    importer('apps/api', 'dependencies', { server: '1.0.0(tool@1.0.0)' }),
    importer('libs/ui', 'dependencies', { widgets: '1.0.0' }),
  ]),
  ...CARRIED_FILES,
}

const inProject = (
  files: Readonly<Record<string, string>>,
  use: (root: string, evidence: CarriedEvidence, set: ResolvedSet) => void,
): void => {
  const root: string = temporaryProject(files)
  try {
    installIntoStore(root, STORED)
    const set: ResolvedSet | readonly string[] = readResolvedSet(root, installConfigOf(root))
    if (!('installed' in set)) {
      throw new Error(set.join('\n'))
    }
    use(root, carriedBeforeBuild(root, set), set)
  } finally {
    removeProject(root)
  }
}

const namesOf = (packages: readonly ShippedCopy[]): readonly string[] =>
  packages.map((each: ShippedCopy): string => each.name)

const recorded = (root: string): unknown => JSON.parse(readFileSync(path.join(root, CARRIED_FILE), 'utf8'))

const buildOf = (member: string, standalone: string = ''): MemberBuild => ({
  member,
  standalone,
  unmapped: [],
  packages: [],
})

describe('the carried packages known before a production build', () => {
  it('lists what other products depend on and leaves a Next.js application and its libraries to the build', () => {
    inProject(WORKSPACE, (_root: string, evidence: CarriedEvidence, set: ResolvedSet): void => {
      expect(evidence.pending).toEqual(['apps/web'])
      expect(namesOf(evidence.packages)).toEqual(['server-inner', 'shared-inner'])
      expect(evidence.packages.every((each: ShippedCopy): boolean => each.merged)).toBe(true)
      expect(productionPackages(set).map((each: InstalledPackage): string => each.name)).toEqual([
        'next',
        'server',
        'shared',
        'widgets',
      ])
    })
  })

  it('lists a library that another product links as well', () => {
    const linked: string = lockfileOf([
      importer('apps/web', 'dependencies', { next: '1.0.0', ui: 'link:../../libs/ui' }),
      importer('apps/api', 'dependencies', { ui: 'link:../../libs/ui' }),
      importer('libs/ui', 'dependencies', { widgets: '1.0.0' }),
    ])
    inProject({ ...WORKSPACE, 'pnpm-lock.yaml': linked }, (_root: string, evidence: CarriedEvidence): void => {
      expect(namesOf(evidence.packages)).toEqual(['widgets-inner'])
    })
  })

  it('takes a published package to merge nothing, since its consumers resolve its dependencies', () => {
    const files: Readonly<Record<string, string>> = {
      'package.json': JSON.stringify({ name: 'library', dependencies: { shared: '1.0.0' } }),
      'pnpm-lock.yaml': lockfileOf([importer('.', 'dependencies', { shared: '1.0.0' })]),
      ...CARRIED_FILES,
    }
    inProject(files, (_root: string, evidence: CarriedEvidence): void => {
      expect(evidence.pending).toEqual([])
      expect(evidence.packages).toMatchObject([{ name: 'shared-inner', carrier: 'shared@1.0.0', merged: false }])
    })
  })
})

describe('the record of a production build', () => {
  it('answers for its member alone, and replaces what an earlier build of it said', () => {
    inProject(WORKSPACE, (root: string, evidence: CarriedEvidence): void => {
      const two: CarriedEvidence = { ...evidence, pending: ['apps/docs', 'apps/web'] }
      recordBuild(root, two, buildOf('apps/web', '/old'))
      expect(recorded(root)).toMatchObject({ pending: ['apps/docs'], builds: [{ member: 'apps/web' }] })
      recordBuild(root, two, buildOf('apps/docs'))
      recordBuild(root, two, buildOf('apps/web', '/new'))
      expect(recorded(root)).toMatchObject({
        pending: [],
        builds: [{ member: 'apps/docs' }, { member: 'apps/web', standalone: '/new' }],
        packages: [{ name: 'server-inner' }, { name: 'shared-inner' }],
      })
    })
  })

  it('forgets the builds of another lockfile and of a member that is no application any more', () => {
    inProject(WORKSPACE, (root: string, evidence: CarriedEvidence): void => {
      recordBuild(root, { ...evidence, lockfile: 'another', pending: ['apps/docs'] }, buildOf('apps/docs'))
      recordBuild(root, evidence, buildOf('apps/web'))
      expect(recorded(root)).toMatchObject({ builds: [{ member: 'apps/web' }] })
      recordBuild(root, { ...evidence, pending: ['apps/docs'] }, buildOf('apps/docs'))
      expect(recorded(root)).toMatchObject({ builds: [{ member: 'apps/docs' }] })
    })
  })
})
