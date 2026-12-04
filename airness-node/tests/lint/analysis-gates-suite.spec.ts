// The dead-code and suite gates against real projects in temporary working trees, and the settings and the
// configuration of its own a project hands them: one conforming project, and one planted defect per gate.
import { describe, expect, it } from 'vitest'
import { type Gate, gateById } from '@/cli/gates.js'
import type { GateResult } from '@/gate-result.js'
import { asRecord as asRecordOf } from '@/json-shapes.js'
import { architecture } from '@/lint/gate-architecture.js'
import { knip } from '@/lint/gate-knip.js'
import { typeCoverage } from '@/lint/gate-type-coverage.js'
import type { Member } from '@/project.js'
import { tests } from '@/run/gate-tests.js'
import {
  CONFORMING,
  findingsOf,
  JSON_INDENT,
  MANIFEST,
  TOOL_TIMEOUT_MS,
  withProject,
} from '../helpers/analysis-project.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

// A layer package these specs name as a layer: a fixture's, so the seam is measured whatever the harness registers.
const LAYER: string = 'layer-a'

// A function with a branch no conforming spec covers, so a file holding it falls below the floor.
const SIGN_SOURCE: string =
  'export const sign = (value: number): string => {\n  if (value < 0) {\n    return "negative"\n  }\n' +
  '  return "positive"\n}\n'

// The gate as node-gate runs it, through the registry, with the layers and the configuration it reads by default.
const registered = async (id: string, member: Member): Promise<GateResult> => {
  const gate: Gate | undefined = gateById(id)
  if (gate === undefined) {
    throw new Error(`the registry ships no gate ${id}`)
  }
  return await gate.run(member, { evidenceDirectory: undefined })
}

