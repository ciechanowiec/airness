import { describe, expect, it } from 'vitest'
import { SHORT_VIEWPORTS } from '@/browser/scan/browser-viewports'
import { type ShortPlace, shortPlaceUnits, shortViewportPlan } from '@/browser/sweep/interaction/short-viewport-plan'
import type { SweepLocation } from '@/browser/sweep/sweep-shared'

const locationOf = (location: string, controls: number): SweepLocation => ({
  location,
  url: `http://127.0.0.1${location}`,
  isStory: false,
  edges: [],
  hasDarkMedia: false,
  controls,
})

describe('the short viewports', () => {
  it('are what 200% zoom leaves of a 1920x960 and a 1280x720 window', () => {
    expect(SHORT_VIEWPORTS).toEqual([
      { width: 960, height: 480 },
      { width: 640, height: 360 },
    ])
  })
})

describe('the short-viewport plan', () => {
  it('visits every location at both short viewports, crossing it by wheel at the first alone', () => {
    expect(
      shortViewportPlan([locationOf('/', 3), locationOf('/about', 0)]).map((place: ShortPlace): string =>
        [place.location.location, String(place.viewport.height), String(place.isCrossed)].join(' '),
      ),
    ).toEqual(['/ 480 true', '/ 360 false', '/about 480 true', '/about 360 false'])
  })

  it('costs a visit its loads and a unit per control, and a crossing six more', () => {
    const [crossed, uncrossed] = shortViewportPlan([locationOf('/', 3)])
    expect([
      crossed === undefined ? 0 : shortPlaceUnits(crossed),
      uncrossed === undefined ? 0 : shortPlaceUnits(uncrossed),
    ]).toEqual([11, 5])
  })
})
