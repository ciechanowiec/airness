import { describe, expect, it } from 'vitest'
import { type AccessReport, accessReportOf, staleDeclarations, undeclaredGrants } from '@/access-boundary.js'
import { type ConfiguredField, type ConfiguredFields, configuredFieldsIn } from '@/configured-fields.js'
import type { DeclaredAccess } from '@/payload-settings.js'
import { declaring, declaringFields, NOTHING_DECLARED, OPEN } from './helpers/access-reports.js'

// The mirror of undeclaredGrants. A declaration nothing bears out is the access-boundary twin of an
// exclusion that excludes nothing: it records a decision with no effect, and it covers the field the
// day it is exposed again. The one form that may name more than the report shows is the subtree, and
// only while something beneath it is granted.
describe('staleDeclarations', () => {
  const Media: AccessReport = {
    collections: {
      media: {
        read: OPEN,
        fields: {
          alt: { read: OPEN },
          sizes: {
            read: OPEN,
            fields: { thumbnail: { read: OPEN, fields: { url: { read: OPEN } } } },
          },
        },
      },
    },
  }

  it('acceptsADeclarationTheApplicationBearsOut', () => {
    expect(staleDeclarations(Media, declaringFields('media', 'read', ['alt']))).toEqual([])
    expect(staleDeclarations(Media, declaring('media', 'read'))).toEqual([])
  })

  it('reportsAnEntryForAnOperationNobodyIsGranted', () => {
    expect(staleDeclarations(Media, declaring('media', 'update'))).toEqual([
      'publicAccess entry "media.update" covers no grant the application makes; the access rule was ' +
        'closed or the entity renamed, so remove the entry',
    ])
  })

  it('namesTheListTheEntryStandsIn', () => {
    expect(staleDeclarations(Media, declaringFields('media', 'read', ['prefix']), {}, 'signedInAccess')).toEqual([
      'signedInAccess entry "media.read.prefix" covers no grant the application makes; the field was ' +
        'renamed, hidden or misspelt, so correct or remove it',
    ])
  })

  it('reportsAnEntryForAnEntityTheReportDoesNotName', () => {
    expect(staleDeclarations(Media, declaring('posts', 'read'))).toHaveLength(1)
  })

  it('reportsAFieldNoGrantMatches', () => {
    expect(staleDeclarations(Media, declaringFields('media', 'read', ['alt', 'prefix']))).toEqual([
      'publicAccess entry "media.read.prefix" covers no grant the application makes; the field was ' +
        'renamed, hidden or misspelt, so correct or remove it',
    ])
  })

  it('reportsAFieldGrantedUnderAnotherOperationOnly', () => {
    const report: AccessReport = {
      collections: { media: { read: OPEN, update: OPEN, fields: { alt: { read: OPEN } } } },
    }
    expect(staleDeclarations(report, declaringFields('media', 'update', ['alt']))).toHaveLength(1)
  })

  it('acceptsASubtreeWhileAnythingBeneathItIsGranted', () => {
    expect(staleDeclarations(Media, declaringFields('media', 'read', ['sizes.**']))).toEqual([])
  })

  it('reportsASubtreeUnderWhichNothingIsGranted', () => {
    expect(staleDeclarations(Media, declaringFields('media', 'read', ['sizesLegacy.**']))).toHaveLength(1)
  })

  it('reportsTheSpellingsThatAreLiteralsMatchingNothing', () => {
    const literals: readonly string[] = ['**', 'sizes.**.url', 'sizes.*']
    expect(staleDeclarations(Media, declaringFields('media', 'read', literals))).toHaveLength(literals.length)
  })

  it('acceptsAStarAgainstAMapPayloadCollapsed', () => {
    const report: AccessReport = { collections: { media: { read: OPEN, fields: true } } }
    expect(staleDeclarations(report, declaringFields('media', 'read', ['*']))).toEqual([])
    expect(staleDeclarations(report, declaringFields('media', 'read', ['alt']))).toHaveLength(1)
  })

  it('reportsInDeclarationOrder', () => {
    const declared: readonly DeclaredAccess[] = [
      ...declaring('posts', 'read'),
      ...declaringFields('media', 'read', ['gone']),
    ]
    expect(staleDeclarations(Media, declared).map((finding: string): string => finding.split('"', 2)[1] ?? '')).toEqual(
      ['posts.read', 'media.read.gone'],
    )
  })
})