describe('knip', PROCESS_TIME, () => {
  it('counts a supplied Vite transform peer as used by the declared test engine', () => {
    const manifest: Readonly<Record<string, unknown>> = {
      ...MANIFEST,
      devDependencies: { ...asRecordOf(MANIFEST['devDependencies']), esbuild: '0.28.2' },
    }
    withProject({ 'package.json': JSON.stringify(manifest) }, (root: string): void => {
      expect(knip(memberAt(root, manifest)).ok).toBe(true)
      const withoutTests: Readonly<Record<string, unknown>> = { devDependencies: { esbuild: '0.28.2' } }
      expect(findingsOf(knip(memberAt(root, withoutTests)))).toContain('esbuild')
    })
  })

  it(
    'fails an unused Vite peer declared for production, which no test engine loads',
    () => {
      const manifest: Readonly<Record<string, unknown>> = { ...MANIFEST, dependencies: { yaml: '2.9.1' } }
      withProject({ 'package.json': JSON.stringify(manifest) }, (root: string): void => {
        expect(findingsOf(knip(memberAt(root, manifest)))).toContain('yaml')
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'counts a stylesheet preprocessor declared in any block as used beside a stylesheet it compiles',
    () => {
      const manifest: Readonly<Record<string, unknown>> = { ...MANIFEST, dependencies: { sass: '1.99.0' } }
      const styled: Readonly<Record<string, string>> = {
        'package.json': JSON.stringify(manifest),
        'src/theme.scss': '$gap: 1rem;\n',
        'src/total.ts': `import './theme.scss'\n\n${CONFORMING['src/total.ts'] ?? ''}`,
      }
      withProject(styled, (root: string): void => {
        expect(knip(memberAt(root, manifest)).ok).toBe(true)
      })
    },
    TOOL_TIMEOUT_MS,
  )
  it(
    'passes a project whose every file and export is used, and fails an unused file',
    () => {
      withProject({}, (root: string): void => {
        expect(knip(memberAt(root)).findings).toEqual([])
      })
      withProject({ 'src/orphan.ts': 'export const orphan = 1\n' }, (root: string): void => {
        expect(findingsOf(knip(memberAt(root)))).toContain('src/orphan.ts')
        expect(findingsOf(knip({ ...memberAt(root), siblingPaths: ['src'] }))).not.toContain('src/orphan.ts')
      })
      const harness: string = JSON.stringify({ ...MANIFEST, name: '@airness/node', dependencies: { oxlint: '1.89.0' } })
      withProject({ 'package.json': `${harness}\n` }, (root: string): void => {
        expect(knip(memberAt(root, JSON.parse(harness))).findings).toEqual([])
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'leaves a nested member to its own run, at a workspace root',
    () => {
      // The member's test configuration cannot load outside its own environment, as a configuration that reads
      // the member's variables cannot.
      const member: Readonly<Record<string, unknown>> = {
        name: 'member-a',
        private: true,
        type: 'module',
        devDependencies: { vitest: '5.0.5' },
      }
      withProject(
        {
          'pnpm-workspace.yaml': 'packages:\n  - member-a\n',
          'member-a/package.json': `${JSON.stringify(member, null, JSON_INDENT)}\n`,
          'member-a/vitest.config.mts': "throw new Error('the member environment is missing')\n",
        },
        (root: string): void => {
          const result: GateResult = knip({ ...memberAt(root), siblingPaths: ['member-a'] })
          expect(findingsOf(result)).not.toContain('member-a')
          expect(result.ok).toBe(true)
        },
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'counts a declared layer package as used only while the harness names it as a layer',
    async () => {
      const layered: Readonly<Record<string, unknown>> = {
        ...MANIFEST,
        devDependencies: { ...asRecordOf(MANIFEST['devDependencies']), [LAYER]: '2.0.0' },
      }
      // Installed, as a declared layer always is by the time a gate runs: the layer seams read it from there.
      const root: string = temporaryProject({
        ...CONFORMING,
        'package.json': `${JSON.stringify(layered, null, JSON_INDENT)}\n`,
        [`node_modules/${LAYER}/package.json`]: JSON.stringify({ name: LAYER, version: '2.0.0' }),
      })
      try {
        expect(knip(memberAt(root, layered), [LAYER]).findings).toEqual([])
        expect(findingsOf(await registered('knip', memberAt(root, layered)))).toContain(LAYER)
      } finally {
        removeProject(root)
      }
    },
    TOOL_TIMEOUT_MS,
  )
})

describe('tests', PROCESS_TIME, () => {
  it(
    'passes a suite that covers its source and fails a file below the floor',
    () => {
      withProject({}, (root: string): void => {
        expect(tests(memberAt(root)).findings).toEqual([])
      })
      withProject(
        {
          'src/sign.ts':
            'export const sign = (value: number): string => {\n  if (value < 0) {\n    return "negative"\n  }\n' +
            '  return "positive"\n}\n',
        },
        (root: string): void => {
          expect(findingsOf(tests(memberAt(root)))).toContain('src/sign.ts')
        },
      )
    },
    TOOL_TIMEOUT_MS,
  )

  it('fails a member whose Vitest cannot be resolved', () => {
    withProject(
      { 'node_modules/vitest/package.json': '{"name":"vitest","exports":{".":"./index.js"}}\n' },
      (root: string): void => {
        expect(tests(memberAt(root)).summary).toBe('vitest could not be resolved from the member')
      },
    )
  })

  it('passes a member that holds no measured source without running a suite', () => {
    withProject({}, (root: string): void => {
      expect(tests({ ...memberAt(root), settings: { ...memberAt(root).settings, sourceRoots: [] } }).summary).toBe(
        'the member holds no source the floor measures, so there is no suite to run',
      )
    })
  })
})

describe('type-coverage settings', PROCESS_TIME, () => {
  it('refuses type-coverage options a project sets for itself', () => {
    withProject({}, (root: string): void => {
      expect(typeCoverage(memberAt(root, { typeCoverage: { ignoreCatch: true } })).findings).toEqual([
        'package.json typeCoverage: type-coverage is configured by Airness; remove the key',
      ])
    })
  })
})

describe('a project configuration of its own', PROCESS_TIME, () => {
  const Sign: string = SIGN_SOURCE
  const Cycle: Readonly<Record<string, string>> = {
    'src/first.ts': "import { second } from './second.js'\n\nexport const first = (): number => second()\n",
    'src/second.ts': "import { first } from './first.js'\n\nexport const second = (): number => first()\n",
  }

  it(
    'cannot lower the coverage floor the tests gate holds a file to',
    () => {
      const lowered: string =
        "import { defineConfig } from 'vitest/config'\n\nexport default defineConfig({ test: { coverage: " +
        '{ thresholds: { lines: 0, branches: 0, functions: 0, statements: 0 } } } })\n'
      withProject({ 'src/sign.ts': Sign, 'vitest.config.mts': lowered }, (root: string): void => {
        expect(findingsOf(tests(memberAt(root)))).toContain('src/sign.ts')
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'cannot hide an unused file from knip',
    () => {
      const ignoring: string = '{ "ignore": ["src/orphan.ts"] }\n'
      withProject({ 'src/orphan.ts': 'export const orphan = 1\n', 'knip.json': ignoring }, (root: string): void => {
        expect(findingsOf(knip(memberAt(root)))).toContain('src/orphan.ts')
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'cannot allow a cycle',
    () => {
      withProject({ ...Cycle, '.dependency-cruiser.json': '{ "forbidden": [] }\n' }, (root: string): void => {
        expect(findingsOf(architecture(memberAt(root)))).toContain('no-circular')
      })
    },
    TOOL_TIMEOUT_MS,
  )
})
