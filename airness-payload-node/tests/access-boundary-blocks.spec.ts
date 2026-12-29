// The fields inside blocks, judged over the reports Payload itself makes of a configuration that holds them, so the
// paths are the ones a running application is judged by.
import {
  type Block,
  buildConfig,
  type Config,
  type Field,
  getAccessResults,
  type PayloadRequest,
  type SanitizedConfig,
} from 'payload'
import { describe, expect, it } from 'vitest'
import { type AccessReport, accessReportOf, staleDeclarations, undeclaredGrants } from '@/access-boundary.js'
import { type ConfiguredField, type ConfiguredFields, configuredFieldsIn } from '@/configured-fields.js'
import type { DeclaredAccess } from '@/payload-settings.js'
import { declaringFields, NOTHING_DECLARED, OPEN } from './helpers/access-reports.js'

const isAnyone = (): boolean => true
const isNobody = (): boolean => false
const isAccount = ({ req }: { readonly req: PayloadRequest }): boolean => req.user !== null

const hint = (name: string): Field => ({ name, type: 'ui', admin: { components: {} } })
const blocksField = (name: string, ...slugs: string[]): Field => ({
  name,
  type: 'blocks',
  blocks: [],
  blockReferences: slugs,
})

const PRICE_TABLE: Block = {
  slug: 'priceTable',
  fields: [
    { name: 'price', type: 'number' },
    { name: 'margin', type: 'number', access: { read: isAccount } },
    hint('preview'),
  ],
}
// Two blocks that contain each other, through a row and through a tab, beside a tab with a name of its own.
const SECTION: Block = {
  slug: 'section',
  fields: [hint('sectionHint'), { type: 'row', fields: [blocksField('inner', 'section', 'columns')] }],
}
const COLUMNS: Block = {
  slug: 'columns',
  fields: [
    {
      type: 'tabs',
      tabs: [
        { label: 'Content', fields: [blocksField('cells', 'section')] },
        { name: 'style', fields: [hint('styleHint')] },
      ],
    },
  ],
}

const LAYOUT: Field = blocksField('layout', 'priceTable')
const nestedFields = (): Field[] => [
  blocksField('body', 'section', 'columns'),
  { name: 'aside', type: 'group', fields: [blocksField('parts', 'columns')] },
  { name: 'rows', type: 'array', fields: [blocksField('layout', 'priceTable')] },
]
const READ_ONLY: Readonly<Record<'create' | 'delete' | 'read' | 'update', () => boolean>> = {
  create: isNobody,
  read: isAnyone,
  update: isNobody,
  delete: isNobody,
}

const CONFIG: SanitizedConfig = await buildConfig({
  secret: 'fixture',
  db: { defaultIDType: 'number', init: (): object => ({}) } as unknown as Config['db'],
  typescript: { autoGenerate: false },
  blocks: [PRICE_TABLE, SECTION, COLUMNS],
  collections: [
    { slug: 'users', auth: true, fields: [] },
    {
      slug: 'pages',
      access: READ_ONLY,
      fields: [LAYOUT, { ...blocksField('draft', 'priceTable'), access: { read: isNobody } } as Field],
    },
    {
      slug: 'listings',
      access: { ...READ_ONLY, create: isAccount, update: isAccount },
      fields: [LAYOUT, { name: 'featured', type: 'checkbox', access: { create: isNobody, update: isNobody } }],
    },
    { slug: 'nested', access: READ_ONLY, fields: nestedFields() },
  ],
  globals: [{ slug: 'home', access: { read: isAnyone, update: isNobody }, fields: nestedFields() }],
})
const CONFIGURED: ConfiguredFields = configuredFieldsIn(CONFIG)

const reportFor = async (user: object | null): Promise<AccessReport> => {
  const blocks: object = Object.fromEntries((CONFIG.blocks ?? []).map((block: Block) => [block.slug, block]))
  const payload: object = { config: CONFIG, blocks, collections: {} }
  return accessReportOf(await getAccessResults({ req: { user, payload } as unknown as PayloadRequest }))
}

// What a report says of one entity, so a case names nothing of the others.
const reportOn = (report: AccessReport, slug: string): AccessReport => {
  const collection: NonNullable<AccessReport['collections']>[string] | undefined = report.collections?.[slug]
  const global: NonNullable<AccessReport['globals']>[string] | undefined = report.globals?.[slug]
  return {
    collections: collection === undefined ? {} : { [slug]: collection },
    globals: global === undefined ? {} : { [slug]: global },
  }
}

const STRANGER: AccessReport = await reportFor(null)
const ACCOUNT: AccessReport = await reportFor({ id: 1, collection: 'users' })

const IN_TABLE: readonly string[] = ['price', 'id', 'blockName'].map((name: string) => `layout.priceTable.${name}`)
const PUBLIC: readonly DeclaredAccess[] = declaringFields('pages', 'read', [
  'layout',
  ...IN_TABLE,
  'updatedAt',
  'createdAt',
])

// A report whose blocks Payload collapsed, wholly or one at a time.
const collapsed = (blocks: boolean | Readonly<Record<string, boolean | { readonly fields: true }>>): AccessReport => ({
  collections: { pages: { read: OPEN, fields: { layout: { read: OPEN, blocks } } } },
})

