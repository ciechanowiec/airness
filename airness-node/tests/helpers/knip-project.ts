// The ledger project the specs of the dead-code gate's production run plant their reaches in, and the run that
// judges it, shared by those specs.

import type { GateResult } from '@/gate-result.js'
import { asRecord } from '@/json-shapes.js'
import { knip } from '@/lint/gate-knip.js'
import { type LayerDefaults, readSettings } from '@/settings.js'
import { memberAt, removeProject, temporaryProject } from './temporary-project.js'

// Each run starts knip twice, and each knip process reads the whole project.
export const TOOL_TIMEOUT_MS: number = 90_000

const JSON_INDENT: number = 2

export const TSCONFIG: string = `${JSON.stringify(
  {
    extends: '@airness/node/tsconfig.json',
    compilerOptions: { types: [], paths: { '@/*': ['./src/*'] }, outDir: 'dist' },
    include: ['**/*.ts', '**/*.tsx', '**/*.mts', '**/*.cts'],
    exclude: ['node_modules', 'dist', 'target'],
  },
  null,
  JSON_INDENT,
)}\n`

export const MANIFEST: Readonly<Record<string, unknown>> = {
  name: 'ledger',
  private: true,
  type: 'module',
  main: 'src/refund.ts',
  devDependencies: { '@airness/node': '2.0.0', vitest: '5.0.5', '@vitest/coverage-v8': '5.0.5' },
}

export const PLAYWRIGHT_MANIFEST: Readonly<Record<string, unknown>> = {
  ...MANIFEST,
  devDependencies: { ...asRecord(MANIFEST['devDependencies']), '@playwright/test': '1.64.1' },
}

const NEGATED: string = 'export const negated = (amount: number): number => -amount\n'

// Beside `negated`, an export that only a spec reaches.
export const WITH_DOUBLED: string = `${NEGATED}\nexport const doubled = (amount: number): number => amount + amount\n`

// `refund` is the declared public interface, and `negated` an export production code uses.
export const LEDGER: Readonly<Record<string, string>> = {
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

export const VITEST_REACH: Readonly<Record<string, string>> = {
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

// Shared logic under the sources that only a script reaches, a script the application runs before it serves, by a
// package script knip's production mode does not follow.
export const SCRIPT_REACH: Readonly<Record<string, string>> = {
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

// A member whose start runs the migration through a package script.
export const scriptManifest = (entries: readonly unknown[]): Readonly<Record<string, unknown>> => ({
  ...MANIFEST,
  scripts: { migrate: 'node scripts/migrate.ts', start: 'pnpm run migrate && node src/refund.ts' },
  airness: { productionEntries: entries },
})

export const manifestFile = (manifest: Readonly<Record<string, unknown>>): string =>
  `${JSON.stringify(manifest, null, JSON_INDENT)}\n`

export const judged = (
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

export const findingsOf = (result: GateResult): string => result.findings.join('\n')
