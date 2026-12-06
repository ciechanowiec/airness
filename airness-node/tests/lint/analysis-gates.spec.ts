// The architecture and type-coverage gates against real projects in temporary working trees: one conforming
// project, and one planted defect per gate.
import { describe, expect, it } from 'vitest'
import type { GateResult } from '@/gate-result.js'
import { architecture } from '@/lint/gate-architecture.js'
import { typeCoverage } from '@/lint/gate-type-coverage.js'
import type { Member } from '@/project.js'
import {
  CONFORMING,
  findingsOf,
  JSON_INDENT,
  MANIFEST,
  TOOL_TIMEOUT_MS,
  TSCONFIG,
  withProject,
} from '../helpers/analysis-project.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

// The most authored script files the gate lets one directory under a source root hold.
const DIRECTORY_LIMIT: number = 40

// The files of one directory under the source root, as many as asked, each a module of its own.
const held = (count: number): Readonly<Record<string, string>> =>
  Object.fromEntries(
    Array.from({ length: count }, (_: unknown, index: number): [string, string] => [
      `src/many/part-${String(index)}.ts`,
      `export const part${String(index)}: number = ${String(index)}\n`,
    ]),
  )

describe('arch', PROCESS_TIME, () => {
  it(
    'lets a declared CloudFront function import the module its runtime provides, and nothing else',
    () => {
      const manifest: Readonly<Record<string, unknown>> = {
        ...MANIFEST,
        airness: {
          sourceRoots: ['edge'],
          javascriptAllowlist: [
            { pattern: String.raw`^edge/function\.cjs$`, runtime: 'cloudfront-js-2.0', reason: 'the edge runtime' },
          ],
        },
      }
      withProject(
        {
          'package.json': `${JSON.stringify(manifest, null, JSON_INDENT)}\n`,
          'edge/function.cjs': "const cf = require('cloudfront')\n\nmodule.exports = { cf }\n",
        },
        (root: string): void => {
          expect(findingsOf(architecture(memberAt(root, manifest)))).not.toContain('not-to-unresolvable')
        },
      )
      withProject(
        {
          'package.json': `${JSON.stringify(manifest, null, JSON_INDENT)}\n`,
          'edge/function.cjs': "const cf = require('cloudfront')\n\nmodule.exports = { cf }\n",
          'src/edge.ts': "import cf from 'cloudfront'\n\nexport const edge = cf\n",
        },
        (root: string): void => {
          expect(findingsOf(architecture(memberAt(root, manifest)))).toContain('not-to-unresolvable')
        },
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'passes acyclic modules and fails a cycle',
    () => {
      withProject({}, (root: string): void => {
        expect(architecture(memberAt(root)).ok).toBe(true)
      })
      withProject(
        {
          'src/first.ts': "import { second } from './second.js'\n\nexport const first = (): number => second()\n",
          'src/second.ts': "import { first } from './first.js'\n\nexport const second = (): number => first()\n",
        },
        (root: string): void => {
          expect(findingsOf(architecture(memberAt(root)))).toContain('no-circular')
        },
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'fails a directory under a source root that holds more source files than one area takes',
    () => {
      withProject(held(DIRECTORY_LIMIT), (root: string): void => {
        expect(architecture(memberAt(root)).ok).toBe(true)
      })
      withProject(held(DIRECTORY_LIMIT + 1), (root: string): void => {
        expect(findingsOf(architecture(memberAt(root)))).toContain('src/many holds 41 source files')
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'holds a Next.js application to its application layer, and a declared floor to purity',
    () => {
      const layered: Readonly<Record<string, string>> = {
        'src/app/page.ts': 'export const page = 1\n',
        'src/lib/price.ts': "import { page } from '../app/page.js'\n\nexport const price = (): number => page\n",
      }
      const floor: Readonly<Record<string, unknown>> = {
        ...MANIFEST,
        airness: { pureLogicRoots: [{ pattern: 'src/lib', reason: 'the pricing rules' }] },
      }
      withProject(layered, (root: string): void => {
        expect(architecture(memberAt(root)).ok).toBe(true)
        const findings: string = findingsOf(architecture({ ...memberAt(root, floor), hasOwnRuntime: true }))
        expect(findings).toContain('nothing-imports-app')
        expect(findings).toContain('pure-logic-stays-pure')
      })
      withProject(
        {
          'src/document-types.ts': 'export interface Document { readonly amount: number }\n',
          'src/lib/price.ts':
            "import type { Document } from '../document-types.js'\nexport const price = (doc: Document): number => doc.amount\n",
        },
        (root: string): void => {
          expect(architecture(memberAt(root, floor)).ok).toBe(true)
        },
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'fails production code under any production root that imports test code, by a relative path or an alias',
    () => {
      const aliased: string = `${JSON.stringify(
        {
          extends: '@airness/node/tsconfig.json',
          compilerOptions: { types: [], paths: { '@/*': ['./src/*'], '@tests/*': ['./tests/*'] }, outDir: 'dist' },
          include: ['**/*.ts'],
          exclude: ['node_modules', 'dist', 'target'],
        },
        null,
        JSON_INDENT,
      )}\n`
      const rooted: Readonly<Record<string, unknown>> = { ...MANIFEST, airness: { sourceRoots: ['lib/'] } }
      withProject(
        {
          'package.json': `${JSON.stringify(rooted, null, JSON_INDENT)}\n`,
          'tsconfig.json': aliased,
          'tests/helpers/fixtures.ts': 'export const ORDER: number = 1\n',
          'tests/helpers/fixtures.spec.ts': "import { ORDER } from './fixtures.js'\n\nexport const used = ORDER\n",
          'src/orders.ts': "import { ORDER } from '@tests/helpers/fixtures.js'\n\nexport const order = ORDER\n",
          'lib/auth.ts': "import { ORDER } from '../tests/helpers/fixtures.js'\n\nexport const auth = ORDER\n",
        },
        (root: string): void => {
          const findings: readonly string[] = architecture(memberAt(root, rooted)).findings.filter(
            (finding: string): boolean => finding.includes('production-imports-no-test-code'),
          )
          expect(findings.join('\n')).toContain('src/orders.ts')
          expect(findings.join('\n')).toContain('lib/auth.ts')
          expect(findings.join('\n')).not.toContain('fixtures.spec.ts')
        },
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'fails production code under any production root that imports a development-only dependency',
    () => {
      const rooted: Readonly<Record<string, unknown>> = { ...MANIFEST, airness: { sourceRoots: ['lib/'] } }
      withProject(
        {
          'package.json': `${JSON.stringify(rooted, null, JSON_INDENT)}\n`,
          'src/orders.ts': "import { expect } from 'vitest'\n\nexport const order = expect\n",
          'lib/auth.ts': "import { expect } from 'vitest'\n\nexport const auth = expect\n",
          'lib/auth.spec.ts': "import { expect } from 'vitest'\n\nexport const checked = expect\n",
        },
        (root: string): void => {
          const findings: string = architecture(memberAt(root, rooted))
            .findings.filter((finding: string): boolean => finding.includes('not-to-dev-dep'))
            .join('\n')
          expect(findings).toContain('src/orders.ts')
          expect(findings).toContain('lib/auth.ts')
          expect(findings).not.toContain('auth.spec.ts')
        },
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'fails a production stylesheet that loads a development-only dependency, and names the package to move',
    () => {
      const styled: Readonly<Record<string, unknown>> = { ...MANIFEST, airness: { sourceRoots: ['src/'] } }
      withProject(
        {
          'package.json': `${JSON.stringify(styled, null, JSON_INDENT)}\n`,
          'src/app.ts': 'export const app: number = 1\n',
          'src/app.css': '@import "vitest/style.css";\n',
        },
        (root: string): void => {
          const result: GateResult = architecture(memberAt(root, styled))
          expect(result.ok).toBe(false)
          expect(result.summary).toBe('a production stylesheet loads a development-only dependency')
          expect(result.findings).toContain(
            'src/app.css: @import "vitest/style.css" ships vitest, a development-only dependency; ' +
              'move it to dependencies, so the third-party notices name it',
          )
        },
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'refuses a Next.js routes directory at the member root, and tells the agent to move it under src',
    () => {
      const next: Readonly<Record<string, unknown>> = { ...MANIFEST, dependencies: { next: '16.0.0' } }
      const nextMemberAt = (root: string): Member => ({ ...memberAt(root, next), hasOwnRuntime: true })
      withProject(
        {
          'package.json': `${JSON.stringify(next, null, JSON_INDENT)}\n`,
          'app/layout.tsx': 'export const layout = 1\n',
          'pages/index.tsx': 'export const index = 1\n',
        },
        (root: string): void => {
          const result: GateResult = architecture(nextMemberAt(root))
          expect(result.ok).toBe(false)
          expect(findingsOf(result)).toContain('app/: move the Next.js routes directory under src/ (src/app/)')
          expect(findingsOf(result)).toContain('pages/: move the Next.js routes directory under src/ (src/pages/)')
        },
      )
      withProject(
        {
          'package.json': `${JSON.stringify(next, null, JSON_INDENT)}\n`,
          'app/layout.tsx': 'export const layout = 1\n',
          'src/first.ts': "import { second } from './second.js'\n\nexport const first = (): number => second()\n",
          'src/second.ts': "import { first } from './first.js'\n\nexport const second = (): number => first()\n",
        },
        (root: string): void => {
          const findings: string = findingsOf(architecture(nextMemberAt(root)))
          expect(findings).toContain('app/: move the Next.js routes directory under src/ (src/app/)')
          expect(findings).toContain('no-circular')
        },
      )
      withProject(
        {
          'package.json': `${JSON.stringify(next, null, JSON_INDENT)}\n`,
          'src/app/layout.tsx': 'export const a = 1\n',
        },
        (root: string): void => {
          expect(architecture(nextMemberAt(root)).ok).toBe(true)
        },
      )
      withProject({ 'app/layout.tsx': 'export const layout = 1\n' }, (root: string): void => {
        expect(architecture(memberAt(root)).ok).toBe(true)
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it('passes a member with no source directory', () => {
    withProject({}, (root: string): void => {
      expect(
        architecture({ ...memberAt(root), settings: { ...memberAt(root).settings, sourceRoots: ['absent'] } }).summary,
      ).toBe('the member holds no source directory to cruise')
    })
  })
})

describe('type-coverage', PROCESS_TIME, () => {
  it(
    'passes fully typed logic and fails an explicit any',
    () => {
      withProject({}, (root: string): void => {
        expect(typeCoverage(memberAt(root)).ok).toBe(true)
      })
      const unexcluded: string = TSCONFIG.replace(/,\n {2}"exclude": \[[^\]]*\]/u, '')
      withProject(
        { 'src/loose.ts': 'export const loose = (value: any): number => value.length\n', 'tsconfig.json': unexcluded },
        (root: string): void => {
          expect(findingsOf(typeCoverage(memberAt(root)))).toContain('src/loose.ts')
        },
      )
    },
    TOOL_TIMEOUT_MS,
  )
})

describe('type-coverage over tests alone', PROCESS_TIME, () => {
  it(
    'is not applicable to a member whose only TypeScript is its tests',
    () => {
      const root: string = temporaryProject({
        ...Object.fromEntries(
          Object.entries(CONFORMING).filter(([file]: readonly [string, string]) => file !== 'src/total.ts'),
        ),
        'tests/total.spec.ts':
          "import { expect, it } from 'vitest'\n\nit('adds two amounts', () => {\n  expect(1 + 2).toBe(3)\n})\n",
      })
      try {
        const result: GateResult = typeCoverage(memberAt(root))
        expect([result.ok, result.isApplicable, result.summary]).toStrictEqual([
          true,
          false,
          'the member holds no hand-written logic to measure',
        ])
      } finally {
        removeProject(root)
      }
    },
    TOOL_TIMEOUT_MS,
  )
})
