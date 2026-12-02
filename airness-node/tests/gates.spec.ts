// Each gate against a real project in a temporary git working tree: one conforming project, and one
// planted defect per gate, so a gate that stopped judging would let the defect through.
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { pathToFileURL } from 'node:url'
import { afterAll, describe, expect, it } from 'vitest'
import { formatCommand } from '@/format-command.js'
import { biome } from '@/gate-biome.js'
import { configReferences } from '@/gate-config-references.js'
import { eslint } from '@/gate-eslint.js'
import { javascriptAllowlist } from '@/gate-javascript-allowlist.js'
import { oxlint } from '@/gate-oxlint.js'
import type { GateResult } from '@/gate-result.js'
import { sourceRules } from '@/gate-source-rules.js'
import { types } from '@/gate-types.js'
import { GATES, type Gate, gateById } from '@/gates.js'
import { layerDefaultsOf } from '@/layer.js'
import { harnessDirectory, type Member } from '@/project.js'
import { readSettings } from '@/settings.js'
import { PROCESS_TIME } from './helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from './helpers/temporary-project.js'

// The type-aware lint and the compiler each start a process that reads the whole project.
const TOOL_TIMEOUT_MS: number = 60_000

// A layer package these specs name as a layer: a fixture's, so the seam is measured whatever the harness registers.
const LAYER: string = 'layer-a'

// A stack layer's ESLint export, planted under node_modules: the node blocks, then the given ones.
const layerConfig = (blocks: string): string => `import node from '@airness/node/eslint'\nexport default ${blocks}\n`

// The shipped layered configuration composed for the named layers, planted where ESLint lints nothing.
const LAYERED_CONFIG: string = 'node_modules/.layered/eslint.config.mjs'

const layeredConfigFor = (layers: readonly string[]): string => {
  const shipped: string = pathToFileURL(path.join(harnessDirectory(), 'dist', 'eslint-layered.js')).href
  return (
    `import { composedConfig } from ${JSON.stringify(shipped)}\n` +
    `export default await composedConfig(process.cwd(), ${JSON.stringify(layers)})\n`
  )
}

// Six lint runs, one per layer configuration the spec plants and one under the shipped configuration.
const LAYERED_TIMEOUT_MS: number = 360_000

// Formatted the way Biome writes JSON, since Biome reads the manifest and the tsconfig too.
const JSON_INDENT: number = 2

const TSCONFIG: string = [
  '{',
  '  "extends": "@airness/node/tsconfig.json",',
  '  "compilerOptions": {',
  '    "types": []',
  '  },',
  '  "include": ["**/*.ts", "**/*.tsx", "**/*.mts", "**/*.cts"],',
  '  "exclude": ["node_modules", "dist", "target"]',
  '}',
  '',
].join('\n')

const CONFORMING: Readonly<Record<string, string>> = {
  'package.json': `${JSON.stringify({ name: 'conforming', private: true, type: 'module' }, null, JSON_INDENT)}\n`,
  'tsconfig.json': TSCONFIG,
  'src/total.ts': [
    '/**',
    ' * Add two amounts.',
    ' * @param left the first amount.',
    ' * @param right the second amount.',
    ' * @returns their sum.',
    ' */',
    'export const total = (left: number, right: number): number => left + right',
    '',
  ].join('\n'),
}

const conforming: string = temporaryProject(CONFORMING)

// Each planted project is a sibling of the conforming one, so removing their common parent's children
// by prefix would reach the specs; each test removes its own instead.
const withPlanted = (files: Readonly<Record<string, string>>, use: (root: string) => void): void => {
  const root: string = temporaryProject({ ...CONFORMING, ...files })
  try {
    use(root)
  } finally {
    removeProject(root)
  }
}

afterAll(() => {
  removeProject(conforming)
})

const findingsOf = (result: GateResult): string => result.findings.join('\n')

// The gate as node-gate runs it, through the registry, with the layers and the configuration it reads by default.
const registered = async (id: string, member: Member): Promise<GateResult> => {
  const gate: Gate | undefined = gateById(id)
  if (gate === undefined) {
    throw new Error(`the registry ships no gate ${id}`)
  }
  return await gate.run(member, { evidenceDirectory: undefined })
}

