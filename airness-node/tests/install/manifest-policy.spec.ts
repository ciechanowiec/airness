import { describe, expect, it } from 'vitest'
import { manifestFindings } from '@/install/manifest-policy.js'

const NODE: string = '26.15.1'
const ROOT: Readonly<Record<string, unknown>> = { version: '1.0.0', type: 'module', private: true }
const MEMBER: Readonly<Record<string, unknown>> = { ...ROOT, description: 'The shop.' }

const enginesOf = (range: unknown): readonly string[] =>
  manifestFindings({ manifest: { engines: { node: range } }, root: undefined, node: NODE })

describe('the Node range of a manifest', () => {
  it.each(['>=26', '^26.1.0', '26.x', '24 || 26', '>=24 <27', '26.15.1', '*'])('admits %s', (range: string) => {
    expect(enginesOf(range)).toStrictEqual([])
  })

  it.each(['24', '<26.0.0', '^26.16.0', '26.15.0', '>=27'])('refuses %s', (range: string) => {
    expect(enginesOf(range)).toStrictEqual([
      `engines.node is ${range}, which leaves out the pinned Node 26.15.1; write a range that holds it`,
    ])
  })

  it.each(['latest', '', 26, {}])('refuses %j, which is no range', (range: unknown) => {
    expect(enginesOf(range)).toHaveLength(1)
  })

  it('passes a manifest that states none', () => {
    expect(manifestFindings({ manifest: { engines: { pnpm: '>=12' } }, root: undefined, node: NODE })).toStrictEqual([])
  })
})

describe('a member of a workspace', () => {
  it('passes when it states what the root states', () => {
    expect(manifestFindings({ manifest: MEMBER, root: ROOT, node: NODE })).toStrictEqual([])
  })

  it('passes a published member', () => {
    expect(manifestFindings({ manifest: { ...MEMBER, private: false }, root: ROOT, node: NODE })).toStrictEqual([])
  })

  it('departs from the root in its version and its module type', () => {
    expect(
      manifestFindings({ manifest: { ...MEMBER, version: '0.1.0', type: undefined }, root: ROOT, node: NODE }),
    ).toStrictEqual([
      'version is 0.1.0, but the workspace root states 1.0.0; state the same in both',
      'type is none, but the workspace root states module; state the same in both',
    ])
  })

  it('states its own version and module type where the root states none', () => {
    expect(manifestFindings({ manifest: MEMBER, root: { private: true }, node: NODE })).toStrictEqual([])
  })

  it.each([undefined, '', '  '])('says what it is, and %j does not', (description: string | undefined) => {
    expect(manifestFindings({ manifest: { ...MEMBER, description }, root: ROOT, node: NODE })).toStrictEqual([
      'description is missing; say in one sentence what this member is',
    ])
  })

  it.each([undefined, 'true'])('says whether it is private, and %j does not', (stated: string | undefined) => {
    expect(manifestFindings({ manifest: { ...MEMBER, private: stated }, root: ROOT, node: NODE })).toStrictEqual([
      'private is not stated; write true, or false for a member that is published',
    ])
  })
})
