import { describe, expect, it } from 'vitest'
import { runLogLine } from '@/browser/run-log.js'
import {
  heartbeatSlot,
  isProgressLine,
  type PassProgress,
  partFailureMessage,
  partFindingLines,
  passFinishLine,
  passProgressLine,
  passStartLine,
  workersLine,
} from '@/browser/sweep/sweep-progress'

// The interval at which a working part of the sweep says how far it has got.
const HEARTBEAT_INTERVAL_MS: number = 60_000

const WIDTHS: PassProgress = {
  engine: 'chromium',
  pass: 'width-sweep',
  total: 71,
  done: 41,
  waiting: 26,
  elapsedMs: 132_000,
}

describe('the progress a running browser suite shows live', () => {
  it('passes on the result of each test, the opening of the run and the sweep progress', () => {
    expect(
      [
        'Running 55 tests using 4 workers',
        '  ✓   1 [sweep-discovery] › tests/e2e/a11y.e2e.spec.ts:63:3 › discovers every route (1.8s)',
        '  ✘  35 [sweep-chromium] › tests/e2e/a11y.e2e.spec.ts:74:5 › every control passes (5.2m)',
        passStartLine('chromium', 'resting', 509, 4),
      ].map((line: string): boolean => isProgressLine(line)),
    ).toEqual([true, true, true, true])
  })

  it('opens with the workers the run chose and why, as a line of the sweep', () => {
    const line: string = workersLine('sweep workers: 3, the fewest that this machine allows')
    expect([line, isProgressLine(line)]).toEqual([
      '[airness-sweep] sweep workers: 3, the fewest that this machine allows',
      true,
    ])
  })

  it('passes on a line a specification marked for the run log, and the same line unmarked no further', () => {
    const line: string = 'publicAccess entry "pages.read.layout.**" covers the granted layout.hero.heading'
    expect([runLogLine(line), line].map((each: string): boolean => isProgressLine(each))).toEqual([true, false])
  })

  it('keeps the servers and the tests themselves out of the live log', () => {
    expect(
      [
        '[WebServer] ⨯ upstream image response failed for http://localhost:3000/api/media/file/logo.png 500',
        '  ▲ Next.js 16.4.2',
        '[crawl] visited 5 page(s)',
        '      Error: interaction pass findings',
      ].map((line: string): boolean => isProgressLine(line)),
    ).toEqual([false, false, false, false])
  })
})

describe('the progress of a sweep pass', () => {
  it('places the pass among the engine passes and says how many items it shares out', () => {
    expect([passStartLine('chromium', 'width-sweep', 71, 4), passStartLine('webkit', 'engine', 509, 4)]).toEqual([
      '[airness-sweep] chromium width-sweep (pass 6 of 12): started, 71 items across 4 parallel parts',
      '[airness-sweep] webkit engine (pass 1 of 1): started, 509 items across 4 parallel parts',
    ])
  })

  it('counts what is done, under way and waiting, and estimates what is left at the pace so far', () => {
    expect(passProgressLine(WIDTHS)).toBe(
      '[airness-sweep] chromium width-sweep (pass 6 of 12): 41/71 done (57%), 4 in progress, 26 waiting · ' +
        '2m 12s elapsed, about 1m 36s left',
    )
  })

  it('does not guess what is left before anything is done', () => {
    expect(passProgressLine({ ...WIDTHS, done: 0, waiting: 67, elapsedMs: 41_000 })).toMatch(
      /0\/71 done \(0%\), 4 in progress, 67 waiting · 41s elapsed, estimating what is left$/u,
    )
  })

  it('reports the whole pass once it is finished', () => {
    expect(passFinishLine('chromium', 'width-sweep', 71, 220_400)).toBe(
      '[airness-sweep] chromium width-sweep (pass 6 of 12): finished 71 items in 3m 40s',
    )
  })

  it('shares one heartbeat slot per interval among the parts, whatever moment each reaches it at', () => {
    expect([
      heartbeatSlot(HEARTBEAT_INTERVAL_MS * 5),
      heartbeatSlot(HEARTBEAT_INTERVAL_MS * 6 - 1),
      heartbeatSlot(HEARTBEAT_INTERVAL_MS * 6),
    ]).toEqual([5, 5, 6])
  })
})

describe('the findings a part reports as soon as it ends', () => {
  it('heads the findings with the pass and the part, and lists each as the report words it', () => {
    expect(
      partFindingLines('chromium', 'resting', { index: 2, count: 4 }, [
        '[page-not-stable] story:pages-homepage--post-games @768x1024 (chromium, resting): the page kept changing',
      ]),
    ).toEqual([
      '[airness-sweep] chromium resting (pass 2 of 12) part 3 of 4: 1 finding',
      '[airness-sweep]   [page-not-stable] story:pages-homepage--post-games @768x1024 ' +
        '(chromium, resting): the page kept changing',
    ])
  })

  it('stays quiet for a part that found nothing', () => {
    expect(partFindingLines('webkit', 'engine', { index: 0, count: 4 }, [])).toEqual([])
  })
})

const findingNumbered = (index: number): string => `[focus-visible] /page-${String(index)} @1280x800: no visible change`

describe('the failure of a part that found something', () => {
  it('names the part and each finding once', () => {
    expect(partFailureMessage('interaction', { index: 1, count: 6 }, [findingNumbered(1), findingNumbered(2)])).toBe(
      [
        'interaction pass findings in part 2 of 6: 2 findings',
        `  ${findingNumbered(1)}`,
        `  ${findingNumbered(2)}`,
      ].join('\n'),
    )
  })

  it('lists the first thirty findings and counts the rest, however many the part found', () => {
    const findings: readonly string[] = Array.from({ length: 5000 }, (_unused: unknown, index: number): string =>
      findingNumbered(index),
    )
    const lines: readonly string[] = partFailureMessage('interaction', { index: 0, count: 1 }, findings).split('\n')
    expect([lines.length, lines[0], lines.at(-1)]).toEqual([
      32,
      'interaction pass findings in part 1 of 1: 5000 findings',
      "  and 4970 more, printed as the part ended and kept in the sweep's report.json",
    ])
  })

  it('cuts a finding to five hundred characters, so no one finding can swell the message', () => {
    const long: string = `[axe:color-contrast] /report: ${'x'.repeat(10_000)}`
    const listedLine: string = partFailureMessage('resting', { index: 0, count: 2 }, [long]).split('\n', 2)[1] ?? ''
    expect([listedLine.length, listedLine.endsWith('...')]).toEqual([502, true])
  })
})
