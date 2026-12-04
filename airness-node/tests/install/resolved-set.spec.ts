import { describe, expect, it } from 'vitest'
import type { InstalledPackage } from '@/install/installed-packages.js'
import { type Lockfile, type ResolvedPackage, readLockfile } from '@/install/lockfile.js'
import { type ResolvedSet, resolvedSetOf } from '@/install/resolved-set.js'

const PACKAGES: number = 2000

const FAN_OUT: number = 5

const nameOf = (index: number): string => `package-${String(index)}`

const keyOf = (index: number): string => `${nameOf(index)}@1.0.0`

const resolved = (index: number): ResolvedPackage => ({
  name: nameOf(index),
  version: '1.0.0',
  source: 'registry',
  tarball: '',
  isPlatformLimited: false,
})

// Each package depends on the next five, wrapping around, so the edges outnumber the packages fivefold and many
// edges reach a package another edge reached first.
const widelyShared: Lockfile = {
  importers: new Map(),
  packages: Array.from({ length: PACKAGES }, (_unused: unknown, index: number): ResolvedPackage => resolved(index)),
  roots: [keyOf(0), keyOf(1)],
  productionRoots: [],
  edges: new Map(
    Array.from({ length: PACKAGES }, (_unused: unknown, index: number): readonly [string, readonly string[]] => [
      keyOf(index),
      Array.from({ length: FAN_OUT }, (_edge: unknown, step: number): string =>
        keyOf((index * FAN_OUT + step + 1) % PACKAGES),
      ),
    ]),
  ),
  rewrites: [],
}

describe('the resolved set', () => {
  it('walks the ten thousand edges of a large monorepo lockfile and expects every package it reaches', () => {
    const set: ResolvedSet = resolvedSetOf(widelyShared, [])
    expect(set.missing).toHaveLength(PACKAGES)
    expect(set.elsewhere).toEqual([])
  })

  it('reaches each package once through a shared dependency and a cycle', () => {
    const installed: readonly InstalledPackage[] = [
      { name: nameOf(0), version: '1.0.0', directory: '/store/0', manifest: {} },
    ]
    const cyclic: Lockfile = {
      ...widelyShared,
      packages: [resolved(0), resolved(1), resolved(2), resolved(3)],
      roots: [keyOf(0)],
      productionRoots: [],
      edges: new Map([
        [keyOf(0), [keyOf(1), keyOf(2)]],
        [keyOf(1), [keyOf(2), keyOf(0)]],
        [keyOf(2), [keyOf(1)]],
      ]),
    }
    const set: ResolvedSet = resolvedSetOf(cyclic, installed)
    expect(set.installed.map((entry: InstalledPackage): string => entry.name)).toEqual([nameOf(0)])
    expect(set.missing.map((entry: ResolvedPackage): string => entry.name)).toEqual([nameOf(1), nameOf(2)])
    expect(set.elsewhere.map((entry: ResolvedPackage): string => entry.name)).toEqual([nameOf(3)])
  })

  it('expects a package a member installs under an alias, and what it depends on, here', () => {
    const read: Lockfile | undefined = readLockfile(
      [
        "lockfileVersion: '9.0'",
        'importers:',
        '  .:',
        '    dependencies:',
        '      strings:',
        '        specifier: npm:string-width@4.2.3',
        '        version: string-width@4.2.3',
        'packages:',
        '  string-width@4.2.3:',
        '    resolution: {integrity: sha512-a}',
        '  strip-ansi@6.0.1:',
        '    resolution: {integrity: sha512-b}',
        'snapshots:',
        '  string-width@4.2.3:',
        '    dependencies:',
        '      strip-ansi: 6.0.1',
        '  strip-ansi@6.0.1: {}',
        '',
      ].join('\n'),
    )
    expect(read).toBeDefined()
    const set: ResolvedSet = resolvedSetOf(read ?? widelyShared, [])
    expect(set.missing.map((entry: ResolvedPackage): string => entry.name)).toEqual(['string-width', 'strip-ansi'])
    expect(set.elsewhere).toEqual([])
  })
})
