// The third-party obligations of what a node project ships, against real module build directories, installed
// packages and standalone outputs in temporary working trees.

import { existsSync, readFileSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import type { GateResult } from '@/gate-result.js'
import { build } from '@/run/gate-build.js'
import {
  carryNotices,
  type LgplPackage,
  lgplPackagesOf,
  lgplProblems,
  type NoticesLocation,
  noticesLocationOf,
} from '@/run/shipped-licenses.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

const LIBVIPS: LgplPackage = { name: '@img/sharp-libvips-linuxmusl-x64', version: '1.3.3' }
const STORE: string =
  'node_modules/.pnpm/@img+sharp-libvips-linuxmusl-x64@1.3.3/node_modules/@img/sharp-libvips-linuxmusl-x64'
const MANIFEST: string = JSON.stringify({ name: LIBVIPS.name, version: LIBVIPS.version, license: 'LGPL-3.0-or-later' })
const LIBRARY: string = 'the shared library\n'
const INSTALLED: Readonly<Record<string, string>> = {
  'package.json': '{"name":"shop","private":true}\n',
  [`${STORE}/package.json`]: MANIFEST,
  [`${STORE}/lib/libvips-cpp.so`]: LIBRARY,
}
const NOTICES_FILE: string = 'THIRD-PARTY-NOTICES.txt'
const PRODUCT_LICENSE_FILE: string = 'PRODUCT-LICENSE.txt'
const STANDALONE: string = '.next/standalone'
const SHIPPED: string = `${STANDALONE}/${STORE}`
const MODULE_RESULTS: string = 'target/airness/node/module'
const NOTICES: string = 'target/airness/notices'

const components = (entries: readonly unknown[]): string => JSON.stringify({ contract: 1, components: entries })

const libvipsComponent = (project: string = '.'): unknown => ({
  name: `pkg:npm/%40img/sharp-libvips-linuxmusl-x64@${LIBVIPS.version}`,
  kind: 'npm',
  license: 'LGPL-3.0',
  lgplOnly: true,
  package: LIBVIPS.name,
  version: LIBVIPS.version,
  project,
})

// Write a project, hand it to a test, and remove it afterwards.
const inProject = (files: Readonly<Record<string, string>>, use: (root: string) => void): void => {
  const root: string = temporaryProject(files)
  try {
    use(root)
  } finally {
    removeProject(root)
  }
}

const locationIn = (root: string): NoticesLocation => ({ directory: path.join(root, NOTICES), projectKey: '.' })

describe('noticesLocationOf', () => {
  it('finds the notices beside the results of the module itself', () => {
    const location: NoticesLocation | undefined = noticesLocationOf(
      path.join('/work', 'target', 'airness', 'node', 'module'),
    )
    expect(location).toEqual({ directory: path.join('/work', 'target', 'airness', 'notices'), projectKey: '.' })
  })

  it('finds the notices beside the results of a nested node project, with its key', () => {
    const results: string = path.join('/work', 'target', 'airness', 'node', 'projects', 'apps', 'web')
    expect(noticesLocationOf(results)).toEqual({
      directory: path.join('/work', 'target', 'airness', 'notices'),
      projectKey: 'apps/web',
    })
  })

  it('knows no module for a gate run outside airness:node-gate', () => {
    expect(noticesLocationOf(undefined)).toBeUndefined()
    expect(noticesLocationOf(path.join('/work', 'results'))).toBeUndefined()
  })
})

describe('lgplPackagesOf', () => {
  it('reads no package where the module ships no third-party component', () => {
    inProject(INSTALLED, (root: string): void => {
      expect(lgplPackagesOf(locationIn(root))).toEqual([])
    })
  })

  it('reads the npm packages of this node project licensed under LGPL alone', () => {
    inProject(
      {
        [`${NOTICES}/components.json`]: components([
          libvipsComponent(),
          libvipsComponent('apps/other'),
          { ...(libvipsComponent() as object), package: 'sharp', lgplOnly: false },
          { name: 'org.example:lib:jar:1.0', kind: 'maven', license: 'LGPL-2.1', lgplOnly: true, archive: '/lib.jar' },
        ]),
      },
      (root: string): void => {
        expect(lgplPackagesOf(locationIn(root))).toEqual([LIBVIPS])
      },
    )
  })

  it('refuses a component list of another contract', () => {
    inProject({ [`${NOTICES}/components.json`]: '{"contract":2,"components":[]}' }, (root: string): void => {
      expect(lgplPackagesOf(locationIn(root))).toHaveProperty('problem')
    })
  })
})

describe('carryNotices', () => {
  it('copies the notices to the root of the standalone output', () => {
    inProject(
      { [`${NOTICES}/${NOTICES_FILE}`]: 'notices\n', [`${STANDALONE}/server.js`]: '' },
      (root: string): void => {
        carryNotices(locationIn(root), path.join(root, STANDALONE))
        expect(readFileSync(path.join(root, STANDALONE, NOTICES_FILE), 'utf8')).toBe('notices\n')
      },
    )
  })

  it('copies the product license beside the notices to the root of the standalone output', () => {
    inProject(
      {
        [`${NOTICES}/${NOTICES_FILE}`]: 'notices\n',
        [`${NOTICES}/${PRODUCT_LICENSE_FILE}`]: 'product 1.0\n',
        [`${STANDALONE}/server.js`]: '',
      },
      (root: string): void => {
        carryNotices(locationIn(root), path.join(root, STANDALONE))
        expect(readFileSync(path.join(root, STANDALONE, PRODUCT_LICENSE_FILE), 'utf8')).toBe('product 1.0\n')
      },
    )
  })

  it('copies nothing where the module has no notices', () => {
    inProject({ [`${STANDALONE}/server.js`]: '' }, (root: string): void => {
      carryNotices(locationIn(root), path.join(root, STANDALONE))
      expect(existsSync(path.join(root, STANDALONE, NOTICES_FILE))).toBe(false)
      expect(existsSync(path.join(root, STANDALONE, PRODUCT_LICENSE_FILE))).toBe(false)
    })
  })
})

describe('lgplProblems', () => {
  it('passes a package the standalone output ships as installed', () => {
    inProject(
      {
        ...INSTALLED,
        [`${SHIPPED}/package.json`]: MANIFEST,
        [`${SHIPPED}/lib/libvips-cpp.so`]: LIBRARY,
      },
      (root: string): void => {
        expect(lgplProblems(root, path.join(root, STANDALONE), [LIBVIPS])).toEqual([])
      },
    )
  })

  it('passes a traced copy that left the manifest out, placed in the store entry of its version', () => {
    inProject({ ...INSTALLED, [`${SHIPPED}/lib/libvips-cpp.so`]: LIBRARY }, (root: string): void => {
      expect(lgplProblems(root, path.join(root, STANDALONE), [LIBVIPS])).toEqual([])
    })
  })

  it('fails a shipped copy that differs from the installed package', () => {
    inProject(
      {
        ...INSTALLED,
        [`${SHIPPED}/package.json`]: MANIFEST,
        [`${SHIPPED}/lib/libvips-cpp.so`]: 'a patched library\n',
      },
      (root: string): void => {
        const problems: readonly string[] = lgplProblems(root, path.join(root, STANDALONE), [LIBVIPS])
        expect(problems).toEqual([
          `${LIBVIPS.name}@${LIBVIPS.version} is licensed under LGPL alone and its copy at ${path.join(root, SHIPPED)} differs from the installed package at ${path.join('lib', 'libvips-cpp.so')}: LGPL code must ship as its own unmodified package`,
        ])
      },
    )
  })

  it('fails a package the standalone output does not carry, which the build bundled', () => {
    inProject({ ...INSTALLED, [`${STANDALONE}/server.js`]: '' }, (root: string): void => {
      const problems: readonly string[] = lgplProblems(root, path.join(root, STANDALONE), [LIBVIPS])
      expect(problems).toEqual([
        `${LIBVIPS.name}@${LIBVIPS.version} is licensed under LGPL alone and is missing from the standalone output ${path.join(root, STANDALONE)}, so the build bundled it rather than shipping it: LGPL code must ship as its own unmodified package`,
      ])
    })
  })

  it('fails every such package where the build produces no standalone output', () => {
    inProject(INSTALLED, (root: string): void => {
      expect(lgplProblems(root, undefined, [LIBVIPS])).toEqual([
        `${LIBVIPS.name}@${LIBVIPS.version} is licensed under LGPL alone, and without a Next.js standalone output nothing keeps it as its own package: a bundler merges it into the product, while LGPL code must ship as its own unmodified package`,
      ])
    })
  })

  it('passes a platform package the output leaves out, which ships nothing under LGPL', () => {
    const platform: Readonly<Record<string, string>> = {
      ...INSTALLED,
      [`${STORE}/package.json`]: JSON.stringify({ name: LIBVIPS.name, version: LIBVIPS.version, os: ['linux'] }),
    }
    inProject({ ...platform, [`${STANDALONE}/server.js`]: '' }, (root: string): void => {
      expect(lgplProblems(root, path.join(root, STANDALONE), [LIBVIPS])).toEqual([])
      expect(lgplProblems(root, undefined, [LIBVIPS])).toEqual([])
    })
  })

  it('passes where the module ships nothing under LGPL alone', () => {
    inProject(INSTALLED, (root: string): void => {
      expect(lgplProblems(root, undefined, [])).toEqual([])
    })
  })
})

describe('build in a node project with no Next.js application', () => {
  it('fails a package shipped under LGPL alone, which its bundler merges', () => {
    inProject(
      { ...INSTALLED, [`${NOTICES}/components.json`]: components([libvipsComponent()]) },
      (root: string): void => {
        const result: GateResult = build(memberAt(root), { evidenceDirectory: path.join(root, MODULE_RESULTS) })
        expect(result).toMatchObject({
          ok: false,
          summary: 'packages licensed under LGPL alone are not shipped as their own unmodified package',
        })
      },
    )
  })

  it('passes a published library, whose consumers resolve its dependencies themselves', () => {
    inProject(
      {
        ...INSTALLED,
        'package.json': '{"name":"library","license":"MIT"}\n',
        [`${NOTICES}/components.json`]: components([libvipsComponent()]),
      },
      (root: string): void => {
        const result: GateResult = build(memberAt(root), { evidenceDirectory: path.join(root, MODULE_RESULTS) })
        expect(result.isApplicable).toBe(false)
      },
    )
  })

  it('has nothing to build where the module lists no component', () => {
    inProject(INSTALLED, (root: string): void => {
      const result: GateResult = build(memberAt(root), { evidenceDirectory: path.join(root, MODULE_RESULTS) })
      expect(result.isApplicable).toBe(false)
    })
  })
})
