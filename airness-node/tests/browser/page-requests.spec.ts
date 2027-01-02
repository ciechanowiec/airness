// A page with more requests than Playwright keeps of it, as the events of the page and its `requests()` tell of them.
import { setImmediate } from 'node:timers/promises'
import type { Frame, Request } from '@playwright/test'
import { describe, expect, it } from 'vitest'
import {
  collectRequests,
  type RequestingPage,
  requestsBesideDocument,
  requestsSinceNavigation,
} from '@/browser/page-requests.js'

const RETAINED: number = 100
const LOADED: number = 250

/** A page that reports its requests as Playwright does, and keeps the latest hundred. */
interface StandInPage {
  readonly page: RequestingPage
  readonly navigate: (url: string) => void
  readonly load: (url: string) => void
}

/* eslint-disable functional/immutable-data -- the stand-in keeps the requests and the listeners a browser would, and answers only what the collector asks */
const standInPage = (): StandInPage => {
  const main: Frame = {} as Frame
  const made: Request[] = []
  const listeners: ((request: Request) => void)[] = []
  const make = (url: string, isNavigation: boolean): void => {
    const request: Request = {
      url: (): string => url,
      isNavigationRequest: (): boolean => isNavigation,
      frame: (): Frame => main,
    } as Request
    made.push(request)
    for (const listener of listeners) {
      listener(request)
    }
  }
  return {
    page: {
      mainFrame: (): Frame => main,
      on: (_event: string, listener: (request: Request) => void): void => {
        listeners.push(listener)
      },
      requests: async (): Promise<Request[]> => {
        await setImmediate()
        return made.slice(-RETAINED)
      },
    } as unknown as RequestingPage,
    navigate: (url: string): void => {
      make(url, true)
    },
    load: (url: string): void => {
      make(url, false)
    },
  }
}
/* eslint-enable functional/immutable-data -- the specs read the stand-in through the collector alone */

const urlsOf = (requests: readonly Request[]): readonly string[] =>
  requests.map((request: Request): string => request.url())

const SCRIPTS: readonly string[] = Array.from(
  { length: LOADED },
  (_: unknown, index: number): string => `/${String(index)}.js`,
)

describe('the requests of a page', () => {
  it('are all there when the page makes more than Playwright keeps', async () => {
    const { page, navigate, load }: StandInPage = standInPage()
    collectRequests(page)
    navigate('/orders')
    for (const script of SCRIPTS) {
      load(script)
    }
    expect(urlsOf(await requestsSinceNavigation(page))).toEqual(['/orders', ...SCRIPTS])
    expect(urlsOf(await requestsBesideDocument(page))).toEqual(SCRIPTS)
  })

  it('begin anew with each navigation', async () => {
    const { page, navigate, load }: StandInPage = standInPage()
    collectRequests(page)
    navigate('/orders')
    load('/orders.js')
    navigate('/terms')
    load('/terms.js')
    expect(urlsOf(await requestsSinceNavigation(page))).toEqual(['/terms', '/terms.js'])
  })

  it('open with what Playwright holds where nobody collected them from the start, and are collected from then on', async () => {
    const { page, navigate, load }: StandInPage = standInPage()
    navigate('/first')
    navigate('/orders')
    load('/orders.js')
    expect(urlsOf(await requestsSinceNavigation(page))).toEqual(['/orders', '/orders.js'])
    for (const script of SCRIPTS) {
      load(script)
    }
    collectRequests(page)
    expect(urlsOf(await requestsSinceNavigation(page))).toEqual(['/orders', '/orders.js', ...SCRIPTS])
  })
})
