import { describe, expect, it } from 'vitest'
import type { AccessReport } from '@/access-boundary.js'
import { type ConfiguredFields, configuredFieldsIn } from '@/configured-fields.js'
import { internalDeclarations } from '@/internal-fields.js'
import { OPEN } from './helpers/access-reports.js'

const siteWith = (fields: readonly unknown[]): ConfiguredFields =>
  configuredFieldsIn({ globals: [{ slug: 'home', fields }] })

const REPORT: AccessReport = { globals: { home: { read: OPEN, fields: OPEN } } }

const findingsOf = (
  fields: readonly unknown[],
  declared: readonly string[],
  reason: string = 'the home page shows it',
): readonly string[] =>
  internalDeclarations(REPORT, [{ entity: 'home', operation: 'read', reason, fields: declared }], siteWith(fields))

const INTERNAL_TITLE: unknown = { name: 'internalTitle', type: 'text', label: 'Title (for editors)' }

const FINDING: string =
  'publicAccess entry "home.read" opens the field "internalTitle", which the admin panel describes as "Title (for editors)"'

describe('internalDeclarations', () => {
  it.each([['internalTitle'], ['internalTitle.**'], ['*']])(
    'reports a field labelled for editors that the entry opens as %s',
    (declared: string) => {
      expect(findingsOf([INTERNAL_TITLE, { name: 'lead', type: 'text', label: 'Lead' }], [declared])).toEqual([FINDING])
    },
  )

  it.each([
    'Internal notes',
    'Shown internally',
    'Title for the editors',
    'Visible to editors',
    'Editors only',
    'Editor-only note',
    'Only editors see this',
    'INTERNAL',
    'Title - internal',
    'Name [internal]',
    'Internal title',
    'For internal use',
  ])('reads %j as a field that is not for the public', (label: string) => {
    expect(findingsOf([{ name: 'note', type: 'text', label }], ['note'])).toHaveLength(1)
  })

  it.each([
    'International phone number',
    'Internal link',
    'Internal page to open',
    'Written by the editor in chief',
    'Editorial',
    'Notes to editors',
    'Letter to the editor',
    'Internal medicine',
    'Linked internally or externally',
    'Title',
  ])('reads nothing of whom a field is for in %j', (label: string) => {
    expect(findingsOf([{ name: 'note', type: 'text', label }], ['note'])).toEqual([])
  })

  it.each([
    {
      where: 'the description of the field',
      field: { name: 'note', type: 'text', admin: { description: 'Internal.' } },
    },
    {
      where: 'one language of its label',
      field: { name: 'note', type: 'text', label: { pl: 'Notatka', en: 'Internal' } },
    },
    {
      where: 'the name of a row of an array',
      field: { name: 'note', type: 'array', labels: { singular: 'Internal note', plural: 'Notes' }, fields: [] },
    },
    {
      where: 'the label of a collapsible around it',
      field: {
        type: 'collapsible',
        label: 'For editors',
        fields: [{ type: 'row', fields: [{ name: 'note', type: 'text' }] }],
      },
    },
    {
      where: 'the description of a tab around it',
      field: {
        type: 'tabs',
        tabs: [{ label: 'Notes', description: 'For editors', fields: [{ name: 'note', type: 'text' }] }],
      },
    },
  ])('reads $where', ({ field }: { readonly field: unknown }) => {
    expect(findingsOf([field], ['note'])).toHaveLength(1)
  })

  it('leaves the fields beneath a named group to the group, which the entry opens by its own path', () => {
    const group: unknown = {
      name: 'notes',
      type: 'group',
      label: 'Internal notes',
      fields: [{ name: 'text', type: 'text', label: 'Text' }],
    }
    expect(findingsOf([group], ['notes.**'])).toEqual([expect.stringContaining('opens the field "notes"')])
  })

  it('reads no label a function makes, which only the panel can ask', () => {
    expect(findingsOf([{ name: 'note', type: 'text', label: (): string => 'Internal' }], ['note'])).toEqual([])
  })

  it.each(['internalTitle names the browser tab too', 'The field home/internalTitle is harmless.'])(
    'accepts a field the reason names, as in %j',
    (reason: string) => {
      expect(findingsOf([INTERNAL_TITLE], ['internalTitle'], reason)).toEqual([])
    },
  )

  it('is not content with the name of a field that another covered field shares, but with its path', () => {
    const fields: readonly unknown[] = [
      { name: 'title', type: 'text' },
      { name: 'seo', type: 'group', fields: [{ name: 'title', type: 'text', label: 'Title (for editors)' }] },
    ]
    expect(findingsOf(fields, ['title', 'seo.**'], 'visitors read the title of a page')).toHaveLength(1)
    expect(findingsOf(fields, ['title', 'seo.**'], 'seo.title is shown in the tab')).toEqual([])
  })

  it('is not content with the longer path of another field that ends in its name', () => {
    const fields: readonly unknown[] = [
      { name: 'title', type: 'text', label: 'Title (for editors)' },
      { name: 'seo', type: 'group', fields: [{ name: 'title', type: 'text' }] },
    ]
    expect(findingsOf(fields, ['title', 'seo.**'], 'seo.title is shown in the tab')).toHaveLength(1)
    expect(findingsOf(fields, ['title', 'seo.**'], 'title is harmless')).toEqual([])
  })

  it('is not content with a reason that holds the name within a longer word', () => {
    expect(findingsOf([INTERNAL_TITLE], ['internalTitle'], 'the internalTitles are shown')).toEqual([FINDING])
  })

  it('reports no field the running application keeps closed', () => {
    const closed: AccessReport = { globals: { home: { read: OPEN, fields: { lead: { read: OPEN } } } } }
    expect(
      internalDeclarations(
        closed,
        [{ entity: 'home', operation: 'read', reason: 'the page', fields: ['internalTitle', 'lead'] }],
        siteWith([INTERNAL_TITLE, { name: 'lead', type: 'text' }]),
      ),
    ).toEqual([])
  })
})
