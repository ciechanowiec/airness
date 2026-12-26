// The type check of a Next.js application on a fresh checkout, which holds none of the types Next.js generates. The
// integration suite runs the same gate against the real Next.js.
import { describe, expect, it } from 'vitest'
import type { GateResult } from '@/gate-result.js'
import { types } from '@/lint/gate-types.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

const TSCONFIG: string = JSON.stringify({
  extends: '@airness/node/tsconfig.json',
  compilerOptions: { types: [], plugins: [{ name: 'next' }], paths: { '@/*': ['./src/*'] } },
  include: [
    'next-env.d.ts',
    '**/*.ts',
    '**/*.tsx',
    '**/*.mts',
    '**/*.cts',
    '.next/types/**/*.ts',
    '.next/dev/types/**/*.ts',
  ],
  exclude: ['node_modules', 'target'],
})

// An application whose one module is typed by the declaration a stand-in for `next typegen` writes.
const APPLICATION: Readonly<Record<string, string>> = {
  'tsconfig.json': TSCONFIG,
  'src/locale.ts': "import { locale } from 'generated-params'\n\nexport const current: Promise<string> = locale()\n",
}

const installed = (command: string): Readonly<Record<string, string>> => ({
  'node_modules/next/package.json': '{"name":"next","version":"16.4.2","bin":{"next":"bin.cjs"}}\n',
  'node_modules/next/bin.cjs': command,
})

const TYPEGEN: string = `if (process.argv[2] === 'typegen') {
  require('node:fs').writeFileSync(
    'next-env.d.ts',
    "declare module 'generated-params' { export const locale: () => Promise<string> }",
  )
}
`

const typesOf = (files: Readonly<Record<string, string>>, airness: unknown = {}): GateResult => {
  const root: string = temporaryProject({ ...APPLICATION, ...files })
  try {
    return types({ ...memberAt(root, { dependencies: { next: '16.4.2' }, airness }), hasOwnRuntime: true })
  } finally {
    removeProject(root)
  }
}

describe('types: a Next.js application on a fresh checkout', PROCESS_TIME, () => {
  it('generates the types of the application before it checks them', () => {
    expect(typesOf(installed(TYPEGEN)).findings).toEqual([])
  })

  it('fails when the types cannot be generated, with what Next.js printed', () => {
    const result: GateResult = typesOf(
      installed("console.error('the configuration is broken')\nprocess.exitCode = 1\n"),
    )
    expect(result.summary).toBe('Next.js could not generate its types')
    expect(result.findings.join('\n')).toContain('the configuration is broken')
  })

  it('generates them under the declared wrapper and after the declared preparation', () => {
    const files: Readonly<Record<string, string>> = {
      ...installed(
        `if (process.env.SERVICE !== 'started' || !require('node:fs').existsSync('prepared')) process.exit(1)\n${TYPEGEN}`,
      ),
      'prepare.cjs': "require('node:fs').writeFileSync('prepared', '')\n",
      'wrapper.cjs': `const { spawnSync } = require('node:child_process')
const [command, ...rest] = process.argv.slice(2)
process.exitCode = spawnSync(command, rest, { env: { ...process.env, SERVICE: 'started' }, stdio: 'inherit' }).status
`,
    }
    const airness: unknown = { pretest: ['node', 'prepare.cjs'], testWrapper: ['node', 'wrapper.cjs'] }
    expect(typesOf(files, airness).findings).toEqual([])
  })

  it('keeps Next.js from installing a missing type package, which it does outside CI', () => {
    expect(typesOf(installed(`if (process.env.CI !== '1') process.exit(1)\n${TYPEGEN}`)).findings).toEqual([])
  })

  it('fails when next is not installed', () => {
    expect(typesOf({}).summary).toBe('next could not be resolved from the member')
  })
})
