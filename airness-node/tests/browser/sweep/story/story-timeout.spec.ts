import { describe, expect, it } from 'vitest'
import { type BrowserFinding, findingAt } from '@/browser/scan/browser-findings'
import {
  failedStory,
  firstLoadNote,
  neverLoadedAgainLine,
  type OpenRequest,
  type StoryProgress,
  type StoryTimeout,
  storyTimeoutError,
  storyTimeoutOf,
  twiceUnfinishedMessage,
  type UnfinishedLoad,
  unfinishedLoadText,
  unreadStoriesProblem,
  unrepeatedMessage,
} from '@/browser/sweep/story/story-timeout'
import { EMPTY_VISIT, type Visit } from '@/browser/sweep/sweep-records'

const STORYBOOK: string = 'http://127.0.0.1:6006'

const LOAD: UnfinishedLoad = {
  awaited: 'story',
  limitMs: 30_000,
  progress: { hasPreview: true, phase: 'loading' },
  requests: [],
  moment: { intoPassMs: 252_400, partsOfPass: 8, partsOfSweep: 12 },
}

const requested = (name: string, waitedMs: number): OpenRequest => ({
  method: 'GET',
  url: `${STORYBOOK}/${name}`,
  waitedMs,
})

const withProgress = (progress: StoryProgress): string => unfinishedLoadText({ ...LOAD, progress })

const TIMEOUT: StoryTimeout = {
  place: { location: 'story:orders--default', state: 'resting', engine: 'webkit', viewport: undefined },
  details: 'The first said this',
  leave: async (): Promise<Visit> => {
    await Promise.resolve()
    return EMPTY_VISIT
  },
}

describe('what a load that did not finish says', () => {
  it('names the phase, the open requests, how far into the pass it started and the parts running', () => {
    expect(unfinishedLoadText({ ...LOAD, requests: [requested('orders', 29_840)] })).toBe(
      'The story did not reach its last phase within 30s of the page loading. ' +
        'The story was in the Storybook phase "loading". ' +
        '1 request was open: GET http://127.0.0.1:6006/orders for 29.8s. ' +
        'The load started 4m 12s into the pass, with 8 parts of the pass running and 12 across the sweep',
    )
  })

  it('tells a page that never loaded from a story that never finished', () => {
    expect(unfinishedLoadText({ ...LOAD, awaited: 'page' })).toMatch(/^The page did not finish loading within 30s\. /u)
  })

  it('says when the preview had not started, when it had chosen no story, and when the page did not answer', () => {
    expect([
      withProgress({ hasPreview: false, phase: undefined }),
      withProgress({ hasPreview: true, phase: undefined }),
      withProgress(undefined),
    ]).toEqual([
      expect.stringContaining('. The Storybook preview had not started. '),
      expect.stringContaining('. The Storybook preview had started and had not begun to render the story. '),
      expect.stringContaining('. The page was too busy to say which Storybook phase the story was in. '),
    ])
  })

  it('names the three requests that waited longest, the longest first, and counts them all', () => {
    const requests: readonly OpenRequest[] = [
      requested('second', 20_000),
      requested('fifth', 100),
      requested('first', 29_000),
      requested('fourth', 5000),
      requested('third', 10_000),
    ]
    expect(unfinishedLoadText({ ...LOAD, requests })).toContain(
      `. 5 requests were open, the longest: GET ${STORYBOOK}/first for 29.0s, GET ${STORYBOOK}/second for 20.0s, ` +
        `GET ${STORYBOOK}/third for 10.0s. `,
    )
  })

  it('does not call the requests it names in full the longest', () => {
    const requests: readonly OpenRequest[] = [requested('one', 2000), requested('two', 1000)]
    expect(unfinishedLoadText({ ...LOAD, requests })).toContain('. 2 requests were open: GET ')
  })

  it('says that no request was open', () => {
    expect(unfinishedLoadText(LOAD)).toContain('. No request was open. ')
  })

  it('cuts an address too long to read', () => {
    const text: string = unfinishedLoadText({ ...LOAD, requests: [requested('a'.repeat(400), 1000)] })
    expect(text).toContain('a... for 1.0s')
    expect(text.length).toBeLessThan(500)
  })

  it('counts a part that ran alone as one', () => {
    expect(unfinishedLoadText({ ...LOAD, moment: { intoPassMs: 900, partsOfPass: 1, partsOfSweep: 1 } })).toContain(
      'The load started 0s into the pass, with 1 part of the pass running and 1 across the sweep',
    )
  })
})

describe('what a story that did not finish is reported as', () => {
  it('fails with the details of both loads when neither finished', () => {
    expect(twiceUnfinishedMessage('The first said this', 'The second said that')).toBe(
      'the story did not finish rendering in either of two loads. First load: The first said this. ' +
        'Second load, with nothing else of the sweep running: The second said that',
    )
  })

  it('fails with its one load and the reason there was no other past the limit', () => {
    expect(unrepeatedMessage('The first said this', 3)).toBe(
      'the story did not finish rendering. The first said this. It was not loaded again, because 3 other items of ' +
        'this pass were already set aside for a second load, the most a pass allows',
    )
  })

  it('keeps the first load in a note once the item was visited again', () => {
    expect(firstLoadNote('story:orders--default @768x1024', 'The first said this')).toBe(
      'story:orders--default @768x1024: the story did not finish rendering on its first load, so it was loaded again ' +
        'with nothing else of the sweep running. First load: The first said this',
    )
  })

  it('is named by the summary when its pass ended before its second load', () => {
    expect(neverLoadedAgainLine('webkit engine', 'story:orders--default @768x1024', 'The first said this')).toBe(
      'webkit engine: story:orders--default @768x1024 was set aside and never loaded again, because the pass did not ' +
        'finish. First load: The first said this',
    )
  })

  it('counts the stories discovery left unread once too many did not finish', () => {
    expect(unreadStoriesProblem(8, 400)).toBe(
      'discovery left 392 of 400 stories unread and unswept, because too many of those before them did not finish ' +
        'rendering, as its findings say',
    )
  })

  it('fails with what the browser reported beside it, since that often names the cause', () => {
    const thrown: BrowserFinding = findingAt(TIMEOUT.place, 'page-error', 'uncaught TypeError: orders is undefined')
    const failed: Visit = failedStory(TIMEOUT, 'the story did not finish rendering', {
      ...EMPTY_VISIT,
      findings: [thrown],
      notes: ['the story was loaded twice'],
    })
    expect(failed).toEqual({
      ...EMPTY_VISIT,
      findings: [findingAt(TIMEOUT.place, 'page-error', 'the story did not finish rendering'), thrown],
      notes: ['the story was loaded twice'],
    })
  })
})

describe('the error that ends the visit of a story that did not finish', () => {
  it('carries the story to the pass', () => {
    const error: Error = storyTimeoutError(TIMEOUT)
    expect(error.message).toBe('story:orders--default: the story did not finish rendering')
    expect(storyTimeoutOf(error)).toBe(TIMEOUT)
  })

  it('is told from every other failure of a visit', () => {
    expect([
      storyTimeoutOf(new Error('Target page has been closed')),
      storyTimeoutOf(new Error('wrapped', { cause: new Error('Timeout 30000ms exceeded') })),
      storyTimeoutOf('Target page has been closed'),
    ]).toEqual([undefined, undefined, undefined])
  })
})
