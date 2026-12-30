// The packages an installed package carries, against real directories laid out as publishers lay them out.
import { mkdirSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { type CarriedPackage, carriedPackages, isDevelopmentCopy } from '@/install/carried-packages.js'
import { removeProject, temporaryProject } from '../helpers/temporary-project.js'

const manifest = (fields: Readonly<Record<string, unknown>>): string => JSON.stringify(fields)

const carriedIn = (files: Readonly<Record<string, string>>): readonly CarriedPackage[] => {
  const directory: string = temporaryProject({
    'package.json': manifest({ name: 'carrier', version: '2.0.0' }),
    ...files,
  })
  try {
    return carriedPackages({ name: 'carrier', version: '2.0.0', directory, manifest: {} })
  } finally {
    removeProject(directory)
  }
}

const carried = (fields: Partial<CarriedPackage> & Pick<CarriedPackage, 'path'>): CarriedPackage => ({
  name: '',
  version: '',
  license: '',
  carrier: 'carrier@2.0.0',
  notices: {},
  ...fields,
})

describe('the packages an installed package carries', () => {
  it('reads one with a version, a license and a legal file of its own', () => {
    expect(
      carriedIn({
        'dist/compiled/@acme/og/package.json': manifest({ name: '@acme/og', version: '1.0.1', license: 'MPL-2.0' }),
        'dist/compiled/@acme/og/LICENSE': 'MPL terms\n',
        LICENSE: 'The terms of the carrier\n',
      }),
    ).toEqual([
      carried({
        name: '@acme/og',
        version: '1.0.1',
        license: 'MPL-2.0',
        path: 'dist/compiled/@acme/og',
        notices: { LICENSE: 'MPL terms\n' },
      }),
    ])
  })

  it('leaves a version and a license its manifest does not state empty', () => {
    expect(
      carriedIn({
        'dist/busboy/package.json': manifest({ name: 'busboy', main: 'index.js' }),
        'dist/busboy/LICENSE': 'MIT terms\n',
        'dist/old/package.json': manifest({ name: 'old', licenses: [{ type: 'MIT' }, { type: 'ISC' }] }),
      }),
    ).toEqual([
      carried({ name: 'busboy', path: 'dist/busboy', notices: { LICENSE: 'MIT terms\n' } }),
      carried({ name: 'old', license: 'MIT OR ISC', path: 'dist/old' }),
    ])
  })

  it('names a directory with a legal file and no manifest by its path alone', () => {
    expect(carriedIn({ 'dist/og/satori/LICENSE': 'MPL terms\n', 'dist/og/satori/index.d.ts': '' })).toEqual([
      carried({ path: 'dist/og/satori', notices: { LICENSE: 'MPL terms\n' } }),
    ])
  })

  it('reads what bundledDependencies nests, and what a carried package carries itself', () => {
    expect(
      carriedIn({
        'node_modules/tslib/package.json': manifest({ name: 'tslib', version: '2.8.1', license: '0BSD' }),
        'node_modules/tslib/node_modules/inner/package.json': manifest({ name: 'inner', version: '1.0.0' }),
      }).map((each: CarriedPackage): string => `${each.name}@${each.version} ${each.path}`),
    ).toEqual(['tslib@2.8.1 node_modules/tslib', 'inner@1.0.0 node_modules/tslib/node_modules/inner'])
  })

  it("leaves out the carrier's own entry points, module type markers and private helpers", () => {
    expect(
      carriedIn({
        'css/package.json': manifest({ name: 'carrier/css', main: '../cjs/css.js' }),
        'esm/package.json': manifest({ type: 'module' }),
        'self/package.json': manifest({ name: 'carrier', main: 'index.js' }),
        'tool/package.json': manifest({ name: 'tool', private: true }),
        'broken/package.json': '{',
      }),
    ).toEqual([])
  })

  it('leaves out entry points under names of their own, and directories that repeat the terms around them', () => {
    expect(
      carriedIn({
        LICENSE: 'Carrier terms\n',
        'esm/package.json': manifest({ name: 'carrier-esm', main: 'index.js' }),
        'query/react/package.json': manifest({ name: 'carrier-query-react', version: '1.0.0' }),
        'es6/package.json': manifest({ name: 'streams-ponyfill-es6', main: '../dist/es6.js', types: '../types.d.ts' }),
        'dist/LICENSE': 'Carrier\n  terms\n',
        'node_modules/rxjs/package.json': manifest({ name: 'rxjs', version: '7.0.0' }),
        'node_modules/rxjs/ajax/package.json': manifest({ name: 'rxjs/ajax', main: '../dist/ajax.js' }),
      }).map((each: CarriedPackage): string => each.path),
    ).toEqual(['node_modules/rxjs'])
  })

  it('identifies one by its place where its name or version is none npm publishes', () => {
    expect(
      carriedIn({
        'a/package.json': manifest({ name: '100%', version: '1.0.0', license: 'GPL-3.0-only' }),
        'b/package.json': manifest({ name: 'lodash\n[INFO] fine', version: '1.0.0' }),
        'c/package.json': manifest({ name: 'lodash', version: '4.17.20?x' }),
        'd/package.json': manifest({ name: 'JSONStream', version: 'v1.3.5' }),
        'e/package.json': manifest({ name: 'react-is', version: '19.3.0-canary-278794d7-20261002' }),
      }).map((each: CarriedPackage): string => `${each.path} ${each.name}@${each.version} ${each.license}`),
    ).toEqual([
      'a @ GPL-3.0-only',
      'b @ ',
      'c lodash@ ',
      'd JSONStream@1.3.5 ',
      'e react-is@19.3.0-canary-278794d7-20261002 ',
    ])
  })

  it('keeps a stripped copy whose name or entry point does not belong to the carrier', () => {
    expect(
      carriedIn({
        'dist/is/package.json': manifest({ name: 'carrier-is', main: 'index.js' }),
        'dist/up/package.json': manifest({ name: 'up', main: '../../../elsewhere.js' }),
        'dist/other/package.json': manifest({ name: 'other', main: '../other.js', license: 'GPL-3.0-only' }),
        'dist/big/LICENSE': 'a'.repeat(262_145),
      }).map((each: CarriedPackage): string => `${each.name} ${each.path}`),
    ).toEqual([' dist/big', 'carrier-is dist/is', 'other dist/other', 'up dist/up'])
  })

  it('keeps a private package that states terms of its own', () => {
    expect(
      carriedIn({ 'tool/package.json': manifest({ name: 'tool', private: true }), 'tool/LICENSE': 'Terms\n' }),
    ).toEqual([carried({ name: 'tool', path: 'tool', notices: { LICENSE: 'Terms\n' } })])
  })

  it('tells the copies a publisher keeps for tests and examples from the ones it ships', () => {
    const directories: readonly string[] = [
      'test/resolver/baz',
      'benchmarks',
      'a/__fixtures__/b',
      'examples/x',
      'Playground',
      'dist/compiled/busboy',
      'lib/testing',
      'node_modules/latest',
    ]
    expect(
      directories.filter((directory: string): boolean => !isDevelopmentCopy(carried({ path: directory }))),
    ).toEqual(['dist/compiled/busboy', 'lib/testing', 'node_modules/latest'])
  })

  it('reads nothing of a package that holds no directory', () => {
    const directory: string = temporaryProject({ 'package.json': '{}\n' })
    mkdirSync(path.join(directory, 'empty'))
    writeFileSync(path.join(directory, 'index.js'), '')
    try {
      expect(carriedPackages({ name: 'bare', version: '1.0.0', directory, manifest: {} })).toEqual([])
    } finally {
      removeProject(directory)
    }
  })
})
