// The production run of the dead-code gate against real projects in temporary working trees: an export or a
// production file that only a Vitest or a Playwright spec reaches fails every member, while an export production
// code uses, and the declared public interface, pass.
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { knip } from '@/gate-knip.js'
import type { GateResult } from '@/gate-result.js'
import { asRecord } from '@/json-shapes.js'
import { layerDefaultsOf } from '@/layer.js'
import { type LayerDefaults, readSettings } from '@/settings.js'
import { PROCESS_TIME } from './helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from './helpers/temporary-project.js'

// Each run starts knip twice, and each knip process reads the whole project.
const TOOL_TIMEOUT_MS: number = 90_000

const JSON_INDENT: number = 2

const TSCONFIG: string = `${JSON.stringify(
  {
    extends: '@airness/node/tsconfig.json',
    compilerOptions: { types: [], paths: { '@/*': ['./src/*'] }, outDir: 'dist' },
    include: ['**/*.ts', '**/*.tsx', '**/*.mts', '**/*.cts'],
    exclude: ['node_modules', 'dist', 'target'],
  },
  null,
  JSON_INDENT,
)}\n`

const MANIFEST: Readonly<Record<string, unknown>> = {
  name: 'ledger',
  private: true,
  type: 'module',
  main: 'src/refund.ts',
  devDependencies: { '@airness/node': '2.0.0', vitest: '5.0.5', '@vitest/coverage-v8': '5.0.5' },
}

const PLAYWRIGHT_MANIFEST: Readonly<Record<string, unknown>> = {
  ...MANIFEST,
  devDependencies: { ...asRecord(MANIFEST['devDependencies']), '@playwright/test': '1.64.1' },
}

const NEGATED: string = 'export const negated = (amount: number): number => -amount\n'

// Beside `negated`, an export that only a spec reaches.
const WITH_DOUBLED: string = `${NEGATED}\nexport const doubled = (amount: number): number => amount + amount\n`

// `refund` is the declared public interface, and `negated` an export production code uses.
const LEDGER: Readonly<Record<string, string>> = {
  'tsconfig.json': TSCONFIG,
  'vitest.config.mts': "import config from '@airness/node/vitest'\n\nexport default config\n",
  'src/refund.ts':
    "import { negated } from './amount.js'\n\nexport const refund = (paid: number): number => negated(paid)\n",
  'src/amount.ts': NEGATED,
  'tests/refund.spec.ts': [
    "import { expect, it } from 'vitest'",
    "import { refund } from '@/refund.js'",
    '',
    "it('refunds the amount paid', () => {",
    '  expect(refund(2)).toBe(-2)',
    '})',
    '',
  ].join('\n'),
}

const VITEST_REACH: Readonly<Record<string, string>> = {
  'src/amount.ts': WITH_DOUBLED,
  'tests/amount.spec.ts': [
    "import { expect, it } from 'vitest'",
    "import { doubled } from '@/amount.js'",
    '',
    "it('doubles an amount', () => {",
    '  expect(doubled(2)).toBe(4)',
    '})',
    '',
  ].join('\n'),
}

const PLAYWRIGHT_REACH: Readonly<Record<string, string>> = {
  'src/amount.ts': WITH_DOUBLED,
  'tests/e2e/amount.e2e.spec.ts': [
    "import { expect, test } from '@playwright/test'",
    "import { doubled } from '../../src/amount.js'",
    '',
    "test('doubles an amount', () => {",
    '  expect(doubled(2)).toBe(4)',
    '})',
    '',
  ].join('\n'),
}

// The tooling project beside a Java application: no unit suite, and no script but the sign-in setup the sweep runs.
const SIGN_IN_ONLY: Readonly<Record<string, string>> = {
  'tsconfig.json': TSCONFIG,
  'vitest.config.mts': "import config from '@airness/node/vitest'\n\nexport default config\n",
  'tests/e2e/sign-in.setup.ts': [
    "import { saveSweepSession } from '@airness/node/a11y'",
    "import { test } from '@playwright/test'",
    '',
    "test('signs in', async ({ page }) => {",
    "  await page.goto('/login')",
    '  await saveSweepSession(page)',
    '})',
    '',
  ].join('\n'),
}

