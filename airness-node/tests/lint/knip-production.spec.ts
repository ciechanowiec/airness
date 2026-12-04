// The production run of the dead-code gate against real projects in temporary working trees: an export or a
// production file that only a Vitest or a Playwright spec reaches fails every member, while an export production
// code uses, and the declared public interface, pass.
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import type { GateResult } from '@/gate-result.js'
import { layerDefaultsOf } from '@/layer.js'
import { knip } from '@/lint/gate-knip.js'
import { type LayerDefaults, readSettings } from '@/settings.js'
import {
  findingsOf,
  judged,
  LEDGER,
  MANIFEST,
  manifestFile,
  PLAYWRIGHT_MANIFEST,
  SCRIPT_REACH,
  scriptManifest,
  TOOL_TIMEOUT_MS,
  TSCONFIG,
  VITEST_REACH,
  WITH_DOUBLED,
} from '../helpers/knip-project.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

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

const MIGRATION_REASON: string = 'the start script runs the migration before the server'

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
})
