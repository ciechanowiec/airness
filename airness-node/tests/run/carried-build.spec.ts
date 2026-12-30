// The build gate's record of the carried packages a Next.js build ships, against a stand-in for an installed next.
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import type { GateContext, GateResult } from '@/gate-result.js'
import { type Member, writeJson } from '@/project.js'
import { build } from '@/run/gate-build.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt, removeProject, temporaryProject } from '../helpers/temporary-project.js'

// A command that succeeds, and the configuration loader the gate's probe calls, which names the build directory.
const FAKE_NEXT: Readonly<Record<string, string>> = {
  'node_modules/next/package.json': '{"name":"next","version":"16.4.2","bin":{"next":"bin.cjs"}}\n',
  'node_modules/next/bin.cjs': 'process.exitCode = 0\n',
  'node_modules/next/dist/server/config.js': "module.exports = { default: async () => ({ distDir: '.next' }) }\n",
}

describe('the build gate of a Next.js application', PROCESS_TIME, () => {
  it('records what the build ships of the carried packages, also when the build breaches a license', () => {
    const store: string = 'node_modules/.pnpm/next@16.4.2/node_modules/next'
    const lockfile: string = [
      "lockfileVersion: '9.0'",
      'importers:',
      '  .:',
      '    dependencies:',
      '      next:',
      '        specifier: 16.4.2',
      '        version: 16.4.2',
      'packages:',
      '  next@16.4.2:',
      '    resolution: {integrity: sha512-abc}',
      'snapshots:',
      '  next@16.4.2: {}',
      '',
    ].join('\n')
    const lgpl: string = JSON.stringify({
      contract: 1,
      components: [{ kind: 'npm', lgplOnly: true, package: 'copyleft', version: '1.0.0', project: '.' }],
    })
    const files: Readonly<Record<string, string>> = {
      ...FAKE_NEXT,
      'pnpm-lock.yaml': lockfile,
      [`${store}/package.json`]: '{"name":"next","version":"16.4.2"}',
      [`${store}/dist/compiled/busboy/package.json`]: '{"name":"busboy"}',
      '.next/BUILD_ID': 'one\n',
      '.next/static/chunks/main.js': '',
      [`.next/standalone/${store}/dist/compiled/busboy/index.js`]: '',
    }
    const evidence: string = 'target/airness/node/module'
    const root: string = temporaryProject(files)
    try {
      const member: Member = { ...memberAt(root, { dependencies: { next: '16.4.2' } }), hasOwnRuntime: true }
      const context: GateContext = { evidenceDirectory: path.join(member.root, evidence) }
      const recorded = (): unknown => JSON.parse(readFileSync(path.join(member.root, evidence, 'carried.json'), 'utf8'))
      const expected: object = { builds: [{ member: '.', packages: [{ name: 'busboy', carrier: 'next@16.4.2' }] }] }
      const passing: GateResult = build(member, context)
      expect(passing.summary).toContain(
        'ships 1 package(s) its dependencies carry; no source map explains its static scripts',
      )
      expect(recorded()).toMatchObject(expected)
      writeJson(path.join(member.root, 'target/airness/notices/components.json'), JSON.parse(lgpl))
      writeJson(path.join(member.root, evidence, 'carried.json'), {})
      expect(build(member, context).ok).toBe(false)
      expect(recorded()).toMatchObject(expected)
    } finally {
      removeProject(root)
    }
  })

  it('fails where the packages an application depends on cannot be read, since nothing tells what they carry', () => {
    const root: string = temporaryProject({ ...FAKE_NEXT, '.next/BUILD_ID': 'one\n' })
    try {
      const member: Member = { ...memberAt(root, { dependencies: { next: '16.4.2' } }), hasOwnRuntime: true }
      const result: GateResult = build(member, { evidenceDirectory: path.join(root, 'target/airness/node/module') })
      expect(result).toMatchObject({ ok: false, summary: 'the packages the shipped packages carry cannot be read' })
    } finally {
      removeProject(root)
    }
  })

  it('names no gap where source maps explain every script', () => {
    const root: string = temporaryProject({
      ...FAKE_NEXT,
      'pnpm-lock.yaml': "lockfileVersion: '9.0'\nimporters:\n  .: {}\n",
      'node_modules/.pnpm/lock.yaml': '',
      '.next/BUILD_ID': 'one\n',
      '.next/static/chunks/main.js': '',
      '.next/static/chunks/main.js.map': '{"version":3,"sources":[]}',
    })
    try {
      const member: Member = { ...memberAt(root, { dependencies: { next: '16.4.2' } }), hasOwnRuntime: true }
      const result: GateResult = build(member, { evidenceDirectory: path.join(root, 'target/airness/node/module') })
      expect(result.summary).toBe('the production build succeeds and ships 0 package(s) its dependencies carry')
    } finally {
      removeProject(root)
    }
  })
})
