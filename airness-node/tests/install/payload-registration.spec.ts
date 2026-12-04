// The Payload stack's registration in the node layer: the one place its package and module are named as data, the
// ESLint relaxations the harness grants it, and the wiring and release-age rules it is held to. Kept apart from the
// generic specs, which hold no stack name and inject the layer names they read, so that removing the stack removes
// this file and leaves their coverage whole.
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { gateById } from '@/cli/gates.js'
import type { GateResult } from '@/gate-result.js'
import { HARNESS_MODULES, HARNESS_PACKAGES, isHarnessPackage } from '@/harness-packages.js'
import type { DirectDependency, Lockfile, ResolvedPackage } from '@/install/lockfile.js'
import { releaseAgeSettingFindings } from '@/install/release-age.js'
import { type WiringInputs, wiringFindings } from '@/install/wiring-policy.js'
import { LAYER_NAMES, LAYER_PACKAGES, layerDefaultsOf } from '@/layer.js'
import { composeLayered } from '@/layer-lint-policy.js'
import { knip } from '@/lint/gate-knip.js'
import { readJson } from '@/project.js'
import { type LayerDefaults, readSettings } from '@/settings.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

const LAYER: string = '@airness/payload'

const SUITE: readonly DirectDependency[] = [
  { name: 'vitest', specifier: '5.0.5', version: '5.0.5', block: 'devDependencies' },
  { name: '@vitest/coverage-v8', specifier: '5.0.5', version: '5.0.5', block: 'devDependencies' },
]

const HARNESS: DirectDependency = {
  name: '@airness/node',
  specifier: '2.0.0',
  version: '2.0.0',
  block: 'devDependencies',
}

const lockfileOf = (
  importers: Readonly<Record<string, readonly DirectDependency[]>>,
  packages: readonly ResolvedPackage[],
): Lockfile => ({
  importers: new Map(Object.entries(importers)),
  packages,
  roots: [],
  productionRoots: [],
  edges: new Map(),
  rewrites: [],
})

const resolved = (name: string, version: string): ResolvedPackage => ({
  name,
  version,
  source: 'registry',
  tarball: '',
  isPlatformLimited: false,
})

const CONSUMER: WiringInputs = {
  memberPath: '.',
  manifest: { name: 'shop' },
  lockfile: lockfileOf({ '.': [HARNESS, ...SUITE] }, [resolved('@airness/node', '2.0.0')]),
  expected: new Map([['@airness/node', '2.0.0']]),
  pins: { vitest: '5.0.5', '@vitest/coverage-v8': '5.0.5' },
  hasSource: true,
  rewrites: [],
}

describe('the Payload registration', () => {
  it('registers @airness/payload as the one stack layer, built by airness-payload-node', () => {
    expect(LAYER_PACKAGES).toEqual({ [LAYER]: 'eu.ciechanowiec:airness-payload-node' })
    expect(HARNESS_MODULES.get(LAYER)).toBe('eu.ciechanowiec:airness-payload-node')
    expect(HARNESS_PACKAGES).toEqual(['@airness/node', LAYER])
    expect(isHarnessPackage(LAYER)).toBe(true)
  })

  it('leaves the Payload gates to the Payload package', () => {
    expect(gateById('payload-defaults')).toBeUndefined()
  })

  it('lets a Payload project exclude the Payload package from the release-age floor', () => {
    expect(
      releaseAgeSettingFindings({
        minimumReleaseAge: 1440,
        minimumReleaseAgeStrict: true,
        minimumReleaseAgeExclude: ['@airness/node', `${LAYER}@1.4.0`],
      }),
    ).toEqual([])
  })

  it('admits the relaxations the harness lists for the Payload layer, for exactly the files it lists', () => {
    const node: readonly unknown[] = [
      {
        rules: {
          'unicorn/filename-case': ['error', { cases: { kebabCase: true } }],
          'unicorn/no-top-level-side-effects': 'error',
        },
      },
      { files: ['**/*.ts'], rules: { 'functional/immutable-data': ['error', { ignoreAccessorPattern: [] }] } },
    ]
    const blocks: readonly unknown[] = [
      { files: ['src/payload.config.ts'], rules: { 'unicorn/no-top-level-side-effects': 'off' } },
      {
        files: ['src/migrations/**/*.ts'],
        rules: { 'unicorn/filename-case': ['error', { cases: { kebabCase: true, snakeCase: true } }] },
      },
      {
        files: ['src/hooks/**'],
        rules: { 'functional/immutable-data': ['error', { ignoreAccessorPattern: ['req.context.*.**'] }] },
      },
    ]
    expect(LAYER_NAMES).toContain(LAYER)
    expect(composeLayered(node, [{ name: LAYER, config: [...node, ...blocks] }])).toHaveLength(node.length + 3)
    for (const block of blocks) {
      expect(() => composeLayered(node, [{ name: 'other-layer', config: [...node, block] }])).toThrow(
        'stack layer other-layer weakens the node rule',
      )
    }
    expect(() =>
      composeLayered(node, [
        {
          name: LAYER,
          config: [...node, { files: ['src/**'], rules: { 'unicorn/no-top-level-side-effects': 'off' } }],
        },
      ]),
    ).toThrow('unicorn/no-top-level-side-effects')
  })
})

