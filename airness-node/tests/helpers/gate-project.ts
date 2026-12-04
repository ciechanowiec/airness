// The conforming project the gate specs plant their defects beside, and the registry the gates run through,
// shared by the specs of the source gates.

import { type Gate, gateById } from '@/cli/gates.js'
import type { GateResult } from '@/gate-result.js'
import type { Member } from '@/project.js'
import { removeProject, temporaryProject } from './temporary-project.js'

// Formatted the way Biome writes JSON, since Biome reads the manifest and the tsconfig too.
export const JSON_INDENT: number = 2

export const TSCONFIG: string = [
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

export const CONFORMING: Readonly<Record<string, string>> = {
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

// Each planted project is a sibling of the conforming one, so removing their common parent's children
// by prefix would reach the specs; each test removes its own instead.
export const withPlanted = (files: Readonly<Record<string, string>>, use: (root: string) => void): void => {
  const root: string = temporaryProject({ ...CONFORMING, ...files })
  try {
    use(root)
  } finally {
    removeProject(root)
  }
}

export const findingsOf = (result: GateResult): string => result.findings.join('\n')

// The gate as node-gate runs it, through the registry, with the layers and the configuration it reads by default.
export const registered = async (id: string, member: Member): Promise<GateResult> => {
  const gate: Gate | undefined = gateById(id)
  if (gate === undefined) {
    throw new Error(`the registry ships no gate ${id}`)
  }
  return await gate.run(member, { evidenceDirectory: undefined })
}

/** A manifest declaring settings under the airness key. */
export type Manifest = Readonly<Record<string, unknown>>