// A `type: 'ui'` field is a panel control with nothing stored behind it, and Payload reports it exactly
// as it reports a real column. Only the built configuration can tell them apart, and the walk over it
// has to compose a path the way the response composes one - a named field adds a segment, an unnamed
// container hoists its children, and a block adds its slug beneath the field that holds it.
const withFields = (fields: readonly unknown[]): unknown => ({
  collections: [{ slug: 'media', fields }],
})

// The paths of each entity that have nothing stored behind them.
const datalessFieldsIn = (config: unknown): Readonly<Record<string, readonly string[]>> =>
  Object.fromEntries(
    Object.entries(configuredFieldsIn(config)).flatMap(
      ([slug, fields]: readonly [string, readonly ConfiguredField[]]): readonly (readonly [string, string[]])[] => {
        const paths: string[] = fields.filter((field) => field.isDataless).map((field) => field.path)
        return paths.length === 0 ? [] : [[slug, paths]]
      },
    ),
  )

describe('configuredFieldsIn', () => {
  const Banner: unknown = { name: 'banner', type: 'ui' }

  it('namesAUiFieldDeclaredAtTheTopLevel', () => {
    expect(datalessFieldsIn(withFields([Banner, { name: 'alt', type: 'text' }]))).toEqual({
      media: ['banner'],
    })
  })

  it('addsASegmentForTheNamedGroupAUiFieldSitsIn', () => {
    const config: unknown = withFields([{ name: 'meta', type: 'group', fields: [Banner] }])
    expect(datalessFieldsIn(config)).toEqual({ media: ['meta.banner'] })
  })

  it('hoistsAUiFieldOutOfAnUnnamedContainerAsPayloadReportsIt', () => {
    for (const type of ['row', 'collapsible', 'group']) {
      expect(datalessFieldsIn(withFields([{ type, fields: [Banner] }]))).toEqual({
        media: ['banner'],
      })
    }
  })

  it('addsASegmentForANamedTab', () => {
    const config: unknown = withFields([{ type: 'tabs', tabs: [{ name: 'settings', fields: [Banner] }] }])
    expect(datalessFieldsIn(config)).toEqual({ media: ['settings.banner'] })
  })

  it('hoistsAUiFieldOutOfAnUnnamedTab', () => {
    const config: unknown = withFields([{ type: 'tabs', tabs: [{ label: 'Settings', fields: [Banner] }] }])
    expect(datalessFieldsIn(config)).toEqual({ media: ['banner'] })
  })

  it('addsTheSlugOfTheBlockAUiFieldSitsIn', () => {
    const config: unknown = withFields([
      { name: 'layout', type: 'blocks', blocks: [{ slug: 'hero', fields: [Banner] }] },
    ])
    expect(datalessFieldsIn(config)).toEqual({ media: ['layout.hero.banner'] })
  })

  it('followsABlockNamedBySlugAndWalksOneThatContainsItselfOnce', () => {
    const inner: unknown = { name: 'inner', type: 'blocks', blocks: [], blockReferences: ['section', 'unknown'] }
    const config: unknown = {
      blocks: [{ slug: 'section', fields: [Banner, inner] }],
      collections: [
        { slug: 'media', fields: [{ name: 'layout', type: 'blocks', blocks: [], blockReferences: ['section'] }] },
      ],
    }
    expect(datalessFieldsIn(config)).toEqual({ media: ['layout.section.banner'] })
  })

  it('ignoresAUiFieldWithNoNameBecauseNothingReportsOne', () => {
    expect(datalessFieldsIn(withFields([{ type: 'ui' }]))).toEqual({})
  })

  it('namesNoEntityThatStoresSomethingBehindEveryFieldItReports', () => {
    expect(datalessFieldsIn(withFields([{ name: 'alt', type: 'text' }]))).toEqual({})
  })

  it('joinsTheFieldsOfACollectionAndAGlobalThatShareASlug', () => {
    const shared: ConfiguredFields = configuredFieldsIn({
      collections: [{ slug: 'media', fields: [{ name: 'alt', type: 'text' }] }],
      globals: [{ slug: 'media', fields: [Banner] }],
    })
    expect(shared['media']?.map((field: ConfiguredField): string => field.path)).toEqual(['alt', 'banner'])
  })

  it('readsGlobalsExactlyAsItReadsCollections', () => {
    const config: unknown = { globals: [{ slug: 'settings', fields: [Banner] }] }
    expect(datalessFieldsIn(config)).toEqual({ settings: ['banner'] })
  })

  it('answersNothingForSomethingThatIsNotABuiltConfiguration', () => {
    expect(datalessFieldsIn(undefined)).toEqual({})
  })
})