const SIGN_IN_ONLY_MANIFEST: Readonly<Record<string, unknown>> = {
  name: 'tooling',
  private: true,
  type: 'module',
  devDependencies: { '@airness/node': '2.0.0', '@playwright/test': '1.64.1' },
}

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

// A framework application whose record only its configuration reaches: the framework boots from that file, which
// nothing in the application imports.
const FRAMEWORK_REACH: Readonly<Record<string, string>> = {
  'src/app.config.ts': "import { posts } from './records/posts.js'\n\nexport default { records: [posts] }\n",
  'src/records/posts.ts': "export const posts: { readonly slug: string } = { slug: 'posts' }\n",
}

// The seam a stack layer declares for the file its framework boots from.
const FRAMEWORK_LAYER: LayerDefaults = layerDefaultsOf({
  airness: { layer: { productionEntries: ['src/app.config.ts'] } },
})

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

// Shared logic under the sources that only a script reaches, a script the application runs before it serves, by a
// package script knip's production mode does not follow.
const SCRIPT_REACH: Readonly<Record<string, string>> = {
  'src/lib/migrate.ts': 'export const migrate = (version: number): number => version + 1\n',
  'scripts/migrate.ts': "import { migrate } from '../src/lib/migrate.js'\n\nmigrate(1)\n",
  'tests/migrate.spec.ts': [
    "import { expect, it } from 'vitest'",
    "import { migrate } from '@/lib/migrate.js'",
    '',
    "it('moves to the next version', () => {",
    '  expect(migrate(1)).toBe(2)',
    '})',
    '',
  ].join('\n'),
}

const MIGRATION_REASON: string = 'the start script runs the migration before the server'

// A member whose start runs the migration through a package script.
const scriptManifest = (entries: readonly unknown[]): Readonly<Record<string, unknown>> => ({
  ...MANIFEST,
  scripts: { migrate: 'node scripts/migrate.ts', start: 'pnpm run migrate && node src/refund.ts' },
  airness: { productionEntries: entries },
})

const manifestFile = (manifest: Readonly<Record<string, unknown>>): string =>
  `${JSON.stringify(manifest, null, JSON_INDENT)}\n`

const judged = (
  files: Readonly<Record<string, string>>,
  manifest: Readonly<Record<string, unknown>> = MANIFEST,
  base: Readonly<Record<string, string>> = LEDGER,
  layers: readonly LayerDefaults[] = [],
): GateResult => {
  const root: string = temporaryProject({ ...base, ...files, 'package.json': manifestFile(manifest) })
  try {
    return knip({ ...memberAt(root, manifest), settings: readSettings(manifest, layers) })
  } finally {
    removeProject(root)
  }
}

const findingsOf = (result: GateResult): string => result.findings.join('\n')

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

// A member nested in a directory whose tsconfig.json extends a package nothing installed, as a node project inside a
// Maven module sits under a repository root whose own packages are installed only after the module is built.
const nestedJudged = (): GateResult => {
  const nested: Readonly<Record<string, string>> = Object.fromEntries(
    Object.entries({ ...LEDGER, 'package.json': manifestFile(MANIFEST) }).map(
      ([file, content]: readonly [string, string]): readonly [string, string] => [`web/${file}`, content],
    ),
  )
  const root: string = temporaryProject({
    ...nested,
    'tsconfig.json': '{"extends": "uninstalled-configuration/tsconfig.json"}\n',
    'web/tsconfig.json': `${JSON.stringify({ compilerOptions: { paths: { '@/*': ['./src/*'] } } })}\n`,
    'web/node_modules/.modules.yaml': 'layoutVersion: 5\n',
  })
  try {
    return knip({ ...memberAt(path.join(root, 'web'), MANIFEST), settings: readSettings(MANIFEST, []) })
  } finally {
    removeProject(root)
  }
}

