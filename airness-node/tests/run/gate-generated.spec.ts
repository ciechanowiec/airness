import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import type { GateResult } from '@/gate-result.js'
import { generated } from '@/run/gate-generated.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

const CLIENT: string = 'src/client.ts'

const CURRENT: string = "export const routes: readonly string[] = ['/orders']\n"

const STALE: string = 'export const routes: readonly string[] = []\n'

// The one node command a project would declare for a generator that writes the client it owns.
const WRITING_CURRENT: readonly string[] = [
  'node',
  '-e',
  `require('node:fs').writeFileSync(${JSON.stringify(CLIENT)}, ${JSON.stringify(CURRENT)})`,
]

const generatorOf = (command: readonly string[], pattern: string = CLIENT): unknown => ({
  pattern,
  reason: 'the API client generator writes it',
  command,
})

const judged = (root: string, entries: readonly unknown[]): GateResult =>
  generated(memberAt(root, { airness: { generatedArtefacts: entries } }))

// A project outside any git repository, where the bytes alone decide, holding the client given.
const withProject = (client: string, use: (root: string) => void): void => {
  const root: string = mkdtempSync(path.join(tmpdir(), 'airness-generated-'))
  try {
    mkdirSync(path.join(root, 'src'))
    writeFileSync(path.join(root, CLIENT), client)
    use(root)
  } finally {
    rmSync(root, { recursive: true, force: true })
  }
}

describe('the generated gate', PROCESS_TIME, () => {
  it('does not apply to a member that names no generated file with a command', () => {
    withProject(CURRENT, (root: string): void => {
      expect(judged(root, [{ pattern: CLIENT, reason: 'the generator writes it' }]).isApplicable).toBe(false)
    })
  })

  it('passes a generated file its command writes again unchanged, run by the pinned Node', () => {
    withProject(CURRENT, (root: string): void => {
      const result: GateResult = judged(root, [generatorOf(WRITING_CURRENT)])
      expect([result.ok, result.findings]).toEqual([true, []])
    })
  })

  it('reports a generated file its command no longer writes the same, and keeps what it wrote', () => {
    withProject(STALE, (root: string): void => {
      const result: GateResult = judged(root, [generatorOf(WRITING_CURRENT)])
      expect([result.ok, result.findings]).toEqual([
        false,
        [`${CLIENT} changed when regenerated`, 'commit the regenerated files'],
      ])
      expect(readFileSync(path.join(root, CLIENT), 'utf8')).toBe(CURRENT)
    })
  })

  it('reports a generated file git does not track, even when its command writes it unchanged', () => {
    const root: string = temporaryProject({ [CLIENT]: CURRENT })
    try {
      expect(judged(root, [generatorOf(WRITING_CURRENT)]).findings).toEqual([
        `${CLIENT} is not tracked by git, so no committed version exists to compare against`,
        'commit the regenerated files',
      ])
    } finally {
      removeProject(root)
    }
  })

  it('reports a generator that fails, with what it printed', () => {
    withProject(CURRENT, (root: string): void => {
      const result: GateResult = judged(root, [
        generatorOf(['node', '-e', "console.error('the API description is unreadable'); process.exit(2)"]),
      ])
      expect([result.ok, result.findings]).toEqual([false, ['the API description is unreadable']])
    })
  })

  it('refuses a command declared for a pattern rather than one file', () => {
    withProject(CURRENT, (root: string): void => {
      expect(judged(root, [generatorOf(WRITING_CURRENT, 'src/generated/**')]).findings).toEqual([
        'src/generated/**: name the one file the command writes, and declare each further file on its own',
      ])
    })
  })
})
