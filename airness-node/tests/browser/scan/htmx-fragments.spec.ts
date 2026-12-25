// The htmx fragments a page names: which addresses are requested, and what their answers prove.
import { describe, expect, it } from 'vitest'
import {
  type FragmentAnswer,
  fragmentUrls,
  isFragmentDocument,
  judgeFragments,
  observedFragments,
  type PageRequest,
} from '@/browser/scan/htmx-fragments.js'

const ORIGIN: string = 'https://localhost:8443'

describe('fragmentUrls', () => {
  it('resolves each value against the page, keeps the query, and drops blanks and duplicates', () => {
    expect(fragmentUrls(['rows?page=2', '/board/row', '', '  ', '/board/row'], `${ORIGIN}/board/`, ORIGIN)).toEqual([
      `${ORIGIN}/board/rows?page=2`,
      `${ORIGIN}/board/row`,
    ])
  })

  it('requests nothing on another origin, and nothing it cannot parse', () => {
    expect(fragmentUrls(['https://example.com/row', 'https://[::1'], `${ORIGIN}/`, ORIGIN)).toEqual([])
  })
})

const answer = (url: string, status: number, contentType?: string): FragmentAnswer => ({
  url: `${ORIGIN}${url}`,
  status,
  contentType,
})

describe('judgeFragments', () => {
  it('credits the path of each fragment that rendered HTML', () => {
    expect(
      judgeFragments([
        answer('/board/row?page=1', 200, 'text/html;charset=UTF-8'),
        answer('/board/row?page=2', 200, 'text/html'),
      ]),
    ).toEqual({ credited: ['/board/row'], problems: [] })
  })

  it('credits nothing for a redirect, a refusal or an answer that is not HTML, and reports none of them', () => {
    expect(
      judgeFragments([
        answer('/account/row', 302, 'text/html'),
        answer('/search', 400, 'text/html'),
        answer('/status', 200, 'application/json'),
        answer('/empty', 204),
      ]),
    ).toEqual({ credited: [], problems: [] })
  })

  it('reports a server error and a fragment that did not answer', () => {
    expect(judgeFragments([answer('/board/row', 500, 'text/html'), answer('/board/cell', 0)]).problems).toEqual([
      `htmx fragment ${ORIGIN}/board/row answered 500`,
      `htmx fragment ${ORIGIN}/board/cell did not answer`,
    ])
  })

  it('reports a fragment that fails again and again once', () => {
    const failed: FragmentAnswer = answer('/board/row', 500, 'text/html')
    expect(judgeFragments([failed, failed]).problems).toEqual([`htmx fragment ${ORIGIN}/board/row answered 500`])
  })
})

// A request htmx made for a part of the page, answered with HTML.
const requested = (path: string, fields: Partial<PageRequest> = {}): PageRequest => ({
  url: `${ORIGIN}${path}`,
  method: 'GET',
  headers: { 'hx-request': 'true' },
  isRedirected: false,
  status: 200,
  contentType: 'text/html',
  ...fields,
})

describe('observedFragments', () => {
  it('reads the answer of each distinct part htmx requested on the origin', () => {
    expect(
      observedFragments(
        [
          requested('/notes?page=1'),
          requested('/notes?page=1', { status: 500 }),
          requested('/guarded', { status: 302 }),
          requested('/broken', { status: 500 }),
        ],
        ORIGIN,
      ),
    ).toEqual([
      answer('/notes?page=1', 200, 'text/html'),
      answer('/guarded', 302, 'text/html'),
      answer('/broken', 500, 'text/html'),
    ])
  })

  it.each([
    ['one htmx did not make', { headers: {} }],
    ['one that says it is no htmx request', { headers: { 'hx-request': 'false' } }],
    ['a boosted link, which asks for a page', { headers: { 'hx-request': 'true', 'hx-boosted': 'true' } }],
    ['a page restored from the history', { headers: { 'hx-request': 'true', 'hx-history-restore-request': 'true' } }],
    ['one that writes', { method: 'POST' }],
    ['what a redirect led to', { isRedirected: true }],
    ['one a navigation aborted', { status: undefined }],
    ['one of another origin', { url: 'https://example.com/notes' }],
    ['one of no address', { url: 'about:' }],
  ])('passes over %s', (_what: string, fields: Partial<PageRequest>) => {
    expect(observedFragments([requested('/notes', fields)], ORIGIN)).toEqual([])
  })
})

describe('isFragmentDocument', () => {
  it('tells a fragment from a page by the html element only a page writes', () => {
    expect(isFragmentDocument('text/html;charset=UTF-8', '<section id="notes"><h2>Notes</h2></section>')).toBe(true)
    expect(isFragmentDocument('text/html', '<!DOCTYPE html>\n<HTML lang="en"><head></head></HTML>')).toBe(false)
    expect(isFragmentDocument('text/html', '<html><body></body></html>')).toBe(false)
  })

  it('judges no answer that is not HTML a fragment', () => {
    expect(isFragmentDocument('application/json', '{"rows":[]}')).toBe(false)
    expect(isFragmentDocument(undefined, '<p>row</p>')).toBe(false)
  })
})
