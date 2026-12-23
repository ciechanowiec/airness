// A dark page that does not tell the browser it is dark (rule `scheme-undeclared`).
//
// The browser draws what a page does not: scrollbars, the list of a select, the calendar of a date field, the caret and
// the colours of autofill. It draws them light unless `color-scheme` says otherwise, so a dark page that does not say so
// shows a white scrollbar beside it and a white list over it. The page is judged by the colour it is drawn on, at rest
// and again in the dark scheme where its styles answer one. The rule judges the page, so nothing exempts it.
import { luminanceAt } from '#src/browser/scan/pixel-contrast'
import type { LayoutSnapshot } from './layout-snapshot.js'

/** The rule a dark page that does not declare its scheme is reported under. */
export const SCHEME_RULE: string = 'scheme-undeclared'

// Darker than a mid tone, such as a green a page is drawn on throughout, against which light controls look at home.
const DARK_LUMINANCE: number = 0.05

/**
 * Whether a page is drawn on a dark colour without declaring a dark colour scheme.
 * @param snapshot the measured page.
 * @returns one message, or nothing when the page is light, declares it, or is drawn on a picture.
 */
export const findUndeclaredScheme = (snapshot: LayoutSnapshot): readonly string[] => {
  const { ground, colorScheme }: LayoutSnapshot['design'] = snapshot.design
  return ground === undefined || luminanceAt(ground, 0) >= DARK_LUMINANCE || /\bdark\b/u.test(colorScheme)
    ? []
    : [
        `the page is drawn on rgb(${ground.slice(0, -1).join(', ')}) without color-scheme: dark, so scrollbars, lists and ` +
          'date fields stay light; set it on html',
      ]
}
