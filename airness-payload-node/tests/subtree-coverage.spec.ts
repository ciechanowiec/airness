import { describe, expect, it } from 'vitest'
import type { AccessReport } from '@/access-boundary.js'
import { type ConfiguredFields, configuredFieldsIn } from '@/configured-fields.js'
import { subtreeCoverage } from '@/subtree-coverage.js'
import { declaring, declaringFields, OPEN } from './helpers/access-reports.js'

// An editors' note lies in a block beside the fields the page shows, and no rule closes it.
const configured = (): ConfiguredFields =>
  configuredFieldsIn({
    collections: [
      {
        slug: 'pages',
        fields: [
          { name: 'title', type: 'text' },
          {
            name: 'layout',
            type: 'blocks',
            blocks: [
              {
                slug: 'hero',
                fields: [
                  { name: 'heading', type: 'text' },
                  { name: 'editorsNote', type: 'text' },
                  {
                    name: 'image',
                    type: 'group',
                    fields: [{ name: 'alt', type: 'text' }],
                  },
                ],
              },
              { slug: 'quote', fields: [{ name: 'text', type: 'text' }] },
            ],
          },
        ],
      },
    ],
  })

const COLLAPSED: AccessReport = {
  collections: { pages: { read: OPEN, fields: { title: { read: OPEN }, layout: OPEN } } },
}
const CLOSED_NOTE: AccessReport = {
  collections: {
    pages: {
      read: OPEN,
      fields: {
        layout: {
          read: OPEN,
          blocks: { hero: { fields: { heading: { read: OPEN }, editorsNote: {} } }, quote: {} },
        },
      },
    },
  },
}

describe('subtreeCoverage', () => {
  it('namesEveryFieldASubtreeCoversWhereThePayloadReportNamesNone', () => {
    expect(
      subtreeCoverage(
        COLLAPSED,
        declaringFields('pages', 'read', ['title', 'layout.**']),
        configured(),
        'publicAccess',
      ),
    ).toEqual([
      'publicAccess entry "pages.read.layout.**" covers the granted ' +
        'layout.{hero.{heading, editorsNote, image.alt}, quote.text}',
    ])
  })

  it('leavesOutAFieldARuleCloses', () => {
    expect(
      subtreeCoverage(CLOSED_NOTE, declaringFields('pages', 'read', ['layout.**']), configured(), 'signedInAccess'),
    ).toEqual(['signedInAccess entry "pages.read.layout.**" covers the granted layout.hero.heading'])
  })

  it('givesEachEntryALineOfItsOwn', () => {
    expect(
      subtreeCoverage(
        COLLAPSED,
        declaringFields('pages', 'read', ['layout.hero.**', 'layout.quote.**']),
        configured(),
        'publicAccess',
      ),
    ).toEqual([
      'publicAccess entry "pages.read.layout.hero.**" covers the granted layout.hero.{heading, editorsNote, image.alt}',
      'publicAccess entry "pages.read.layout.quote.**" covers the granted layout.quote.text',
    ])
  })

  it('saysNothingOfAnEntryThatNamesItsFieldsOrCoversNone', () => {
    expect(
      subtreeCoverage(COLLAPSED, declaringFields('pages', 'read', ['title', '*']), configured(), 'publicAccess'),
    ).toEqual([])
    expect(subtreeCoverage(COLLAPSED, declaring('pages', 'read'), configured(), 'publicAccess')).toEqual([])
    expect(
      subtreeCoverage(COLLAPSED, declaringFields('pages', 'read', ['footer.**']), configured(), 'publicAccess'),
    ).toEqual([])
  })

  /* eslint-disable functional/immutable-data -- the report records how often it is read, which is what the test asks */
  it('readsTheReportOnceHoweverManyEntriesItJudges', () => {
    const reads: string[] = []
    const counted: AccessReport = {
      get collections() {
        reads.push('collections')
        return COLLAPSED.collections ?? {}
      },
    }
    const lines: readonly string[] = subtreeCoverage(
      counted,
      declaringFields('pages', 'read', ['layout.**', 'layout.hero.**', 'layout.quote.**']),
      configured(),
      'publicAccess',
    )
    expect(lines).toHaveLength(3)
    expect(reads).toEqual(['collections'])
  })
  /* eslint-enable functional/immutable-data -- only that report records anything */
})
