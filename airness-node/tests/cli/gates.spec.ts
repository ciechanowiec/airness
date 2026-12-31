// Each gate against a real project in a temporary git working tree: one conforming project, and one
// planted defect per gate, so a gate that stopped judging would let the defect through.
import { afterAll, describe, expect, it } from 'vitest'
import { GATES } from '@/cli/gates.js'
import type { GateResult } from '@/gate-result.js'
import { layerDefaultsOf } from '@/layer.js'
import { biome } from '@/lint/gate-biome.js'
import { configReferences } from '@/lint/gate-config-references.js'
import { javascriptAllowlist } from '@/lint/gate-javascript-allowlist.js'
import { oxlint } from '@/lint/gate-oxlint.js'
import { sourceRules } from '@/lint/gate-source-rules.js'
import type { Member } from '@/project.js'
import { readSettings } from '@/settings.js'
import { CONFORMING, findingsOf, type Manifest, registered, withPlanted } from '../helpers/gate-project.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

const conforming: string = temporaryProject(CONFORMING)

afterAll(() => {
  removeProject(conforming)
})

describe('the gate registry', PROCESS_TIME, () => {
  it('ships every node gate under its id, in the order the parent binds them', () => {
    expect(GATES.map((gate) => gate.id)).toEqual([
      'wiring',
      'types',
      'biome',
      'oxlint',
      'eslint',
      'source-rules',
      'config-refs',
      'javascript-allowlist',
      'css',
      'tailwind-tokens',
      'arch',
      'type-coverage',
      'knip',
      'generated',
      'tests',
      'install-scripts',
      'npm-inventory',
      'browser-image',
      'npm-sbom',
      'build',
      'bundle',
      'e2e',
      'image',
    ])
  })
})

describe('browser-image', PROCESS_TIME, () => {
  it('does not apply to a member that is not a browser application', async () => {
    const result: GateResult = await registered('browser-image', memberAt(conforming))
    expect(result.isApplicable).toBe(false)
  })

  it('refuses a browser application whose Playwright the pinned image carries no browsers for', async () => {
    const planted: Readonly<Record<string, string>> = Object.fromEntries(
      ['@playwright/test', 'playwright', 'playwright-core'].map((name: string) => [
        `node_modules/${name}/package.json`,
        JSON.stringify({ name, version: '0.0.1' }),
      ]),
    )
    const root: string = temporaryProject(planted)
    try {
      const result: GateResult = await registered('browser-image', memberAt(root, { airness: { serve: 'serve' } }))
      expect(result.summary).toBe('the harness browser image pin does not match the installed Playwright')
    } finally {
      removeProject(root)
    }
  })
})

describe('javascript-allowlist', PROCESS_TIME, () => {
  it('passes TypeScript and the ESLint configuration', () => {
    withPlanted({ 'eslint.config.mjs': "export { default } from '@airness/node/eslint'\n" }, (root: string) => {
      expect(javascriptAllowlist(memberAt(root)).findings).toEqual([])
    })
  })

  it('fails hand-written JavaScript outside the allowlist', () => {
    withPlanted({ 'src/legacy.js': 'export const a = 1\n' }, (root: string) => {
      expect(findingsOf(javascriptAllowlist(memberAt(root)))).toContain(
        'src/legacy.js hand-written JavaScript is banned; write TypeScript instead',
      )
    })
  })

  it('admits a file an allowlist entry names with its role and runtime, and refuses one without a runtime', () => {
    const manifest: Manifest = {
      airness: {
        javascriptAllowlist: [
          { pattern: '^edge/', reason: 'run by CloudFront without a build', runtime: 'cloudfront-js-2.0' },
          { pattern: '^tools/', reason: 'a script node runs directly' },
        ],
      },
    }
    withPlanted({ 'edge/viewer.js': 'var a = 1\n', 'tools/run.mjs': 'export {}\n' }, (root: string) => {
      const findings: string = findingsOf(javascriptAllowlist(memberAt(root, manifest)))
      expect(findings).not.toContain('edge/viewer.js')
      expect(findings).toContain('tools/run.mjs hand-written JavaScript is banned')
      expect(findings).toContain('entry "^tools/" declares no runtime')
    })
  })
})

