import { EventEmitter } from 'node:events'
import type { Frame, Page } from '@playwright/test'
import { describe, expect, it } from 'vitest'
import type { BrowserFinding } from '@/browser/scan/browser-findings'
import { settledUnrequested, type WatchedRead } from '@/browser/sweep/interaction/sweep-unrequested'

const ORIGIN: string = 'http://127.0.0.1:3000'
const LOADED: string = `${ORIGIN}/offers`
const MOVED: string = `${ORIGIN}/elsewhere`

/** A page that stands at one address until it moves itself to another. */
interface MovingPage {
  readonly page: Page
  readonly move: () => void
}

const movingPage = (): MovingPage => {
  const addresses: string[] = [LOADED]
  // eslint-disable-next-line unicorn/prefer-event-target -- a Playwright page emits the frame itself, not an Event
  const events: EventEmitter = new EventEmitter()
  const url = (): string => addresses.at(-1) ?? LOADED
  const frame: Frame = { url } as unknown as Frame
  const page: Page = {
    url,
    mainFrame: (): Frame => frame,
    on: events.on.bind(events),
    off: events.off.bind(events),
    evaluate: async (): Promise<boolean> => {
      await Promise.resolve()
      return true
    },
    context: (): unknown => ({
      browser: (): unknown => ({ browserType: (): unknown => ({ name: (): string => 'chromium' }) }),
    }),
  } as unknown as Page
  return {
    page,
    move: (): void => {
      // eslint-disable-next-line functional/immutable-data -- the page stands at a new address from here on
      addresses.push(MOVED)
      events.emit('framenavigated', frame)
    },
  }
}

interface Crawl {
  readonly findings: readonly BrowserFinding[]
}

const crawled = async (page: Page, read: () => Promise<string>): Promise<WatchedRead<Crawl, string>> =>
  await settledUnrequested<Crawl, string>(page, { findings: [] }, { route: '/offers', loaded: LOADED }, read)

describe('settledUnrequested', (): void => {
  it('reports a page that moves while it is read, once it has settled', async (): Promise<void> => {
    const { page, move }: MovingPage = movingPage()
    const { state, facts, url }: WatchedRead<Crawl, string> = await crawled(page, async (): Promise<string> => {
      await Promise.resolve()
      move()
      return 'read'
    })
    expect(state.findings.map((finding: BrowserFinding): string => finding.rule)).toEqual(['unrequested-change'])
    expect(facts).toBe('read')
    expect(url).toBe(MOVED)
  })

  it('records a page that moves after the watch where it was loaded, for the resting pass to visit', async (): Promise<void> => {
    const { page, move }: MovingPage = movingPage()
    const { state, url }: WatchedRead<Crawl, string> = await crawled(page, async (): Promise<string> => {
      await Promise.resolve()
      return 'read'
    })
    move()
    expect(state.findings).toEqual([])
    expect(url).toBe(LOADED)
  })
})
