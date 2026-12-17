import { describe, expect, it } from 'vitest'
import { INHERITED_ACCESS_REPORT_MARKER } from '@/payload-defaults.js'
import {
  findMissingLivePreview,
  findUploadLivePreview,
  type LivePreviewReport,
  livePreviewOf,
  parseLivePreviewReport,
} from '@/payload-live-preview.js'

const DRAFTS: { readonly drafts: true } = { drafts: true }

const pageUrl = (): string => '/preview/posts/a-post'

const printed = (report: unknown): string =>
  `plugin chatter\n${INHERITED_ACCESS_REPORT_MARKER}${JSON.stringify(report)}\n`

const findingsOf = (config: unknown): readonly string[] => findMissingLivePreview(livePreviewOf(config))

const uploadFindingsOf = (config: unknown): readonly string[] => findUploadLivePreview(livePreviewOf(config))

const UPLOAD: { readonly disableLocalStorage: true } = { disableLocalStorage: true }

describe('livePreviewOf', () => {
  it('reads Live Preview enabled on the entity itself, with a url function or a url string', () => {
    const report: LivePreviewReport = livePreviewOf({
      collections: [
        { slug: 'posts', versions: DRAFTS, admin: { livePreview: { url: pageUrl } } },
        { slug: 'pages', versions: { drafts: { autosave: true } }, admin: { livePreview: { url: '/preview/pages' } } },
      ],
      globals: [{ slug: 'home', versions: DRAFTS, admin: { livePreview: { url: '/' } } }],
    })
    expect(report.livePreview).toStrictEqual([
      { kind: 'collection', slug: 'posts', upload: false, enabled: true, hasUrl: true },
      { kind: 'collection', slug: 'pages', upload: false, enabled: true, hasUrl: true },
      { kind: 'global', slug: 'home', upload: false, enabled: true, hasUrl: true },
    ])
  })

  it('reads Live Preview the root configuration enables, for collections and for globals, with its url', () => {
    const report: LivePreviewReport = livePreviewOf({
      admin: { livePreview: { url: pageUrl, collections: ['posts'], globals: ['home'] } },
      collections: [{ slug: 'posts', versions: DRAFTS }],
      globals: [{ slug: 'home', versions: DRAFTS }],
    })
    expect(report.livePreview).toStrictEqual([
      { kind: 'collection', slug: 'posts', upload: false, enabled: true, hasUrl: true },
      { kind: 'global', slug: 'home', upload: false, enabled: true, hasUrl: true },
    ])
  })

  it('takes the url from whichever level has it, as the admin panel merges the two', () => {
    expect(
      findingsOf({
        admin: { livePreview: { url: pageUrl, collections: ['listed'] } },
        collections: [
          { slug: 'own', versions: DRAFTS, admin: { livePreview: { breakpoints: [] } } },
          { slug: 'listed', versions: DRAFTS },
        ],
        globals: [],
      }),
    ).toStrictEqual([])
    expect(
      findingsOf({
        admin: { livePreview: { collections: ['listed'] } },
        collections: [{ slug: 'listed', versions: DRAFTS, admin: { livePreview: { url: pageUrl } } }],
        globals: [],
      }),
    ).toStrictEqual([])
  })

  it('passes over an entity that keeps no drafts', () => {
    expect(
      livePreviewOf({
        collections: [
          { slug: 'plain' },
          { slug: 'versioned', versions: { maxPerDoc: 10 } },
          { slug: 'off', versions: { drafts: false } },
        ],
        globals: [{ slug: 'settings' }],
      }).livePreview,
    ).toStrictEqual([])
  })

  it('refuses a configuration it cannot read rather than reporting nothing', () => {
    expect(() => livePreviewOf({ collections: [] })).toThrow('has no collections or globals array')
    expect(() => livePreviewOf({ collections: [{ versions: DRAFTS }], globals: [] })).toThrow(
      'a collection that keeps drafts or stores uploads has no resolved slug',
    )
    expect(() => livePreviewOf({ collections: [{ upload: true }], globals: [] })).toThrow(
      'a collection that keeps drafts or stores uploads has no resolved slug',
    )
  })

  it('reports every upload collection, with drafts or without, by its type whatever it is called', () => {
    expect(
      livePreviewOf({
        collections: [
          { slug: 'files', upload: true },
          { slug: 'documents', upload: UPLOAD, versions: DRAFTS },
          { slug: 'media', upload: false },
        ],
        globals: [{ slug: 'banner', upload: true }],
      }).livePreview,
    ).toStrictEqual([
      { kind: 'collection', slug: 'files', upload: true, enabled: false, hasUrl: false },
      { kind: 'collection', slug: 'documents', upload: true, enabled: false, hasUrl: false },
    ])
  })
})