describe('source-rules', PROCESS_TIME, () => {
  it('passes source that imports through the alias', () => {
    expect(sourceRules(memberAt(conforming)).findings).toEqual([])
  })

  it('fails a parent-relative import under a source root, naming the file and line', () => {
    withPlanted({ 'src/deep/read.ts': "import { total } from '../total.js'\nexport { total }\n" }, (root: string) => {
      expect(findingsOf(sourceRules(memberAt(root)))).toContain('src/deep/read.ts:1 [no-deep-relative-imports]')
    })
  })

  it('fails a function three files write out alike, naming every place', () => {
    const helper: string = 'const half = (value: number): number => value / 2\nexport const part: number = half(1)\n'
    withPlanted({ 'src/a.ts': helper, 'src/b.ts': helper, 'src/c.ts': helper }, (root: string) => {
      expect(sourceRules(memberAt(root)).findings).toEqual([
        'src/a.ts:1 [copied-function] half is written out alike in 3 files; ' +
          'export it from one module and import it there, also in src/b.ts:1, src/c.ts:1',
      ])
    })
  })

  it('reads only the declared source roots', () => {
    withPlanted({ 'other/read.ts': "import { total } from '../src/total.js'\nexport { total }\n" }, (root: string) => {
      expect(sourceRules(memberAt(root)).findings).toEqual([])
    })
  })

  it('reads a declared root however it is spelled, the whole member included', () => {
    withPlanted({ 'other/read.ts': "import { total } from '../src/total.js'\nexport { total }\n" }, (root: string) => {
      expect(findingsOf(sourceRules(memberAt(root, { airness: { sourceRoots: ['other/'] } })))).toContain(
        'other/read.ts:1 [no-deep-relative-imports]',
      )
      expect(findingsOf(sourceRules(memberAt(root, { airness: { sourceRoots: ['./other'] } })))).toContain(
        'other/read.ts:1 [no-deep-relative-imports]',
      )
      expect(findingsOf(sourceRules(memberAt(root, { airness: { sourceRoots: ['.'] } })))).toContain(
        'other/read.ts:1 [no-deep-relative-imports]',
      )
    })
  })

  it("passes over a generated artefact, the project's or a layer's, as a generator wrote it", () => {
    const scaffold: Readonly<Record<string, string>> = {
      'src/app/(admin)/admin/page.tsx': "import { importMap } from '../importMap.js'\nexport { importMap }\n",
    }
    withPlanted(scaffold, (root: string) => {
      expect(findingsOf(sourceRules(memberAt(root)))).toContain('[no-deep-relative-imports]')
      const declared: Manifest = {
        airness: { generatedArtefacts: [{ pattern: 'src/app/?admin?/**', reason: 'the framework writes it' }] },
      }
      expect(sourceRules(memberAt(root, declared)).findings).toEqual([])
      const layered: Member = {
        ...memberAt(root),
        settings: readSettings({}, [{ ...layerDefaultsOf({}), generatedArtefacts: ['src/app/?admin?/**'] }]),
      }
      expect(sourceRules(layered).findings).toEqual([])
    })
  })
})

describe('config-refs', PROCESS_TIME, () => {
  it('passes a project that declares nothing', () => {
    expect(configReferences(memberAt(conforming)).findings).toEqual([])
  })

  it('fails a declared exclusion that reaches nothing and one that states no role', () => {
    const manifest: Manifest = {
      airness: { generatedArtefacts: [{ pattern: 'src/generated/**', reason: 'the API client' }, 'src/other/**'] },
    }
    const findings: string = findingsOf(configReferences(memberAt(conforming, manifest)))
    expect(findings).toContain('generatedArtefacts entry "src/generated/**" excludes nothing')
    expect(findings).toContain('generatedArtefacts entry "src/other/**" states no reason')
  })

  it('fails a project configuration that carves out a file that does not exist', () => {
    withPlanted({ 'biome.json': '{ "files": { "includes": ["!src/gone.ts"] } }\n' }, (root: string) => {
      expect(findingsOf(configReferences(memberAt(root)))).toContain('biome.json: src/gone.ts')
    })
  })
})

