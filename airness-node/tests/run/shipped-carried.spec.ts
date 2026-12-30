// Which carried packages a finished Next.js build ships, against build directories laid out as Next.js writes them.
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import type { ShippedCopy } from '@/install/carried-evidence.js'
import type { InstalledPackage } from '@/install/installed-packages.js'
import { type ShippedCarried, shippedCarried } from '@/run/shipped-carried.js'
import { removeProject, temporaryProject } from '../helpers/temporary-project.js'

const ENTRY: string = 'next@16.5.3_react@19.3.0'
const NEXT: string = `node_modules/.pnpm/${ENTRY}/node_modules/next`
const STANDALONE: string = '.next/standalone'
const NAMES: readonly string[] = ['kept', 'left-out', 'merged', 'prebuilt', 'nested', 'nested/inner']

const INSTALLED: Readonly<Record<string, string>> = {
  [`${NEXT}/package.json`]: '{"name":"next","version":"16.5.3"}',
  ...Object.fromEntries(
    NAMES.flatMap((name: string): readonly (readonly [string, string])[] => [
      [`${NEXT}/dist/compiled/${name}/package.json`, JSON.stringify({ name: name.replace('/', '.'), license: 'MIT' })],
      [`${NEXT}/dist/compiled/${name}/LICENSE`, `${name} terms\n`],
    ]),
  ),
}

const mapOf = (...sources: readonly string[]): string => JSON.stringify({ version: 3, sources, mappings: '' })

const shippedBy = (files: Readonly<Record<string, string>>): ShippedCarried => {
  const root: string = temporaryProject({ ...INSTALLED, '.next/BUILD_ID': 'one\n', ...files })
  const next: InstalledPackage = {
    name: 'next',
    version: '16.5.3',
    directory: path.join(root, NEXT),
    manifest: {},
  }
  const other: InstalledPackage = { ...next, version: '15.0.0' }
  try {
    return shippedCarried(path.join(root, '.next'), path.join(root, STANDALONE), [next, other])
  } finally {
    removeProject(root)
  }
}

const listed = (shipped: ShippedCarried): readonly string[] =>
  shipped.packages.map((each: ShippedCopy): string => `${each.name}${each.merged ? ' merged' : ''}`)

describe('the carried packages a build ships', () => {
  it('names one whose files the standalone output keeps, with the legal file the output lacks, and no other', () => {
    const shipped: ShippedCarried = shippedBy({ [`${STANDALONE}/${NEXT}/dist/compiled/kept/index.js`]: 'kept\n' })
    expect(listed(shipped)).toEqual(['kept'])
    expect(shipped.packages[0]?.notices).toEqual({ LICENSE: 'kept terms\n' })
  })

  it('names one a chunk merged, through an encoded path and through the sections of a map', () => {
    const encoded: string = `../../../${encodeURIComponent('node_modules/.pnpm')}/${encodeURIComponent(ENTRY)}/node_modules/next/dist/compiled/merged/index.js`
    const sectioned: string = JSON.stringify({ sections: [{ map: { sources: [encoded.replaceAll('%2F', '/')] } }] })
    const shipped: ShippedCarried = shippedBy({
      [`${STANDALONE}/server.js`]: '',
      '.next/server/chunks/one.js.map': sectioned,
      '.next/server/chunks/own.js.map': mapOf('../../src/page.tsx', '../%zz.js'),
    })
    expect(listed(shipped)).toEqual(['merged merged'])
  })

  it('names one the publisher merged into a bundle that ships, whether kept or merged again', () => {
    const bundle: string = 'dist/compiled/next-server/app.prod.js'
    const prebuilt: Readonly<Record<string, string>> = {
      [`${NEXT}/${bundle}.map`]: mapOf('webpack://next/./dist/compiled/prebuilt/index.js', 'webpack://next/webpack/x'),
    }
    const relative: Readonly<Record<string, string>> = { [`${NEXT}/${bundle}.map`]: mapOf('../prebuilt/index.js') }
    const kept: Readonly<Record<string, string>> = { [`${STANDALONE}/${NEXT}/${bundle}`]: 'bundle\n' }
    const chunk: Readonly<Record<string, string>> = {
      [`${STANDALONE}/server.js`]: '',
      '.next/static/chunk.js.map': mapOf(`../../${NEXT}/${bundle}`),
    }
    expect(listed(shippedBy({ ...prebuilt, ...kept }))).toEqual(['prebuilt merged'])
    expect(listed(shippedBy({ ...relative, ...kept }))).toEqual(['prebuilt merged'])
    expect(listed(shippedBy({ ...prebuilt, ...chunk }))).toEqual(['prebuilt merged'])
  })

  it('counts one both kept and merged as both, and gives a file to the deepest package that holds it', () => {
    const shipped: ShippedCarried = shippedBy({
      [`${STANDALONE}/${NEXT}/dist/compiled/kept/index.js`]: 'kept\n',
      [`${STANDALONE}/${NEXT}/dist/compiled/nested/inner/index.js`]: 'inner\n',
      '.next/server/one.js.map': mapOf(`../../${NEXT}/dist/compiled/kept/index.js`),
    })
    expect(listed(shipped)).toEqual(['kept merged', 'nested.inner'])
  })

  it('takes no package to be merged into itself by the source maps it ships', () => {
    const own: string = `${NEXT}/dist/compiled/kept/index.js`
    const shipped: ShippedCarried = shippedBy({ [`${STANDALONE}/${own}`]: '', [`${own}.map`]: mapOf('./source.ts') })
    expect(listed(shipped)).toEqual(['kept'])
  })

  it('follows the sections of a map however deep a package nests them', () => {
    const depth: number = 20_000
    const innermost: string = mapOf(`../../${NEXT}/dist/compiled/merged/a.js`)
    const deep: string = ['{"sections":[{"map":'.repeat(depth), innermost, '}]}'.repeat(depth)].join('')
    expect(listed(shippedBy({ '.next/server/a.js.map': deep }))).toEqual(['merged merged'])
  })

  it('names the output whose scripts no source map explains', () => {
    const scripts: Readonly<Record<string, string>> = { '.next/server/a.js': '', '.next/static/chunks/b.js': '' }
    expect(shippedBy({ ...scripts, '.next/server/a.js.map': mapOf('a.ts') }).unmapped).toEqual(['static'])
    expect(shippedBy(scripts).unmapped).toEqual(['server', 'static'])
    expect(shippedBy({ '.next/static/site.css': '' }).unmapped).toEqual([])
  })

  it('reads the trace files of a build that makes no standalone output', () => {
    const trace: string = JSON.stringify({ version: 1, files: [`../${NEXT}/dist/compiled/kept/index.js`] })
    expect(listed(shippedBy({ '.next/next-server.js.nft.json': trace }))).toEqual(['kept'])
    expect(listed(shippedBy({ '.next/server/app/page.js.nft.json': trace, '.next/server/page.js.map': '{' }))).toEqual([
      'kept',
    ])
  })
})
