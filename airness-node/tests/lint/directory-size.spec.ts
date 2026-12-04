import { describe, expect, it } from 'vitest'
import { oversizedDirectoryFindings } from '@/lint/directory-size.js'

// The most authored script files the gate lets one directory under a source root hold.
const DIRECTORY_LIMIT: number = 40

const filesIn = (directory: string, count: number, extension: string = '.ts'): readonly string[] =>
  Array.from({ length: count }, (_: unknown, index: number): string => `${directory}/file-${String(index)}${extension}`)

describe('the size of a directory under a source root', () => {
  it('passes a directory at the limit and reports one above it with its count', () => {
    expect(oversizedDirectoryFindings(filesIn('src', DIRECTORY_LIMIT), ['src'], [])).toEqual([])
    expect(oversizedDirectoryFindings(filesIn('src', DIRECTORY_LIMIT + 1), ['src'], [])).toEqual([
      'src holds 41 source files; split it into directories for the specific areas within it',
    ])
  })

  it('counts a directory apart from the directories beneath it', () => {
    const files: readonly string[] = [...filesIn('src', DIRECTORY_LIMIT), ...filesIn('src/inner', DIRECTORY_LIMIT)]
    expect(oversizedDirectoryFindings(files, ['src'], [])).toEqual([])
  })

  it.each(['.ts', '.tsx', '.mts', '.cts', '.js', '.jsx', '.mjs', '.cjs'])('counts a %s file', (extension: string) => {
    expect(oversizedDirectoryFindings(filesIn('src', DIRECTORY_LIMIT + 1, extension), ['src'], [])).toHaveLength(1)
  })

  it('counts neither a file that is no script nor one outside the source roots', () => {
    const files: readonly string[] = [
      ...filesIn('src', DIRECTORY_LIMIT),
      'src/theme.scss',
      'src/notes.md',
      ...filesIn('vendor', DIRECTORY_LIMIT + 1),
    ]
    expect(oversizedDirectoryFindings(files, ['src'], [])).toEqual([])
  })

  it('reads the tests as the source root they are', () => {
    expect(oversizedDirectoryFindings(filesIn('tests', DIRECTORY_LIMIT + 1), ['src', 'tests'], [])).toHaveLength(1)
  })

  it('leaves out the files a framework places, which grow a directory by one file a migration', () => {
    const files: readonly string[] = [...filesIn('src', DIRECTORY_LIMIT), ...filesIn('src/migrations', 100)]
    expect(oversizedDirectoryFindings(files, ['src'], ['src/migrations/*.ts'])).toEqual([])
  })
})