/** A manifest declaring settings under the airness key. */
type Manifest = Readonly<Record<string, unknown>>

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
      'tests',
      'install-scripts',
      'release-age',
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

describe('types', PROCESS_TIME, () => {
  it('fails a tsconfig.json that relaxes the shipped options before running the compiler', () => {
    const relaxed: string = '{ "compilerOptions": { "strict": false }, "include": ["src/**/*.ts"] }\n'
    withPlanted({ 'tsconfig.json': relaxed }, (root: string) => {
      const findings: string = findingsOf(types(memberAt(root)))
      expect(findings).toContain('must declare "extends": "@airness/node/tsconfig.json"')
      expect(findings).toContain('compilerOptions.strict')
      expect(findings).toContain('tsconfig.json include')
    })
  })

  it(
    'passes a project that type-checks and fails one that does not',
    () => {
      expect(types(memberAt(conforming)).findings).toEqual([])
      withPlanted({ 'src/wrong.ts': "export const wrong: number = 'text'\n" }, (root: string) => {
        expect(findingsOf(types(memberAt(root)))).toContain("Type 'string' is not assignable to type 'number'")
      })
    },
    TOOL_TIMEOUT_MS,
  )

  // A library publishes its outDir, where the compiler would otherwise write the incremental cache, and a
  // cache that ships changes the package's bytes on every rebuild of an unchanged tree.
  it(
    'keeps its incremental cache below node_modules rather than in the declared outDir',
    () => {
      const withOutput: string = TSCONFIG.replace('"types": []', '"types": [],\n    "outDir": "dist"')
      withPlanted({ 'tsconfig.json': withOutput }, (root: string) => {
        expect(types(memberAt(root)).findings).toEqual([])
        expect(existsSync(path.join(root, 'dist', 'tsconfig.tsbuildinfo'))).toBe(false)
        expect(existsSync(path.join(root, 'node_modules', '.airness', 'types.tsbuildinfo'))).toBe(true)
      })
    },
    TOOL_TIMEOUT_MS,
  )
})

