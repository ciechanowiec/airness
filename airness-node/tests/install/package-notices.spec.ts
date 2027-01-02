import { symlinkSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { legalFiles, packageNotices } from '@/install/package-notices.js'
import { removeProject, temporaryProject } from '../helpers/temporary-project.js'

const withPackage = (files: Readonly<Record<string, string>>, use: (directory: string) => void): void => {
  const directory: string = temporaryProject(files)
  try {
    use(directory)
  } finally {
    removeProject(directory)
  }
}

describe('the notice files of an installed package', () => {
  it('reads every spelling of a license, notice and copying file, sorted by name', () => {
    withPackage(
      {
        'package.json': '{}\n',
        LICENSE: 'MIT terms\n',
        'LICENCE.md': '# Licence\n',
        'NOTICE.txt': 'Notice\n',
        COPYING: 'Copying\n',
        'license-mit.apache': 'Variant\n',
        'README.md': 'Readme\n',
        'LICENSE.json': '{}\n',
        'docs/LICENSE': 'Nested\n',
      },
      (directory: string): void => {
        expect(packageNotices(directory)).toEqual({
          COPYING: 'Copying\n',
          'LICENCE.md': '# Licence\n',
          LICENSE: 'MIT terms\n',
          'license-mit.apache': 'Variant\n',
          'NOTICE.txt': 'Notice\n',
        })
      },
    )
  })

  it('leaves out a link, a name that suggests a secret, an oversized file and a NUL', () => {
    withPackage({ 'package.json': '{}\n', 'target.txt': 'Linked\n', 'LICENSE-key.txt': 'Secret\n' }, (directory) => {
      symlinkSync(path.join(directory, 'target.txt'), path.join(directory, 'LICENSE'))
      writeFileSync(path.join(directory, 'NOTICE'), 'a'.repeat(262_145))
      writeFileSync(path.join(directory, 'LICENCE'), 'Before\0after\n')
      writeFileSync(path.join(directory, 'LICENSE.md'), 'a'.repeat(262_144))
      expect(Object.keys(packageNotices(directory))).toEqual(['LICENSE.md'])
      expect(legalFiles(directory)).toMatchObject({ LICENCE: '', NOTICE: '' })
    })
  })

  it('reads the names publishers give, in the encoding they wrote them in', () => {
    const names: readonly string[] = ['GPL-LICENSE.txt', 'LICENSE_FOXIT', 'MIT-LICENSE.txt', 'THIRD-PARTY-NOTICES.txt']
    const others: readonly string[] = ['license_header', 'license.js', 'index.js.LICENSE.txt', 'licenses.json']
    withPackage(
      Object.fromEntries([...names, ...others].map((name: string): readonly [string, string] => [name, 'Terms\n'])),
      (directory: string): void => {
        writeFileSync(path.join(directory, 'UNLICENSE'), Buffer.from('caf\u{E9}', 'latin1'))
        writeFileSync(path.join(directory, 'license-tool'), '#!/usr/bin/env node\n')
        expect(Object.keys(packageNotices(directory))).toEqual([...names, 'UNLICENSE'])
        expect(packageNotices(directory)['UNLICENSE']).toBe('caf\u{E9}')
      },
    )
  })

  it('quotes the licensing section of a README where the package holds no legal file', () => {
    const section: string =
      '## Licensing\n\n| Library | Used under |\n|---|---|\n| cairo | MPL-1.1 |\n\n### Notes\n\nSee each.'
    const readme: string = `# libvips\n\nPrebuilt.\n\n${section}\n\n## Release\n\nRun it.\n`
    withPackage({ 'README.md': readme }, (directory: string): void => {
      expect(packageNotices(directory)).toEqual({ 'README.md, its section on licenses': section })
      writeFileSync(path.join(directory, 'LICENSE'), 'Terms\n')
      expect(Object.keys(packageNotices(directory))).toEqual(['LICENSE'])
    })
    withPackage({ 'README.md': '# libvips\n\nIts license is MIT.\n' }, (directory: string): void => {
      expect(packageNotices(directory)).toEqual({})
    })
  })
})
