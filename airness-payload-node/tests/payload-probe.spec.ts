import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { type InheritedAccessReport, parseInheritedAccessReport } from '@/payload-defaults.js'
import { parseLivePreviewReport } from '@/payload-live-preview.js'
import { inheritedAccessProbe } from '@/payload-probe.js'
import { parsePayloadSecurityReport } from '@/payload-security.js'
import { parseUploadStorageReport } from '@/payload-storage.js'
import { projectForTest } from './helpers/temporary-project.js'

// A stand-in for Payload's default access and for a built configuration, as plain modules.
const DEFAULT_ACCESS: string = 'export const defaultAccess = ({ req }) => Boolean(req.user)\n'

const probeOf = async (config: string): Promise<string> => {
  const root: string = projectForTest({
    'defaultAccess.mjs': DEFAULT_ACCESS,
    'payload.config.mjs': `import { defaultAccess } from './defaultAccess.mjs'\n${config}`,
  })
  return await inheritedAccessProbe(path.join(root, 'payload.config.mjs'), path.join(root, 'defaultAccess.mjs'))
}

const decided: string = '{ create: () => false, read: () => false, update: () => false, delete: () => false }'

describe('inheritedAccessProbe', () => {
  it('reports an entity that keeps Payload default access, and one that decides its own', async () => {
    const output: string = await probeOf(
      [
        'export default Promise.resolve({',
        `  collections: [{ slug: 'posts', access: ${decided} }, { slug: 'tags', access: { read: defaultAccess } }],`,
        "  globals: [{ slug: 'header', access: { read: () => true } }],",
        '})',
      ].join('\n'),
    )
    const report: InheritedAccessReport | undefined = parseInheritedAccessReport(output)
    expect(report?.collections).toStrictEqual([
      { slug: 'posts', inherited: [] },
      { slug: 'tags', inherited: ['create', 'read', 'update', 'delete'] },
    ])
    expect(report?.globals).toStrictEqual([{ slug: 'header', inherited: ['update'] }])
  })

  it("reports an entity Payload built with its admin panel default as keeping Payload's access", async () => {
    const root: string = projectForTest({
      'defaultAccess.mjs': DEFAULT_ACCESS,
      'defaultAdminPanelUserAccess.mjs':
        'export const defaultAdminPanelUserAccess = ({ req }) => Boolean(req.user) && req.user.collection === "users"\n',
      'payload.config.mjs': [
        "import { defaultAdminPanelUserAccess } from './defaultAdminPanelUserAccess.mjs'",
        'const access = defaultAdminPanelUserAccess',
        'export default {',
        "  collections: [{ slug: 'payload-folders', access: { create: access, read: access, update: access, delete: access } }],",
        '  globals: [],',
        '}',
      ].join('\n'),
    })
    const output: string = await inheritedAccessProbe(
      path.join(root, 'payload.config.mjs'),
      path.join(root, 'defaultAccess.mjs'),
    )
    expect(parseInheritedAccessReport(output)?.collections).toStrictEqual([
      { slug: 'payload-folders', inherited: ['create', 'read', 'update', 'delete'] },
    ])
  })

  it('asks a drafts-enabled read what it answers a stranger, and reports a throw as undecidable', async () => {
    const output: string = await probeOf(
      [
        'export default {',
        '  collections: [',
        `    { slug: 'open', versions: { drafts: true }, access: { ...${decided}, read: () => true } },`,
        `    { slug: 'filtered', versions: { drafts: true }, access: { ...${decided}, read: () => ({ status: { equals: 'published' } }) } },`,
        `    { slug: 'broken', versions: { drafts: true }, access: { ...${decided}, read: () => { throw new Error('needs a user') } } },`,
        '  ],',
        '  globals: [],',
        '}',
      ].join('\n'),
    )
    const kinds: readonly string[] = (parseInheritedAccessReport(output)?.draftReads ?? []).map(
      (entry): string => entry.anonymousRead.kind,
    )
    expect(kinds).toStrictEqual(['open', 'filtered', 'undecidable'])
  })

  it('reports the resolved authentication settings beside the access', async () => {
    const output: string = await probeOf(
      "export default { collections: [{ slug: 'users', auth: { disableLocalStrategy: true } }], globals: [] }",
    )
    expect(parsePayloadSecurityReport(output)?.authentication[0]).toMatchObject({ slug: 'users', local: false })
  })

  it('reports where each upload collection of the built configuration stores its files', async () => {
    const output: string = await probeOf(
      [
        'export default { collections: [',
        `  { slug: 'local', upload: true, access: ${decided} },`,
        `  { slug: 'remote', upload: { disableLocalStorage: true }, access: ${decided} },`,
        '], globals: [] }',
      ].join('\n'),
    )
    expect(parseUploadStorageReport(output)?.uploadStorage).toStrictEqual([
      { slug: 'local', local: true },
      { slug: 'remote', local: false },
    ])
  })

  it('reports whether each entity that keeps drafts enables Live Preview', async () => {
    const output: string = await probeOf(
      [
        "export default { admin: { livePreview: { url: '/preview', globals: ['home'] } }, collections: [",
        `  { slug: 'posts', versions: { drafts: true }, access: ${decided} },`,
        `  { slug: 'tags', access: ${decided} },`,
        `  { slug: 'media', upload: true, admin: { livePreview: { url: '/media' } }, access: ${decided} },`,
        `], globals: [{ slug: 'home', versions: { drafts: true }, access: { read: () => false, update: () => false } }] }`,
      ].join('\n'),
    )
    expect(parseLivePreviewReport(output)?.livePreview).toStrictEqual([
      { kind: 'collection', slug: 'posts', upload: false, enabled: false, hasUrl: true },
      { kind: 'collection', slug: 'media', upload: true, enabled: true, hasUrl: true },
      { kind: 'global', slug: 'home', upload: false, enabled: true, hasUrl: true },
    ])
  })

  it('refuses a module whose default export is no built configuration', async () => {
    await expect(probeOf('export default { collections: [] }')).rejects.toThrow('is not a built Payload configuration')
  })

  it("refuses a default-access module that holds no Payload's default access", async () => {
    const root: string = projectForTest({
      'defaultAccess.mjs': 'export const other = 1\n',
      'config.mjs': 'export default {}',
    })
    await expect(
      inheritedAccessProbe(path.join(root, 'config.mjs'), path.join(root, 'defaultAccess.mjs')),
    ).rejects.toThrow("Payload's default access could not be established")
  })
})