describe('biome', PROCESS_TIME, () => {
  it('passes formatted source', () => {
    expect(biome(memberAt(conforming)).findings).toEqual([])
  })

  it('fails a formatting defect', () => {
    withPlanted({ 'src/total.ts': 'export const total = (a: number, b: number): number => a+b;\n' }, (root: string) => {
      expect(findingsOf(biome(memberAt(root)))).toContain('src/total.ts format')
    })
  })

  it('checks a Next.js application with the React and Next.js domains added', () => {
    expect(biome({ ...memberAt(conforming), hasOwnRuntime: true }).findings).toEqual([])
    withPlanted({ 'src/total.ts': 'export const total = (a: number, b: number): number => a+b;\n' }, (root: string) => {
      expect(findingsOf(biome({ ...memberAt(root), hasOwnRuntime: true }))).toContain('src/total.ts format')
    })
  })

  it("fires the React domain and the project domain's import graph in a Next.js application", () => {
    const planted: Readonly<Record<string, string>> = {
      'src/list.tsx':
        'export const List = ({ items }: { readonly items: readonly string[] }) => (\n  <ul>\n' +
        '    {items.map((item) => (\n      <li>{item}</li>\n    ))}\n  </ul>\n)\n',
      'src/cycle-first.ts': "import { second } from './cycle-second'\n\nexport const first = (): number => second()\n",
      'src/cycle-second.ts': "import { first } from './cycle-first'\n\nexport const second = (): number => first()\n",
    }
    withPlanted(planted, (root: string) => {
      const findings: string = findingsOf(biome({ ...memberAt(root), hasOwnRuntime: true }))
      expect(findings).toContain('lint/correctness/useJsxKeyInIterable')
      expect(findings).toContain('lint/suspicious/noImportCycles')
    })
  })

  it("holds an end-to-end spec's unawaited Playwright matcher and leaves a Vitest DOM matcher alone", () => {
    const assertion: string = "  expect(frame).toHaveAttribute('alt', '')\n"
    const planted: Readonly<Record<string, string>> = {
      'tests/unit/frame.spec.ts': `export const check = (frame: unknown): void => {\n${assertion}}\n`,
      'tests/e2e/frame.spec.ts': `export const check = async (frame: unknown): Promise<void> => {\n${assertion}}\n`,
    }
    withPlanted(planted, (root: string) => {
      const findings: string = findingsOf(biome(memberAt(root)))
      expect(findings).toContain('tests/e2e/frame.spec.ts:2:3 lint/correctness/noPlaywrightMissingAwait')
      expect(findings).not.toContain('tests/unit/frame.spec.ts')
    })
  })

  it('refuses a nested configuration, which would replace the harness one for its directory', () => {
    withPlanted({ 'src/biome.json': '{ "root": false }\n' }, (root: string) => {
      expect(findingsOf(biome(memberAt(root)))).toContain('src/biome.json: Biome configuration is owned by Airness')
    })
  })

  it('refuses a nested dotted configuration, which Biome loads as well', () => {
    withPlanted({ 'src/.biome.jsonc': '{ "root": false, "linter": { "enabled": false } }\n' }, (root: string) => {
      expect(findingsOf(biome(memberAt(root)))).toContain('src/.biome.jsonc: Biome configuration is owned by Airness')
    })
  })

  it('judges by the shipped configuration whatever the project root configuration turns off', () => {
    const off: string = '{ "formatter": { "enabled": false }, "linter": { "enabled": false } }\n'
    withPlanted({ 'biome.json': off, 'src/total.ts': 'export const total = 1;\n' }, (root: string) => {
      expect(findingsOf(biome(memberAt(root)))).toContain('src/total.ts format')
    })
  })
})

describe('oxlint', PROCESS_TIME, () => {
  it('passes source that follows the native rules', () => {
    expect(oxlint(memberAt(conforming)).findings).toEqual([])
  })

  it('fails a promise executor that returns a value', () => {
    const wait: string = 'export const wait = (): Promise<number> => new Promise((resolve) => resolve(1))\n'
    withPlanted({ 'src/wait.ts': wait }, (root: string) => {
      expect(findingsOf(oxlint(memberAt(root)))).toContain('no-promise-executor-return')
    })
  })

  it('refuses a project Oxlint configuration', () => {
    withPlanted({ '.oxlintrc.json': '{}\n' }, (root: string) => {
      expect(findingsOf(oxlint(memberAt(root)))).toContain('.oxlintrc.json: Oxlint configuration is owned by Airness')
    })
  })
})