describe('the wiring of the Payload package', () => {
  it('holds it to the version of airness-parent-payload, which only a Payload module names', () => {
    const lockfile: Lockfile = lockfileOf({ '.': SUITE }, [
      resolved('@airness/node', '2.0.0'),
      resolved(LAYER, '1.4.0'),
    ])
    expect(wiringFindings({ ...CONSUMER, lockfile })).toEqual([
      `pnpm-lock.yaml resolves ${LAYER} 1.4.0, but no parent in the module's chain names a version of it`,
    ])
    expect(
      wiringFindings({
        ...CONSUMER,
        lockfile,
        expected: new Map([
          ['@airness/node', '2.0.0'],
          [LAYER, '1.4.0'],
        ]),
      }),
    ).toEqual([])
  })

  it('lets airness-payload-node link the package to itself at its own version, and refuses a poser', () => {
    const self: DirectDependency = { name: LAYER, specifier: 'link:.', version: 'link:.', block: 'devDependencies' }
    const library: WiringInputs = {
      ...CONSUMER,
      manifest: { name: LAYER, version: '2.0.0-SNAPSHOT' },
      lockfile: lockfileOf({ '.': [self, HARNESS, ...SUITE] }, [resolved('@airness/node', '2.0.0')]),
      moduleVersion: '2.0.0-SNAPSHOT',
      module: 'eu.ciechanowiec:airness-payload-node',
    }
    expect(wiringFindings(library)).toEqual([])
    expect(wiringFindings({ ...library, module: 'com.example:shop' }).join('\n')).toContain(
      `package.json names the package ${LAYER}, which only the module eu.ciechanowiec:airness-payload-node builds`,
    )
  })
})

// The layer defaults the Payload package declares, read from its manifest in this repository.
const PAYLOAD_LAYER: LayerDefaults = layerDefaultsOf(
  readJson(path.join(import.meta.dirname, '..', '..', '..', 'airness-payload-node', 'package.json')),
)

// Each run starts knip twice, and each knip process reads the whole project.
const TOOL_TIMEOUT_MS: number = 90_000

const PAYLOAD_MANIFEST: Readonly<Record<string, unknown>> = {
  name: 'site',
  private: true,
  type: 'module',
  dependencies: { payload: '3.92.1' },
  devDependencies: { '@airness/node': '2.0.0', vitest: '5.0.5', '@vitest/coverage-v8': '5.0.5' },
}

// A collection that only the Payload configuration reaches, which the admin panel and the API boot from.
const PAYLOAD_SITE: Readonly<Record<string, string>> = {
  'package.json': `${JSON.stringify(PAYLOAD_MANIFEST)}\n`,
  'tsconfig.json': `${JSON.stringify({ extends: '@airness/node/tsconfig.json', include: ['**/*.ts'] })}\n`,
  'src/payload.config.ts':
    "import { posts } from './collections/posts.js'\n\nexport default { collections: [posts] }\n",
  'src/collections/posts.ts': "export const posts: { readonly slug: string } = { slug: 'posts' }\n",
}

const knipFindings = (layer: LayerDefaults): string => {
  const root: string = temporaryProject(PAYLOAD_SITE)
  try {
    const result: GateResult = knip({
      ...memberAt(root, PAYLOAD_MANIFEST),
      settings: readSettings(PAYLOAD_MANIFEST, [layer]),
    })
    return result.findings.join('\n')
  } finally {
    removeProject(root)
  }
}

describe('the Payload configuration in the production run of knip', PROCESS_TIME, () => {
  it(
    'counts a collection only the configuration reaches as production code',
    () => {
      expect(PAYLOAD_LAYER.productionEntries).toContain('src/payload.config.ts')
      expect(knipFindings(PAYLOAD_LAYER)).not.toContain('src/collections/posts.ts')
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    "passes over the configuration named as an entry while knip's Payload plugin reads it as a tool's",
    () => {
      expect(knipFindings({ ...PAYLOAD_LAYER, knipConfigPlugins: [] })).toMatch(/^src\/collections\/posts\.ts/mu)
    },
    TOOL_TIMEOUT_MS,
  )
})

describe('the image probe of the Payload layer', () => {
  it('asks a booted image for the endpoint Payload answers by reading its default auth collection', () => {
    expect(readSettings({}, [PAYLOAD_LAYER]).imageProbes).toEqual(['/api/users/init'])
  })
})
