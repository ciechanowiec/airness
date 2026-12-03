// The conforming project the analysis gate specs plant their defects in, shared by the specs of those gates.
import type { GateResult } from '@/gate-result.js'
import { removeProject, temporaryProject } from './temporary-project.js'

// Each analyzer starts a process that reads the whole project.
export const TOOL_TIMEOUT_MS: number = 60_000

export const JSON_INDENT: number = 2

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
  name: 'library',
  private: true,
  type: 'module',
  main: 'src/total.ts',
  scripts: { verify: 'mvn clean verify' },
  devDependencies: { '@airness/node': '2.0.0', vitest: '5.0.5', '@vitest/coverage-v8': '5.0.5' },
}

export const CONFORMING: Readonly<Record<string, string>> = {
  'package.json': `${JSON.stringify(MANIFEST, null, JSON_INDENT)}\n`,
  'tsconfig.json': TSCONFIG,
  'vitest.config.mts': "import config from '@airness/node/vitest'\n\nexport default config\n",
  'src/total.ts': 'export const total = (left: number, right: number): number => left + right\n',
  'tests/total.spec.ts': [
    "import { expect, it } from 'vitest'",
    "import { total } from '@/total.js'",
    '',
    "it('adds two amounts', () => {",
    '  expect(total(1, 2)).toBe(3)',
    '})',
    '',
  ].join('\n'),
}

export const withProject = (files: Readonly<Record<string, string>>, use: (root: string) => void): void => {
  const root: string = temporaryProject({ ...CONFORMING, ...files })
  try {
    use(root)
  } finally {
    removeProject(root)
  }
}

export const findingsOf = (result: GateResult): string => result.findings.join('\n')
