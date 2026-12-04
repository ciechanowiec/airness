// The compiler, the type-aware lint and the explicit formatter against a real project in a temporary git working
// tree: one conforming project, and one planted defect per gate, so a gate that stopped judging would let the
// defect through.
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { pathToFileURL } from 'node:url'
import { afterAll, describe, expect, it } from 'vitest'
import { formatCommand } from '@/cli/format-command.js'
import type { GateResult } from '@/gate-result.js'
import { biome } from '@/lint/gate-biome.js'
import { eslint } from '@/lint/gate-eslint.js'
import { types } from '@/lint/gate-types.js'
import { harnessDirectory } from '@/project.js'
import {
  CONFORMING,
  findingsOf,
  JSON_INDENT,
  type Manifest,
  registered,
  TSCONFIG,
  withPlanted,
} from '../helpers/gate-project.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

// The type-aware lint and the compiler each start a process that reads the whole project.
const TOOL_TIMEOUT_MS: number = 60_000

// A layer package these specs name as a layer: a fixture's, so the seam is measured whatever the harness registers.
const LAYER: string = 'layer-a'

// A stack layer's ESLint export, planted under node_modules: the node blocks, then the given ones.
const layerConfig = (blocks: string): string => `import node from '@airness/node/eslint'\nexport default ${blocks}\n`

// The shipped layered configuration composed for the named layers, planted where ESLint lints nothing.
const LAYERED_CONFIG: string = 'node_modules/.layered/eslint.config.mjs'

const layeredConfigFor = (layers: readonly string[]): string => {
  const shipped: string = pathToFileURL(path.join(harnessDirectory(), 'dist', 'eslint', 'eslint-layered.js')).href
  return (
    `import { composedConfig } from ${JSON.stringify(shipped)}\n` +
    `export default await composedConfig(process.cwd(), ${JSON.stringify(layers)})\n`
  )
}

// Six lint runs, one per layer configuration the spec plants and one under the shipped configuration.
const LAYERED_TIMEOUT_MS: number = 360_000

const conforming: string = temporaryProject(CONFORMING)

afterAll(() => {
  removeProject(conforming)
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
