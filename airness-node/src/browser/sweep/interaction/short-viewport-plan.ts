// What the short-viewport pass visits, and what each visit costs. The pass samples as the scrolling pass does - one
// route per template and one story per component - since a template's layout and scripts decide how it holds up in a
// short window, and visits each at both short viewports: the reflow rules and both keyboard walks at each, and the
// wheel crossing at the first alone, where most of the pass's time goes.
import type { Viewport } from '#src/browser/scan/browser-findings'
import { SHORT_VIEWPORTS } from '#src/browser/scan/browser-viewports'
import type { PlaceItem, SweepLocation } from '#src/browser/sweep/sweep-shared'

/** A short viewport a location is visited at, and whether the visit also crosses the page by wheel. */
export interface ShortPlace extends PlaceItem {
  readonly isCrossed: boolean
}

const [CROSSED, UNCROSSED]: readonly [Viewport, Viewport] = SHORT_VIEWPORTS

// A visit loads the page twice, still and with motion, for one unit each; one that crosses the page loads it a third
// time and waits for the document to rest after every gesture, which costs about as much as six loads.
const LOAD_UNITS: number = 2
const CROSSING_UNITS: number = 6

/**
 * Plan the short-viewport pass over the sampled locations.
 * @param locations one route per template and one story per component.
 * @returns each location at each short viewport, in the order every part shares.
 */
export const shortViewportPlan = (locations: readonly SweepLocation[]): readonly ShortPlace[] =>
  locations.flatMap((location: SweepLocation): readonly ShortPlace[] => [
    { location, viewport: CROSSED, isCrossed: true },
    { location, viewport: UNCROSSED, isCrossed: false },
  ])

/**
 * The units of work a place carries: its loads, its crossing, and a unit for each control the keyboard walks reach.
 * @param place the place.
 * @returns its units.
 */
export const shortPlaceUnits = (place: ShortPlace): number =>
  LOAD_UNITS + (place.isCrossed ? CROSSING_UNITS : 0) + place.location.controls