describe('knip production run', PROCESS_TIME, () => {
  it(
    'loads a nested member under its own tsconfig.json rather than the one of the directory around it',
    () => {
      const result: GateResult = nestedJudged()
      expect(findingsOf(result)).not.toContain('uninstalled-configuration')
      expect(result.ok).toBe(true)
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'fails an export only a Vitest spec imports, and names the repair',
    () => {
      const result: GateResult = judged(VITEST_REACH)
      expect(findingsOf(result)).toMatch(/doubled\s+src\/amount\.ts/u)
      expect(findingsOf(result)).toContain('Test each through the production code that uses it')
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'fails an export only a Playwright spec imports',
    () => {
      expect(findingsOf(judged(PLAYWRIGHT_REACH, PLAYWRIGHT_MANIFEST))).toMatch(/doubled\s+src\/amount\.ts/u)
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'passes an export production code uses and the export of the declared public interface',
    () => {
      const result: GateResult = judged(VITEST_REACH)
      expect(findingsOf(result)).not.toMatch(/negated\s/u)
      expect(findingsOf(result)).not.toMatch(/refund\s/u)
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'passes a member whose only script is the sign-in setup, without a unit suite to read the Vitest configuration',
    () => {
      expect(judged({}, SIGN_IN_ONLY_MANIFEST, SIGN_IN_ONLY).findings).toEqual([])
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'passes a member whose every export production code uses',
    () => {
      expect(judged({}).findings).toEqual([])
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'reports the findings of both runs when each fails',
    () => {
      const result: GateResult = judged({ ...VITEST_REACH, 'src/orphan.ts': 'export const orphan: number = 1\n' })
      expect(findingsOf(result)).toMatch(/^src\/orphan\.ts/mu)
      expect(findingsOf(result)).toMatch(/doubled\s+src\/amount\.ts/u)
      expect(result.summary).toBe(
        'dead code or an unused dependency was found; an export or a production file only tests reach was found',
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'refuses a leftover productionDeadCode key, naming the repair, beside the findings of both runs',
    () => {
      const result: GateResult = judged(VITEST_REACH, { ...MANIFEST, airness: { productionDeadCode: true } })
      expect(result.ok).toBe(false)
      expect(findingsOf(result)).toContain('package.json airness.productionDeadCode:')
      expect(findingsOf(result)).toContain('delete it')
      expect(findingsOf(result)).toMatch(/doubled\s+src\/amount\.ts/u)
      expect(result.summary).toBe(
        'an export or a production file only tests reach was found; ' +
          'the project declares a setting the harness no longer reads',
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'refuses a leftover productionDeadCode key on a member that passes both runs',
    () => {
      const result: GateResult = judged({}, { ...MANIFEST, airness: { productionDeadCode: false } })
      expect(result.summary).toBe('the project declares a setting the harness no longer reads')
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'fails a production file only a spec reaches, and leaves a test helper outside production to the specs',
    () => {
      const result: GateResult = judged({
        'src/sample.ts': 'export const sample: number = 2\n',
        'tests/helpers/sample.ts': "export { sample } from '@/sample.js'\n",
        'tests/sample.spec.ts': [
          "import { expect, it } from 'vitest'",
          "import { refund } from '@/refund.js'",
          "import { sample } from './helpers/sample.js'",
          '',
          "it('refunds a sample', () => {",
          '  expect(refund(sample)).toBe(-sample)',
          '})',
          '',
        ].join('\n'),
      })
      expect(findingsOf(result)).toMatch(/^src\/sample\.ts/mu)
      expect(findingsOf(result)).not.toContain('tests/helpers/sample.ts')
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    "counts a layer's framework configuration as a production entry point, and what only it reaches as used",
    () => {
      expect(findingsOf(judged(FRAMEWORK_REACH, MANIFEST, LEDGER, [FRAMEWORK_LAYER]))).not.toContain(
        'src/records/posts.ts',
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'leaves what only a framework configuration reaches to the tests where no layer names it',
    () => {
      expect(findingsOf(judged(FRAMEWORK_REACH))).toMatch(/^src\/records\/posts\.ts/mu)
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'counts a production entry point the project declares, and names it with its reason in the verdict',
    () => {
      const result: GateResult = judged(
        SCRIPT_REACH,
        scriptManifest([{ pattern: 'scripts/migrate.ts', reason: MIGRATION_REASON }]),
      )
      expect(result.ok).toBe(true)
      expect(result.summary).toContain(
        `production entry points the project declares: scripts/migrate.ts (${MIGRATION_REASON})`,
      )
      expect(result.output).toContain('scripts/migrate.ts')
    },
    TOOL_TIMEOUT_MS,
  )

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
