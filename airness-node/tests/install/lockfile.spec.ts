import { describe, expect, it } from 'vitest'
import {
  isLink,
  type Lockfile,
  lockfileDefect,
  productionKeys,
  type ResolvedPackage,
  readLockfile,
  splitPackageKey,
} from '@/install/lockfile.js'

const LOCKFILE: string = [
  "lockfileVersion: '9.0'",
  'importers:',
  '  .:',
  '    devDependencies:',
  "      '@airness/node':",
  '        specifier: 2.0.0',
  '        version: 2.0.0',
  '      vitest:',
  '        specifier: 5.0.5',
  '        version: 5.0.5(@types/node@26.6.5)',
  '  gate:',
  '    dependencies:',
  '      local:',
  '        specifier: link:../local',
  '        version: link:../local',
  'packages:',
  "  '@airness/node@2.0.0':",
  '    resolution: {integrity: sha512-abc}',
  '  vitest@5.0.5:',
  '    resolution: {integrity: sha512-def}',
  '  remote@1.0.0:',
  '    resolution: {integrity: sha512-ghi, tarball: https://example.invalid/remote-1.0.0.tgz}',
  '  local@0.0.0:',
  '    resolution: {directory: ../local, type: directory}',
  '  forked@1.0.0:',
  '    resolution: {commit: abc, repo: https://example.invalid/forked.git, type: git}',
  '  native@1.0.0:',
  '    resolution: {integrity: sha512-jkl}',
  '    os: [linux]',
  '',
].join('\n')

// A workspace whose members declare production, optional and development dependencies, one through a link.
const WORKSPACE: string = [
  "lockfileVersion: '9.0'",
  'importers:',
  '  .:',
  '    devDependencies:',
  '      linter:',
  '        specifier: 1.0.0',
  '        version: 1.0.0',
  '      shared:',
  '        specifier: 1.0.0',
  '        version: 1.0.0',
  '  app:',
  '    dependencies:',
  '      framework:',
  '        specifier: 2.0.0',
  '        version: 2.0.0(peer@3.0.0)',
  '      sibling:',
  '        specifier: link:../lib',
  '        version: link:../lib',
  '    optionalDependencies:',
  '      accelerator:',
  '        specifier: 1.0.0',
  '        version: 1.0.0',
  '  lib:',
  '    dependencies:',
  '      shared:',
  '        specifier: 1.0.0',
  '        version: 1.0.0',
  'packages:',
  '  linter@1.0.0:',
  '    resolution: {integrity: sha512-a}',
  'snapshots:',
  '  linter@1.0.0:',
  '    dependencies:',
  '      parser: 1.0.0',
  '  parser@1.0.0: {}',
  '  framework@2.0.0(peer@3.0.0):',
  '    dependencies:',
  '      runtime: 1.0.0',
  '      peer: 3.0.0',
  '  runtime@1.0.0:',
  '    optionalDependencies:',
  '      binding: 1.0.0',
  '  binding@1.0.0: {}',
  '  peer@3.0.0: {}',
  '  accelerator@1.0.0: {}',
  '  shared@1.0.0: {}',
  '',
].join('\n')

// A member whose dependencies install packages under aliases, as `npm:` specifiers do, beside a tarball and a
// workspace link whose path holds an `@` of its own.
const ALIASES: string = [
  "lockfileVersion: '9.0'",
  'importers:',
  '  .:',
  '    dependencies:',
  '      glob:',
  '        specifier: 10.4.5',
  '        version: 10.4.5',
  '      strings:',
  '        specifier: npm:string-width@4.2.3',
  '        version: string-width@4.2.3',
  '      bundle:',
  '        specifier: https://example.invalid/bundle-1.0.0.tgz',
  '        version: https://example.invalid/bundle-1.0.0.tgz',
  '      ui:',
  '        specifier: link:packages/@acme/ui',
  '        version: link:packages/@acme/ui',
  'snapshots:',
  '  glob@10.4.5:',
  '    dependencies:',
  "      '@isaacs/cliui': 8.0.2",
  "  '@isaacs/cliui@8.0.2':",
  '    dependencies:',
  '      string-width-cjs: string-width@4.2.3',
  "      wrap-ansi-cjs: '@scoped/wrap-ansi@7.0.0'",
  '      dom: react-dom@18.0.0(react@18.0.0)',
  '  string-width@4.2.3:',
  '    dependencies:',
  '      strip-ansi: 6.0.1',
  '  strip-ansi@6.0.1: {}',
  "  '@scoped/wrap-ansi@7.0.0': {}",
  '  react-dom@18.0.0(react@18.0.0): {}',
  '  bundle@https://example.invalid/bundle-1.0.0.tgz: {}',
  '',
].join('\n')

