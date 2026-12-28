// A page opened again in another engine keeps what the run sets for every page and nothing that belongs to one engine.
import { describe, expect, it } from 'vitest'
import { contextOptionsOf } from '@/browser/scan/reopening-options.js'

describe('the options of a page opened again', () => {
  it('keeps what holds in every engine', () => {
    expect(contextOptionsOf({ locale: 'en-GB', timezoneId: 'UTC', reducedMotion: 'reduce' })).toEqual({
      locale: 'en-GB',
      timezoneId: 'UTC',
      reducedMotion: 'reduce',
    })
  })

  it('leaves out what belongs to one engine and what the run does not set', () => {
    expect(contextOptionsOf({ userAgent: 'Chromium', isMobile: true, locale: undefined })).toEqual({})
  })
})
