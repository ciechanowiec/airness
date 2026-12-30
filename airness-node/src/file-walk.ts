// The files and directories beneath a directory, named relative to it with forward slashes. A symbolic link is left
// unfollowed, so the layout pnpm links together is walked once and never in a loop.
import { type Dirent, existsSync, readdirSync } from 'node:fs'
import path from 'node:path'

const entriesOf = (directory: string): readonly Dirent[] =>
  existsSync(directory) ? readdirSync(directory, { withFileTypes: true }) : []

const isEveryDirectory = (): boolean => true

/**
 * Every directory beneath a root, at any depth.
 * @param root the directory, which can be absent.
 * @param relative the directory to start in, relative to the root.
 * @returns the directories, each before the ones inside it.
 */
export const directoriesBeneath = (root: string, relative: string = ''): readonly string[] =>
  entriesOf(path.join(root, relative))
    .filter((entry: Dirent): boolean => entry.isDirectory())
    .flatMap((entry: Dirent): readonly string[] => {
      const inner: string = path.posix.join(relative, entry.name)
      return [inner, ...directoriesBeneath(root, inner)]
    })

/**
 * Every regular file beneath a root, at any depth.
 * @param root the directory, which can be absent.
 * @param isEntered whether a directory of a name is entered, every one when absent.
 * @param relative the directory to start in, relative to the root.
 * @returns the files.
 */
export const filesBeneath = (
  root: string,
  isEntered: (name: string) => boolean = isEveryDirectory,
  relative: string = '',
): readonly string[] =>
  entriesOf(path.join(root, relative)).flatMap((entry: Dirent): readonly string[] => {
    const inner: string = path.posix.join(relative, entry.name)
    if (entry.isDirectory()) {
      return isEntered(entry.name) ? filesBeneath(root, isEntered, inner) : []
    }
    return entry.isFile() ? [inner] : []
  })
