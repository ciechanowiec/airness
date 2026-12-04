import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { ownSubpathSources, type SubpathPlugin } from '@/vitest/own-subpath-sources.js'

const ROOT: string = path.join(path.sep, 'work', 'package')
const MANIFEST: unknown = {
  imports: {
    '#src/*': { types: './src/*.ts', default: './dist/*.js' },
    '#declared/*': { types: './types/*.d.ts', default: './dist/*.js' },
    '#harness/*': './dist/*.js',
  },
}
const OWN: string = path.join(ROOT, 'src', 'gates', 'gate.ts')

describe('the resolution of a compiled package own subpath imports in its tests', () => {
  it('resolves an import the project makes to the source its types target names', () => {
    expect(ownSubpathSources(ROOT, MANIFEST).resolveId('#src/browser/run', OWN)).toBe(
      path.join(ROOT, 'src', 'browser', 'run.ts'),
    )
  })

  it('leaves the import a dependency makes of its own subpaths to the dependency', () => {
    const dependency: string = path.join(ROOT, 'node_modules', 'dep', 'dist', 'a.js')
    expect(ownSubpathSources(ROOT, MANIFEST).resolveId('#src/browser/run', dependency)).toBeNull()
    expect(ownSubpathSources(ROOT, MANIFEST).resolveId('#src/browser/run', undefined)).toBeNull()
    expect(
      ownSubpathSources(ROOT, MANIFEST).resolveId('#src/browser/run', path.join(path.sep, 'elsewhere', 'a.ts')),
    ).toBeNull()
  })

  it('maps only an entry whose types target is a source file, and only its own prefix', () => {
    const plugin: SubpathPlugin = ownSubpathSources(ROOT, MANIFEST)
    expect(plugin.resolveId('#declared/shape', OWN)).toBeNull()
    expect(plugin.resolveId('#harness/app-child', OWN)).toBeNull()
    expect(plugin.resolveId('./sibling.js', OWN)).toBeNull()
    expect(ownSubpathSources(ROOT, {}).resolveId('#src/browser/run', OWN)).toBeNull()
  })
})
