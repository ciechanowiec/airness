// A page that hides whatever runs past its side (rule `overflow-concealed`).
//
// A browser hands the overflow of `<html>`, or of `<body>` where `<html>` sets none, to the viewport, which still
// knows how wide the document is. Where both hide or clip it, `<html>` speaks for the viewport and `<body>` cuts the
// content off itself: the document then measures exactly as wide as the window, whatever sticks out of it. A reader
// never reaches what was cut, and the `overflow` rule, which compares those two widths, sees nothing wrong. Setting
// the overflow on one of the two changes nothing a reader sees, a full-height application shell included, and keeps
// the measurement true. The rule judges the page rather than an element, so nothing exempts it.
import type { LayoutSnapshot } from './layout-snapshot.js'

/** The rule a page that conceals its sideways overflow is reported under. */
export const CONCEALED_OVERFLOW_RULE: string = 'overflow-concealed'

const CONCEALING: ReadonlySet<string> = new Set<string>(['hidden', 'clip'])

/**
 * Whether both the root and the body of a page hide what runs past its side.
 * @param snapshot the measured page.
 * @returns one message, or nothing when one of the two leaves it be.
 */
export const findConcealedOverflow = (snapshot: LayoutSnapshot): readonly string[] => {
  const body: string = snapshot.nodes[0]?.overflowX ?? ''
  return CONCEALING.has(snapshot.rootOverflowX) && CONCEALING.has(body)
    ? [
        `html sets overflow-x: ${snapshot.rootOverflowX} and body overflow-x: ${body}, which cuts off what runs past ` +
          'the side and hides it from every check; set it on one of them at most, and narrow what is too wide',
      ]
    : []
}