describe('undeclaredGrants over the fields of a block', () => {
  it('namesEachByTheFieldTheBlockAndItself', () => {
    expect(undeclaredGrants(reportOn(STRANGER, 'pages'), NOTHING_DECLARED, CONFIGURED)).toEqual([
      'pages.read',
      'pages.read.layout',
      'pages.read.layout.priceTable.price',
      'pages.read.layout.priceTable.id',
      'pages.read.layout.priceTable.blockName',
      'pages.read.updatedAt',
      'pages.read.createdAt',
    ])
  })

  // The defect the walk exists for: the blocks field is public and declared, and one field inside a block is not. The
  // second is named beneath a field that reads as closed, because Payload asks a rule here without a document, so one
  // that reads the document may open the field for some of them.
  it('reportsAFieldInsideADeclaredBlocksField', () => {
    expect(undeclaredGrants(reportOn(STRANGER, 'pages'), PUBLIC, CONFIGURED)).toEqual([])
    expect(undeclaredGrants(reportOn(ACCOUNT, 'pages'), PUBLIC, CONFIGURED)).toEqual([
      'pages.read.layout.priceTable.margin',
      'pages.read.draft.priceTable.margin',
    ])
  })

  // An account that may create, read and update a whole field gets it reported as a bare `true`, which says nothing of
  // the field inside that a stranger is refused.
  it('namesWhatLiesBeneathAFieldPayloadCollapsed', () => {
    const report: AccessReport = reportOn(ACCOUNT, 'listings')
    expect(report.collections?.['listings']?.fields).toMatchObject({ layout: true })
    const declared: readonly DeclaredAccess[] = [
      ...declaringFields('listings', 'read', ['layout', ...IN_TABLE, 'featured', 'createdAt', 'updatedAt']),
      ...declaringFields('listings', 'create', ['layout.**', 'createdAt', 'updatedAt']),
      ...declaringFields('listings', 'update', ['layout.**', 'createdAt', 'updatedAt']),
    ]
    expect(undeclaredGrants(report, declared, CONFIGURED)).toEqual(['listings.read.layout.priceTable.margin'])
  })

  it('coversEveryBlockByASubtreeAndCallsAPathNoBlockHasStale', () => {
    const subtree: readonly string[] = ['layout.**', 'draft.**', 'updatedAt', 'createdAt']
    const report: AccessReport = reportOn(ACCOUNT, 'pages')
    expect(undeclaredGrants(report, declaringFields('pages', 'read', subtree))).toEqual([])
    expect(staleDeclarations(report, declaringFields('pages', 'read', subtree))).toEqual([])
    expect(staleDeclarations(report, declaringFields('pages', 'read', ['layout.priceTable.gone']))).toHaveLength(1)
  })

  it('namesTheFieldsOfACollapsedMapSinglyAndLetsAStarStandForThem', () => {
    const report: AccessReport = collapsed({ priceTable: { fields: true } })
    const names: readonly string[] = ['price', 'margin', 'id', 'blockName'].map(
      (name: string) => `layout.priceTable.${name}`,
    )
    expect(undeclaredGrants(report, declaringFields('pages', 'read', ['layout']), CONFIGURED)).toEqual(
      names.map((name: string): string => `pages.read.${name}`),
    )
    for (const declared of [names, ['layout.priceTable.*']]) {
      const entry: readonly DeclaredAccess[] = declaringFields('pages', 'read', ['layout', ...declared])
      expect(undeclaredGrants(report, entry, CONFIGURED)).toEqual([])
      expect(staleDeclarations(report, entry, CONFIGURED)).toEqual([])
    }
    const outer: readonly DeclaredAccess[] = declaringFields('pages', 'read', ['layout', '*'])
    expect(undeclaredGrants(report, outer, CONFIGURED)).toHaveLength(names.length)
    expect(staleDeclarations(report, outer, CONFIGURED)).toHaveLength(1)
  })

  it('namesACollapsedMapOfFieldsOrOfBlocksAsEveryOneWithoutAConfiguration', () => {
    const layout: readonly DeclaredAccess[] = declaringFields('pages', 'read', ['layout'])
    expect(undeclaredGrants(collapsed(true), layout)).toEqual(['pages.read.layout.*'])
    expect(undeclaredGrants(collapsed({ quote: { fields: true } }), layout)).toEqual(['pages.read.layout.quote.*'])
    expect(undeclaredGrants(collapsed({ quote: true }), layout)).toEqual(['pages.read.layout.quote.*'])
  })
})

describe('configuredFieldsIn', () => {
  // Every path of the report against every path of the configuration, so neither walk can lose one the other knows.
  // The margin is the one field a stranger is refused.
  it.each(['nested', 'home'])('namesTheFieldsOf %s AsPayloadReportsThem', (slug: string) => {
    const prefix: string = `${slug}.read.`
    const reported: readonly string[] = undeclaredGrants(reportOn(STRANGER, slug), NOTHING_DECLARED)
      .filter((path: string): boolean => path.startsWith(prefix))
      .map((path: string): string => path.slice(prefix.length))
    const configured: readonly string[] = (CONFIGURED[slug] ?? []).map((field: ConfiguredField): string => field.path)
    expect(reported).toContain('body.section.inner.columns.style.styleHint')
    expect(new Set(configured)).toEqual(new Set([...reported, 'rows.layout.priceTable.margin']))
  })
})
