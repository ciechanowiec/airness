// The production run of the dead-code gate against real projects in temporary working trees, over the entries a
// layer or a member declares: shipped specifications, generated import maps, scripts and static Storybook builds.
import { describe, expect, it } from 'vitest'
import type { GateResult } from '@/gate-result.js'
import { asRecord } from '@/json-shapes.js'
import { layerDefaultsOf } from '@/layer.js'
import type { LayerDefaults } from '@/settings.js'
import {
  findingsOf,
  judged,
  LEDGER,
  MANIFEST,
  PLAYWRIGHT_MANIFEST,
  SCRIPT_REACH,
  scriptManifest,
  TOOL_TIMEOUT_MS,
  VITEST_REACH,
} from '../helpers/knip-project.js'
import { PROCESS_TIME } from '../helpers/process-time.js'

// A module only a specification under the sources reaches, as a harness package ships one.
const SHIPPED_REACH: Readonly<Record<string, string>> = {
  'src/boundary.ts': 'export const boundary = (amount: number): boolean => amount > 0\n',
  'src/boundary.e2e.spec.ts': [
    "import { expect, test } from '@playwright/test'",
    "import { boundary } from './boundary.js'",
    '',
    "test('admits a positive amount', () => {",
    '  expect(boundary(1)).toBe(true)',
    '})',
    '',
  ].join('\n'),
}

// A framework that loads the components its configuration names by path through a generated JavaScript map: the
// layer allows the map as hand-kept JavaScript and names it a production entry, by a glob that stands in for the
// parentheses of its route group.
const IMPORT_MAP_REACH: Readonly<Record<string, string>> = {
  'src/(admin)/importMap.js': "import { Panel } from '../components/panel.js'\n\nexport const importMap = { Panel }\n",
  'src/components/panel.ts': "export const Panel = (): string => 'panel'\n",
}

const IMPORT_MAP_LAYER: LayerDefaults = layerDefaultsOf({
  airness: {
    layer: {
      javascriptAllowlist: [{ pattern: String.raw`(^|/)src/\(admin\)/importMap\.js$`, runtime: 'node' }],
      productionEntries: ['src/?admin?/importMap.js'],
    },
  },
})

// What the production run reports, which follows the line that opens it.
const productionFindingsOf = (result: GateResult): string => findingsOf(result).split('Production run:', 2)[1] ?? ''

const EXPORT_REASON: string = 'the static export renders this story into the deployed site'

// A member with Storybook, whose static site build renders the home story: the page that story renders runs in
// production, while the sketch only the other story renders does not.
const storybookManifest = (entries: readonly unknown[]): Readonly<Record<string, unknown>> => ({
  ...MANIFEST,
  devDependencies: { ...asRecord(MANIFEST['devDependencies']), '@storybook/react-vite': '10.6.3' },
  airness: { productionEntries: entries },
})

const STORYBOOK_REACH: Readonly<Record<string, string>> = {
  '.storybook/main.ts': "export default { stories: ['../src/**/*.stories.ts'] }\n",
  'src/site/page.ts': "export const page = (): string => 'home'\n",
  'src/site/home.stories.ts':
    "import { page } from './page.js'\n\nexport default { title: 'Home' }\n\nexport const Home = { render: page }\n",
  'src/site/sketch.ts': "export const sketch = (): string => 'sketch'\n",
  'src/site/sketch.stories.ts':
    "import { sketch } from './sketch.js'\n\nexport default { title: 'Sketch' }\n\n" +
    'export const Sketch = { render: sketch }\n',
}

