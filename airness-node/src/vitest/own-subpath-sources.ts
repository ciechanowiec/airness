// A package compiled by tsc imports across its own directories through `#` subpath imports, each naming the
// TypeScript source as its `types` target and the compiled file by default. A test of the package runs the source
// a change edits, never the last build of it, so the project's own imports of those subpaths resolve to the source.
// An import a dependency makes of its own subpaths keeps the dependency's resolution, since a published package
// ships its compiled files and not its source.
import path from 'node:path'
import { asRecord } from '#src/json-shapes'

/** The part of a Vite plugin this one fills: its name, its order, and how it resolves an import. */
export interface SubpathPlugin {
  readonly name: string
  readonly enforce: 'pre'
  readonly resolveId: (source: string, importer?: string) => string | null
}

const WILDCARD: string = '*'
const NODE_MODULES: string = `${path.sep}node_modules${path.sep}`

const isSourceTarget = (target: unknown): target is string =>
  typeof target === 'string' && target.endsWith('.ts') && !target.endsWith('.d.ts') && target.includes(WILDCARD)

/**
 * The plugin that resolves the project's own `#` subpath imports to the source their `types` target names.
 * @param directory the project directory.
 * @param manifest the project's `package.json`.
 * @returns the plugin.
 */
export const ownSubpathSources = (directory: string, manifest: unknown): SubpathPlugin => {
  const entries: readonly (readonly [string, string])[] = Object.entries(asRecord(asRecord(manifest)['imports']))
    .filter(([key]: [string, unknown]): boolean => key.startsWith('#') && key.endsWith(WILDCARD))
    .flatMap(([key, value]: [string, unknown]): (readonly [string, string])[] => {
      const target: unknown = asRecord(value)['types']
      return isSourceTarget(target) ? [[key.slice(0, -WILDCARD.length), target]] : []
    })
  const isOwnImporter = (importer: string): boolean =>
    importer.startsWith(`${directory}${path.sep}`) && !importer.includes(NODE_MODULES)
  return {
    name: 'airness-own-subpath-sources',
    enforce: 'pre',
    resolveId: (source: string, importer?: string): string | null => {
      if (importer === undefined || !isOwnImporter(importer)) {
        return null
      }
      const entry: readonly [string, string] | undefined = entries.find(
        ([prefix]: readonly [string, string]): boolean => source.startsWith(prefix),
      )
      if (entry === undefined) {
        return null
      }
      const [prefix, target]: readonly [string, string] = entry
      const at: number = target.indexOf(WILDCARD)
      return path.resolve(
        directory,
        `${target.slice(0, at)}${source.slice(prefix.length)}${target.slice(at + WILDCARD.length)}`,
      )
    },
  }
}
