import { mkdirSync, mkdtempSync, renameSync, rmSync, symlinkSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { run } from '@/exec.js'
import { ignoredWorkingTreePaths, workingTreeFiles, workingTreeFingerprint } from '@/working-tree.js'
import { PROCESS_TIME } from './helpers/process-time.js'

const SPEC_DIRECTORY: string = path.dirname(fileURLToPath(import.meta.url))

const withTree = (use: (root: string) => void): void => {
  const root: string = mkdtempSync(path.join(SPEC_DIRECTORY, 'airness tree '))
  try {
    writeFileSync(path.join(root, '.gitignore'), 'dist/\n')
    writeFileSync(path.join(root, 'source.ts'), 'export const value = 1\n')
    use(root)
  } finally {
    rmSync(root, { recursive: true, force: true })
  }
}

describe('working-tree evidence', PROCESS_TIME, () => {
  it('enumerates untracked source with spaces and excludes ignored build output', () => {
    withTree((root: string): void => {
      writeFileSync(path.join(root, 'new source.ts'), 'export const other = 2\n')
      mkdirSync(path.join(root, 'dist'))
      writeFileSync(path.join(root, 'dist/output.js'), 'generated\n')
      expect(workingTreeFiles(root)).toEqual(['.gitignore', 'new source.ts', 'source.ts'])
    })
  })

  it('leaves out an indexed path that a link now covers', () => {
    const root: string = mkdtempSync(path.join(tmpdir(), 'airness linked '))
    try {
      for (const directory of ['real', 'linked']) {
        mkdirSync(path.join(root, directory))
        writeFileSync(path.join(root, directory, 'note.md'), `${directory}\n`)
      }
      expect(run('git', ['init', '--quiet'], { cwd: root }).code).toBe(0)
      expect(run('git', ['add', '.'], { cwd: root }).code).toBe(0)
      rmSync(path.join(root, 'linked'), { recursive: true })
      symlinkSync('real', path.join(root, 'linked'))
      expect(workingTreeFiles(root)).toEqual(['linked', 'real/note.md'])
    } finally {
      rmSync(root, { recursive: true, force: true })
    }
  })

  it('names an ignored directory once and passes over what Git would carry', () => {
    withTree((root: string): void => {
      mkdirSync(path.join(root, 'dist/nested'), { recursive: true })
      writeFileSync(path.join(root, 'dist/nested/output.js'), 'generated\n')
      writeFileSync(path.join(root, 'dist/output.js'), 'generated\n')
      expect(ignoredWorkingTreePaths(root)).toEqual(['dist/'])
    })
  })

  it('knows nothing to be ignored outside a repository', () => {
    const outside: string = mkdtempSync(path.join(tmpdir(), 'airness outside '))
    try {
      writeFileSync(path.join(outside, '.gitignore'), 'dist/\n')
      mkdirSync(path.join(outside, 'dist'))
      writeFileSync(path.join(outside, 'dist/output.js'), 'generated\n')
      expect(ignoredWorkingTreePaths(outside)).toEqual([])
    } finally {
      rmSync(outside, { recursive: true, force: true })
    }
  })

  it('detects newly created files and later edits to them', () => {
    withTree((root: string): void => {
      const before: string = workingTreeFingerprint(root)
      writeFileSync(path.join(root, 'new.ts'), 'first\n')
      const added: string = workingTreeFingerprint(root)
      writeFileSync(path.join(root, 'new.ts'), 'second\n')
      expect(added).not.toBe(before)
      expect(workingTreeFingerprint(root)).not.toBe(added)
    })
  })

  it('detects renamed and deleted source', () => {
    withTree((root: string): void => {
      const before: string = workingTreeFingerprint(root)
      renameSync(path.join(root, 'source.ts'), path.join(root, 'renamed.ts'))
      const renamed: string = workingTreeFingerprint(root)
      rmSync(path.join(root, 'renamed.ts'))
      expect(renamed).not.toBe(before)
      expect(workingTreeFingerprint(root)).not.toBe(renamed)
    })
  })

  it('fingerprints symlink targets without following them', () => {
    withTree((root: string): void => {
      symlinkSync('missing-one', path.join(root, 'link'))
      const before: string = workingTreeFingerprint(root)
      rmSync(path.join(root, 'link'))
      symlinkSync('missing-two', path.join(root, 'link'))
      expect(workingTreeFingerprint(root)).not.toBe(before)
    })
  })

  it('fails when Git cannot enumerate the directory', () => {
    expect(() => workingTreeFingerprint(path.join(tmpdir(), 'absent-airness-tree'))).toThrow()
  })
})