describe('knip production run', PROCESS_TIME, () => {
  it(
    'leaves what only an undeclared script reaches to the tests, and an entry without a reason undeclared',
    () => {
      expect(findingsOf(judged(SCRIPT_REACH, scriptManifest([])))).toMatch(/^src\/lib\/migrate\.ts/mu)
      expect(findingsOf(judged(SCRIPT_REACH, scriptManifest(['scripts/migrate.ts'])))).toMatch(
        /^src\/lib\/migrate\.ts/mu,
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'refuses a declared production entry point that names a test, whether by its root or by its name',
    () => {
      const result: GateResult = judged(
        { ...SCRIPT_REACH, 'src/lib/migrate.test.ts': 'export {}\n' },
        scriptManifest([
          { pattern: 'tests/**', reason: 'every spec' },
          { pattern: 'src/lib/*.test.ts', reason: 'a test beside its source' },
        ]),
      )
      expect(result.summary).toBe('a declared production entry point names a test')
      expect(findingsOf(result)).toContain('productionEntries entry "tests/**" names the test tests/migrate.spec.ts')
      expect(findingsOf(result)).toContain(
        'productionEntries entry "src/lib/*.test.ts" names the test src/lib/migrate.test.ts',
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'counts what a story the project declares as a production entry point renders as production code',
    () => {
      const result: GateResult = judged(
        STORYBOOK_REACH,
        storybookManifest([{ pattern: 'src/site/home.stories.ts', reason: EXPORT_REASON }]),
      )
      expect(productionFindingsOf(result)).not.toContain('src/site/page.ts')
      expect(productionFindingsOf(result)).toMatch(/^src\/site\/sketch\.ts/mu)
      expect(productionFindingsOf(result)).not.toContain('.stories.ts')
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'leaves what only a story renders to the tests when the project declares no story an entry point',
    () => {
      const result: GateResult = judged(STORYBOOK_REACH, storybookManifest([]))
      expect(productionFindingsOf(result)).toMatch(/^src\/site\/page\.ts/mu)
      expect(productionFindingsOf(result)).not.toContain('.stories.ts')
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'counts what an allowed JavaScript file a layer names a production entry imports as production code',
    () => {
      const result: GateResult = judged(IMPORT_MAP_REACH, MANIFEST, LEDGER, [IMPORT_MAP_LAYER])
      expect(productionFindingsOf(result)).not.toContain('src/components/panel.ts')
      expect(productionFindingsOf(result)).not.toMatch(/Panel\s/u)
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    "counts what a Next.js member's configuration imports as production code",
    () => {
      const next: Readonly<Record<string, unknown>> = {
        ...MANIFEST,
        dependencies: { next: '16.2.6' },
      }
      const result: GateResult = judged(
        {
          'next.config.ts':
            "import { origin } from './src/network.js'\n\nexport default { images: { path: origin } }\n",
          'src/network.ts': "export const origin: string = 'https://media.example.org'\n",
        },
        next,
      )
      expect(productionFindingsOf(result)).not.toContain('src/network.ts')
      expect(productionFindingsOf(result)).not.toMatch(/origin\s/u)
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    "keeps a Next.js member's aliased module, which the plugin reads from the configuration, as production code",
    () => {
      const next: Readonly<Record<string, unknown>> = { ...MANIFEST, dependencies: { next: '16.2.6' } }
      const result: GateResult = judged(
        {
          'next.config.ts':
            "export default { turbopack: { resolveAlias: { merge: { browser: './src/safe-merge.ts' } } } }\n",
          'src/safe-merge.ts': 'export default (left: number, right: number): number => left + right\n',
        },
        next,
      )
      expect(productionFindingsOf(result)).not.toContain('src/safe-merge.ts')
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'counts the specifications a harness package ships from its sources as production entry points',
    () => {
      const harness: Readonly<Record<string, unknown>> = { ...PLAYWRIGHT_MANIFEST, name: '@airness/node' }
      expect(findingsOf(judged(SHIPPED_REACH, harness))).not.toContain('src/boundary.ts')
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'leaves a specification under the sources of any other member to the tests',
    () => {
      expect(findingsOf(judged(SHIPPED_REACH, PLAYWRIGHT_MANIFEST))).toMatch(/^src\/boundary\.ts/mu)
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'judges the subdirectories of a member that declares itself whole as a source root',
    () => {
      const whole: Readonly<Record<string, unknown>> = {
        ...MANIFEST,
        main: 'lib/refund.ts',
        airness: { sourceRoots: ['.'] },
      }
      const moved: Readonly<Record<string, string>> = Object.fromEntries(
        Object.entries({ ...LEDGER, ...VITEST_REACH }).map(([file, content]: readonly [string, string]) => [
          file.replace(/^src\//u, 'lib/'),
          content.replace(/'@\/(\w+)\.js'/u, "'../lib/$1.js'"),
        ]),
      )
      const result: GateResult = judged({}, whole, moved)
      expect(findingsOf(result)).toMatch(/doubled\s+lib\/amount\.ts/u)
    },
    TOOL_TIMEOUT_MS,
  )
})