// A permission over a field that holds nothing is not a finding a project could answer: the field
// carries no `access` property to close it with. It is dropped from both directions, so a declaration
// naming one is reported stale and can be removed rather than sitting there forever.
describe('the grants a field storing nothing makes', () => {
  const Media: AccessReport = {
    collections: {
      media: {
        read: OPEN,
        fields: {
          alt: { read: OPEN },
          banner: { read: OPEN },
          sizes: { read: OPEN, fields: { banner: { read: OPEN } } },
        },
      },
    },
  }
  const Dataless: ConfiguredFields = { media: [{ path: 'banner', isDataless: true, captions: [] }] }

  it('dropsThePathTheConfigurationStoresNothingBehind', () => {
    expect(undeclaredGrants(Media, declaring('media', 'read'), Dataless)).not.toContain('media.read.banner')
  })

  it('keepsADataFieldSharingItsNameAtAnotherLevel', () => {
    expect(undeclaredGrants(Media, declaring('media', 'read'), Dataless)).toEqual([
      'media.read.alt',
      'media.read.sizes',
      'media.read.sizes.banner',
    ])
  })

  it('judgesEveryReportedPathWhenNoConfigurationIsKnown', () => {
    expect(undeclaredGrants(Media, declaring('media', 'read'))).toContain('media.read.banner')
  })

  it('keepsADataFieldThatSharesItsPathWithTheControlThatShowsIt', () => {
    const shown: ConfiguredFields = {
      media: [
        { path: 'banner', isDataless: false, captions: [] },
        { path: 'banner', isDataless: true, captions: [] },
      ],
    }
    expect(undeclaredGrants(Media, declaring('media', 'read'), shown)).toContain('media.read.banner')
  })

  it('leavesTheEntityLevelGrantAlone', () => {
    const report: AccessReport = {
      collections: { media: { read: OPEN, fields: { banner: { read: OPEN } } } },
    }
    expect(undeclaredGrants(report, NOTHING_DECLARED, Dataless)).toEqual(['media.read'])
  })

  it('reportsADeclarationNamingOneAsStaleSoItCanBeRemovedForGood', () => {
    const declared: readonly DeclaredAccess[] = declaringFields('media', 'read', ['banner'])
    expect(staleDeclarations(Media, declared, Dataless)).toHaveLength(1)
    expect(staleDeclarations(Media, declared)).toEqual([])
  })

  it('reportsASubtreeWhoseOnlyGrantsStoreNothing', () => {
    const report: AccessReport = {
      collections: { media: { read: OPEN, fields: { sizes: { read: OPEN } } } },
    }
    const dataless: ConfiguredFields = { media: [{ path: 'sizes', isDataless: true, captions: [] }] }
    expect(staleDeclarations(report, declaringFields('media', 'read', ['sizes.**']), dataless)).toHaveLength(1)
  })
})

describe('accessReportOf', () => {
  it('reads an object answer as the report, and any other answer as one that grants nothing', () => {
    expect(accessReportOf({ canAccessAdmin: false })).toStrictEqual({ canAccessAdmin: false })
    expect(accessReportOf('denied')).toStrictEqual({})
    expect(accessReportOf(null)).toStrictEqual({})
  })
})