describe('eslint', PROCESS_TIME, () => {
  it(
    'judges by the shipped configuration whatever the project configuration turns off, and fails a member with nothing to lint',
    () => {
      const off: string = "export default [{ ignores: ['**'] }]\n"
      withPlanted(
        { 'eslint.config.mjs': off, 'src/limit.ts': '/** The limit. */\nexport const limit: number = 42 * 3\n' },
        (root: string) => {
          expect(findingsOf(eslint(memberAt(root)))).toContain('no-magic-numbers')
        },
      )
      const generated: string = `${JSON.stringify(
        { airness: { generatedArtefacts: [{ pattern: 'src/**', reason: 'every source is generated' }] } },
        null,
        JSON_INDENT,
      )}\n`
      withPlanted({ 'package.json': generated }, (root: string) => {
        expect(eslint(memberAt(root)).ok).toBe(false)
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'passes a conforming project and fails a rule the harness configuration holds it to',
    () => {
      expect(eslint(memberAt(conforming)).findings).toEqual([])
      withPlanted({ 'src/limit.ts': '/** The limit. */\nexport const limit: number = 42 * 3\n' }, (root: string) => {
        expect(findingsOf(eslint(memberAt(root)))).toContain('no-magic-numbers')
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'adds the blocks of a declared layer after the node layer, and refuses one that weakens it',
    async () => {
      const manifest: Manifest = {
        name: 'conforming',
        private: true,
        type: 'module',
        devDependencies: { [LAYER]: '1.0.0' },
      }
      const layer: Manifest = {
        name: LAYER,
        type: 'module',
        exports: { './eslint': './eslint.js', './package.json': './package.json' },
        airness: { layer: { eslint: './eslint' } },
      }
      const root: string = temporaryProject({
        ...CONFORMING,
        'package.json': `${JSON.stringify(manifest, null, JSON_INDENT)}\n`,
        [`node_modules/${LAYER}/package.json`]: JSON.stringify(layer),
        [`node_modules/${LAYER}/eslint.js`]: layerConfig(
          "[...node, { files: ['src/**/*.ts'], rules: { 'id-denylist': ['error', 'left'] } }]",
        ),
        [LAYERED_CONFIG]: layeredConfigFor([LAYER]),
        // The project's own configuration turns everything off, and the verdict does not move.
        'eslint.config.mjs': "export default [{ ignores: ['**'] }]\n",
      })
      const writeLayer = (blocks: string): void => {
        writeFileSync(path.join(root, 'node_modules', LAYER, 'eslint.js'), layerConfig(blocks))
      }
      try {
        const layered = (): GateResult => eslint(memberAt(root, manifest), path.join(root, LAYERED_CONFIG))
        expect(findingsOf(layered())).toContain('id-denylist')
        // A package the harness does not name as a layer adds nothing to the shipped configuration.
        const shipped: GateResult = await registered('eslint', memberAt(root, manifest))
        expect(shipped.findings).toEqual([])
        writeLayer("[...node, { files: ['src/**/*.ts'], rules: { 'no-magic-numbers': 'off' } }]")
        expect(findingsOf(layered())).toContain('weakens the node rule no-magic-numbers')
        writeLayer("[{ files: ['**/*.ts'], rules: {} }]")
        expect(findingsOf(layered())).toContain("does not start with the node layer's blocks")
        writeLayer("[...node, { ignores: ['src/**'] }]")
        expect(findingsOf(layered())).toContain('ignores files for every block')
        // A layer that names no configuration leaves the node layer's in place.
        writeFileSync(
          path.join(root, 'node_modules', LAYER, 'package.json'),
          JSON.stringify({ ...layer, airness: { layer: {} } }),
        )
        expect(layered().findings).toEqual([])
      } finally {
        removeProject(root)
      }
    },
    LAYERED_TIMEOUT_MS,
  )
})

// The scheme of a plain-HTTP address, named so this file holds no such address of its own.
const PLAIN_HTTP: string = 'http'

describe('the explicit formatter', PROCESS_TIME, () => {
  it('formats owned sources, preserves generated bytes, and settles after one invocation', () => {
    const manifest: Manifest = {
      name: 'conforming',
      private: true,
      type: 'module',
      airness: { generatedArtefacts: [{ pattern: 'src/generated.ts', reason: 'the fixture generator owns it' }] },
    }
    const generated: string = 'export    const generated=  1 ;\n'
    withPlanted(
      {
        'package.json': `${JSON.stringify(manifest, null, JSON_INDENT)}\n`,
        'src/total.ts': (CONFORMING['src/total.ts'] ?? '').replace('export const', 'export   const'),
        'src/generated.ts': generated,
      },
      (root: string): void => {
        expect(formatCommand(root)).toBe(0)
        expect(biome(memberAt(root, manifest)).ok).toBe(true)
        expect(readFileSync(path.join(root, 'src/generated.ts'), 'utf8')).toBe(generated)
        const formatted: string = readFileSync(path.join(root, 'src/total.ts'), 'utf8')
        expect(formatCommand(root)).toBe(0)
        expect(readFileSync(path.join(root, 'src/total.ts'), 'utf8')).toBe(formatted)
      },
    )
  })

  // A plain-HTTP address held on purpose, as a test of a rule that refuses one does: an autofix that rewrote it would
  // point the code at another server, or invert what the test asserts, so the formatter keeps it as written.
  it('leaves an http address as written, which an autofix would point at another server', () => {
    const plain: string = `${PLAIN_HTTP}://legacy.example.org/feed`
    withPlanted({ 'src/address.ts': `export const plain: string = '${plain}'\n` }, (root: string): void => {
      formatCommand(root)
      expect(readFileSync(path.join(root, 'src/address.ts'), 'utf8')).toContain(plain)
    })
  })

  it('reports an ownership failure instead of treating formatting as successful', () => {
    withPlanted({ 'src/biome.json': '{}\n' }, (root: string): void => {
      expect(formatCommand(root)).toBe(1)
    })
  })
})