describe('the lockfile', () => {
  it('splits a scoped key on its last at sign and drops the peers', () => {
    expect(splitPackageKey('@airness/node@2.0.0')).toEqual({ name: '@airness/node', version: '2.0.0' })
    expect(splitPackageKey('vitest@5.0.5(@types/node@26.6.5)')).toEqual({ name: 'vitest', version: '5.0.5' })
    expect(splitPackageKey('@scope/bare')).toEqual({ name: '@scope/bare', version: '' })
  })

  it('reads each importer with the version it resolved, without peers', () => {
    const read: Lockfile | undefined = readLockfile(LOCKFILE)
    expect(read?.importers.get('.')).toEqual([
      { name: '@airness/node', specifier: '2.0.0', version: '2.0.0', block: 'devDependencies' },
      { name: 'vitest', specifier: '5.0.5', version: '5.0.5', block: 'devDependencies' },
    ])
    expect(read?.importers.get('gate')).toEqual([
      { name: 'local', specifier: 'link:../local', version: 'link:../local', block: 'dependencies' },
    ])
  })

  it('tells a registry package from a tarball and a directory', () => {
    const registry: Pick<ResolvedPackage, 'source' | 'tarball' | 'isPlatformLimited'> = {
      source: 'registry',
      tarball: '',
      isPlatformLimited: false,
    }
    expect(readLockfile(LOCKFILE)?.packages).toEqual([
      { name: '@airness/node', version: '2.0.0', ...registry },
      { name: 'vitest', version: '5.0.5', ...registry },
      {
        name: 'remote',
        version: '1.0.0',
        source: 'tarball',
        tarball: 'https://example.invalid/remote-1.0.0.tgz',
        isPlatformLimited: false,
      },
      { name: 'local', version: '0.0.0', source: 'directory', tarball: '', isPlatformLimited: false },
      { name: 'forked', version: '1.0.0', source: 'git', tarball: '', isPlatformLimited: false },
      { name: 'native', version: '1.0.0', source: 'registry', tarball: '', isPlatformLimited: true },
    ])
    expect(readLockfile(LOCKFILE)?.rewrites).toEqual([])
    expect(readLockfile(LOCKFILE)?.roots).toEqual(['@airness/node@2.0.0', 'vitest@5.0.5(@types/node@26.6.5)'])
  })

  it('names every install-time rewrite the lockfile records', () => {
    const rewritten: string = [
      LOCKFILE,
      'overrides:',
      '  knip: npm:empty-npm-package@1.0.0',
      'patchedDependencies:',
      "  '@airness/node': {hash: abc, path: patches/node.patch}",
      'pnpmfileChecksum: sha256-abc',
      'snapshots:',
      "  '@airness/node@2.0.0(patch_hash=abc)':",
      '    dependencies:',
      '      knip: 6.42.1',
      '',
    ].join('\n')
    expect(readLockfile(rewritten)?.rewrites).toEqual([
      'pnpm-lock.yaml records patchedDependencies',
      'pnpm-lock.yaml records pnpmfileChecksum',
      'pnpm-lock.yaml resolves the patched @airness/node',
    ])
    expect(readLockfile(rewritten)?.overrides).toEqual({ knip: 'npm:empty-npm-package@1.0.0' })
    expect(readLockfile(rewritten)?.edges.get('@airness/node@2.0.0(patch_hash=abc)')).toEqual(['knip@6.42.1'])
  })

  it('reads nothing from text that is no lockfile', () => {
    expect(readLockfile('importers: [\n')).toBeUndefined()
    expect(readLockfile('lockfileVersion: 9\n')).toBeUndefined()
  })

  it('names why no lockfile was read: a missing file, the documents pnpm writes for config dependencies, or other text', () => {
    const environment: string = [
      '---',
      "lockfileVersion: '9.0'",
      'importers:',
      '  .:',
      '    configDependencies:',
      '      is-number:',
      '        specifier: 7.0.0',
      '        version: 7.0.0',
      '',
    ].join('\n')
    const twoDocuments: string = `${environment}---\n${LOCKFILE}`
    expect(readLockfile(twoDocuments)).toBeUndefined()
    expect(lockfileDefect(twoDocuments)).toBe(
      'pnpm-lock.yaml holds 2 YAML documents: pnpm writes a document before the lockfile for configDependencies ' +
        'or a package manager it installs, which the harness refuses; remove them and run pnpm install',
    )
    expect(lockfileDefect(undefined)).toBe('pnpm-lock.yaml is missing; run pnpm install to write it')
    expect(lockfileDefect('lockfileVersion: 9\n')).toContain('pnpm-lock.yaml is unreadable')
    expect(lockfileDefect('importers: [\n')).toContain('pnpm-lock.yaml is unreadable')
  })

  it('counts as production what member dependencies and optional dependencies reach, and nothing else', () => {
    const read: Lockfile | undefined = readLockfile(WORKSPACE)
    expect(read?.importers.get('app')?.map((dependency) => dependency.block)).toEqual([
      'dependencies',
      'dependencies',
      'optionalDependencies',
    ])
    expect(read?.productionRoots).toEqual(['framework@2.0.0(peer@3.0.0)', 'accelerator@1.0.0', 'shared@1.0.0'])
    expect(read === undefined ? undefined : productionKeys(read)).toEqual(
      new Set(['accelerator@1.0.0', 'binding@1.0.0', 'framework@2.0.0', 'peer@3.0.0', 'runtime@1.0.0', 'shared@1.0.0']),
    )
  })

  it('follows an alias to the package it installs, in a snapshot and in an importer, peers and scope included', () => {
    const read: Lockfile | undefined = readLockfile(ALIASES)
    expect(read?.edges.get('@isaacs/cliui@8.0.2')).toEqual([
      'string-width@4.2.3',
      '@scoped/wrap-ansi@7.0.0',
      'react-dom@18.0.0(react@18.0.0)',
    ])
    expect(read?.roots).toEqual([
      'glob@10.4.5',
      'string-width@4.2.3',
      'bundle@https://example.invalid/bundle-1.0.0.tgz',
    ])
    expect(read === undefined ? undefined : productionKeys(read)).toEqual(
      new Set([
        'glob@10.4.5',
        '@isaacs/cliui@8.0.2',
        'string-width@4.2.3',
        'strip-ansi@6.0.1',
        '@scoped/wrap-ansi@7.0.0',
        'react-dom@18.0.0',
        'bundle@https://example.invalid/bundle-1.0.0.tgz',
      ]),
    )
  })

  it('keeps the name and the version a member declares an aliased dependency with', () => {
    expect(
      readLockfile(ALIASES)
        ?.importers.get('.')
        ?.find((dependency) => dependency.name === 'strings'),
    ).toEqual({
      name: 'strings',
      specifier: 'npm:string-width@4.2.3',
      version: 'string-width@4.2.3',
      block: 'dependencies',
    })
  })

  it('tells a workspace link from a package, whatever its path holds', () => {
    expect(isLink('ui@link:packages/@acme/ui')).toBe(true)
    expect(isLink('@acme/ui@link:../ui')).toBe(true)
    expect(isLink('string-width@4.2.3')).toBe(false)
    expect(isLink('bundle@https://example.invalid/link:bundle.tgz')).toBe(false)
  })
})