describe('findMissingLivePreview', () => {
  it('names an entity that keeps drafts with no Live Preview, by its kind and the root list that would name it', () => {
    expect(
      findingsOf({
        collections: [{ slug: 'posts', versions: DRAFTS, admin: { preview: pageUrl } }],
        globals: [{ slug: 'home', versions: DRAFTS, admin: { livePreview: false } }],
      }),
    ).toStrictEqual([
      expect.stringMatching(
        /^collection "posts" keeps drafts but has no Live Preview.*admin\.livePreview\.collections$/u,
      ),
      expect.stringMatching(/^global "home" keeps drafts but has no Live Preview.*admin\.livePreview\.globals$/u),
    ])
  })

  it('does not count an entity the root lists for the other kind', () => {
    expect(
      findingsOf({
        admin: { livePreview: { url: pageUrl, globals: ['posts'] } },
        collections: [{ slug: 'posts', versions: DRAFTS }],
        globals: [],
      }),
    ).toStrictEqual([expect.stringContaining('collection "posts" keeps drafts but has no Live Preview')])
  })

  it('names Live Preview enabled without a url, or with an empty one', () => {
    expect(
      findingsOf({
        admin: { livePreview: { collections: ['listed'] } },
        collections: [
          { slug: 'listed', versions: DRAFTS },
          { slug: 'empty', versions: DRAFTS, admin: { livePreview: { url: '' } } },
        ],
        globals: [],
      }),
    ).toStrictEqual([
      expect.stringContaining('collection "listed" enables Live Preview without a url'),
      expect.stringContaining('collection "empty" enables Live Preview without a url'),
    ])
  })
})

describe('the Live Preview of an upload collection', () => {
  it('lets an upload collection keep drafts without a Live Preview', () => {
    const config: unknown = {
      collections: [
        { slug: 'media', upload: UPLOAD, versions: DRAFTS },
        { slug: 'documents', upload: true, versions: { drafts: { autosave: true } } },
      ],
      globals: [],
    }
    expect(findingsOf(config)).toStrictEqual([])
    expect(uploadFindingsOf(config)).toStrictEqual([])
  })

  it("refuses an upload collection's own Live Preview, whether it keeps drafts or not", () => {
    const config: unknown = {
      collections: [
        { slug: 'media', upload: UPLOAD, versions: DRAFTS, admin: { livePreview: { url: pageUrl } } },
        { slug: 'files', upload: true, admin: { livePreview: { url: '/files' } } },
      ],
      globals: [],
    }
    expect(findingsOf(config)).toStrictEqual([])
    expect(uploadFindingsOf(config)).toStrictEqual([
      expect.stringMatching(/^upload collection "media" enables Live Preview, but an uploaded file has no page/u),
      expect.stringMatching(/^upload collection "files" enables Live Preview.*admin\.livePreview\.collections$/u),
    ])
  })

  it('refuses an upload collection the root Live Preview names, whether it keeps drafts or not', () => {
    const config: unknown = {
      admin: { livePreview: { url: pageUrl, collections: ['media', 'files'] } },
      collections: [
        { slug: 'media', upload: UPLOAD, versions: DRAFTS },
        { slug: 'files', upload: true },
      ],
      globals: [],
    }
    expect(findingsOf(config)).toStrictEqual([])
    expect(uploadFindingsOf(config)).toStrictEqual([
      expect.stringContaining('upload collection "media" enables Live Preview'),
      expect.stringContaining('upload collection "files" enables Live Preview'),
    ])
  })

  it('still requires a Live Preview of a collection that keeps drafts and is no upload, whatever it is called', () => {
    const config: unknown = {
      collections: [
        { slug: 'media', versions: DRAFTS },
        { slug: 'posts', upload: false, versions: DRAFTS },
      ],
      globals: [{ slug: 'banner', upload: true, versions: DRAFTS }],
    }
    expect(findingsOf(config)).toStrictEqual([
      expect.stringContaining('collection "media" keeps drafts but has no Live Preview'),
      expect.stringContaining('collection "posts" keeps drafts but has no Live Preview'),
      expect.stringContaining('global "banner" keeps drafts but has no Live Preview'),
    ])
    expect(uploadFindingsOf(config)).toStrictEqual([])
  })
})

describe('parseLivePreviewReport', () => {
  const entry: Readonly<Record<string, unknown>> = {
    kind: 'collection',
    slug: 'posts',
    upload: false,
    enabled: true,
    hasUrl: true,
  }

  it('reads the Live Preview half of the report the probe printed', () => {
    expect(parseLivePreviewReport(printed({ livePreview: [entry] }))).toStrictEqual({ livePreview: [entry] })
  })

  it('reads missing or malformed evidence as no report, so the gate fails rather than passes', () => {
    expect(parseLivePreviewReport('no report at all')).toBeUndefined()
    expect(parseLivePreviewReport(printed({}))).toBeUndefined()
    expect(parseLivePreviewReport(printed({ livePreview: [{ ...entry, kind: 'block' }] }))).toBeUndefined()
    expect(parseLivePreviewReport(printed({ livePreview: [{ ...entry, hasUrl: 'yes' }] }))).toBeUndefined()
    expect(parseLivePreviewReport(printed({ livePreview: [{ ...entry, upload: 'no' }] }))).toBeUndefined()
    const { upload: _upload, ...withoutUpload }: Readonly<Record<string, unknown>> = entry
    expect(parseLivePreviewReport(printed({ livePreview: [withoutUpload] }))).toBeUndefined()
    expect(parseLivePreviewReport(printed({ livePreview: ['posts'] }))).toBeUndefined()
  })
})
