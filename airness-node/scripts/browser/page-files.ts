// Writing one file of a generated fixture, with the directories above it.
import { mkdirSync, writeFileSync } from 'node:fs'
import path from 'node:path'

/**
 * Write a file, making the directories that hold it.
 * @param file the file.
 * @param source what it holds.
 */
export const writeModule = (file: string, source: string | Buffer): void => {
  mkdirSync(path.dirname(file), { recursive: true })
  writeFileSync(file, source)
}
