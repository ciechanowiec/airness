import { readFileSync } from 'node:fs'
import { isArray, readKey } from '@airness/node/json-shapes'
import { describe, expect, it } from 'vitest'

// The Maven side declares the files Payload generates in the assets of the Payload stack, and the node gates
// read them from this package's layer block, so the two lists name the same files.
const ASSET_DECLARATIONS: URL = new URL(
  '../../airness-payload-assets/src/main/resources/airness/generated/payload.txt',
  import.meta.url,
)
const MANIFEST: URL = new URL('../package.json', import.meta.url)

const sorted = (patterns: readonly string[]): readonly string[] =>
  patterns.toSorted((left: string, right: string): number => left.localeCompare(right, 'en'))

const declaredByAssets = (): readonly string[] =>
  readFileSync(ASSET_DECLARATIONS, 'utf8')
    .split('\n')
    .filter((line: string): boolean => line.length > 0 && !line.startsWith('#'))
    .map((line: string): string => line.split('\t', 1)[0] ?? '')

// A glob in the manifest writes each parenthesis of a directory name as `?`, the one character it matches, because
// the node gates read parentheses as a glob group.
const declaredByManifest = (): readonly string[] => {
  const manifest: unknown = JSON.parse(readFileSync(MANIFEST, 'utf8'))
  const declared: unknown = readKey(readKey(readKey(manifest, 'airness'), 'layer'), 'generatedArtefacts')
  return isArray(declared) ? declared.filter((entry: unknown): entry is string => typeof entry === 'string') : []
}

describe('the generated files of the Payload stack', () => {
  it('are the same files in the stack assets and in the layer block of the package manifest', () => {
    const assets: readonly string[] = declaredByAssets().map((pattern: string): string =>
      pattern.replaceAll(/[()]/gu, '?'),
    )
    expect(assets.length).toBeGreaterThan(0)
    expect(sorted(declaredByManifest())).toStrictEqual(sorted(assets))
  })
})
