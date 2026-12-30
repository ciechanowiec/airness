// The shared directory walk, against a real tree that holds a link back to itself.
import { symlinkSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { directoriesBeneath, filesBeneath } from '@/file-walk.js'
import { removeProject, temporaryProject } from './helpers/temporary-project.js'

describe('the walk beneath a directory', () => {
  it('names every file and directory relative to the root and follows no link', () => {
    const root: string = temporaryProject({ 'a/b/one.js': '', 'a/two.js': '', 'node_modules/x/three.js': '' })
    try {
      symlinkSync(root, path.join(root, 'a', 'loop'))
      expect(new Set(directoriesBeneath(root))).toEqual(new Set(['a', 'a/b', 'node_modules', 'node_modules/x']))
      expect(new Set(filesBeneath(root))).toEqual(new Set(['a/b/one.js', 'a/two.js', 'node_modules/x/three.js']))
      expect(filesBeneath(root, (name: string): boolean => name !== 'node_modules')).toHaveLength(2)
    } finally {
      removeProject(root)
    }
  })

  it('finds nothing beneath a directory that is absent', () => {
    expect(directoriesBeneath('/absent/directory')).toEqual([])
    expect(filesBeneath('/absent/directory')).toEqual([])
  })
})
