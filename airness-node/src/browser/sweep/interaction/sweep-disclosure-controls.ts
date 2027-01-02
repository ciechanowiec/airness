// Which controls of a page disclose something, and which of them the sweep may open.
import type { DomDocument, DomElement } from '#src/browser/sweep/sweep-shared'

declare const document: DomDocument

/**
 * Every control that discloses something, closed. A control that opens a dialog through an HTML invoker
 * command declares it as plainly as `aria-haspopup` does; a button that calls `showModal()` from a handler
 * declares nothing, and no control is activated on a guess.
 */
export const DISCLOSURES: string =
  '[aria-expanded="false"], [aria-haspopup]:not([aria-haspopup="false"]), details:not([open]) > summary, ' +
  '[commandfor][command="show-modal"]'

/**
 * Mark the disclosures it is safe to open: visible, outside forms unless declared `type="button"`, and never a
 * link that navigates. Shared with the reduced-motion check, which opens the first of them.
 * @param selectorAndAttribute the disclosures' selector, and the attribute each is marked with by its index.
 * @returns how many were marked.
 */
export const markDisclosuresInPage = (selectorAndAttribute: readonly [string, string]): number => {
  const [selector, attribute]: readonly [string, string] = selectorAndAttribute
  const isAvailable = (element: DomElement): boolean =>
    element.checkVisibility() &&
    element.closest('[inert]') === null &&
    element.getAttribute('disabled') === null &&
    element.getAttribute('aria-disabled') !== 'true'
  const safe: readonly DomElement[] = Array.from(document.querySelectorAll(selector)).filter(
    (element: DomElement): boolean => {
      const tag: string = element.tagName.toLowerCase()
      const href: string | null = element.getAttribute('href')
      const isNavigating: boolean = tag === 'a' && href !== null && !href.startsWith('#')
      const isSubmitting: boolean =
        element.closest('form') !== null && !(tag === 'button' && element.getAttribute('type') === 'button')
      return isAvailable(element) && !isNavigating && !isSubmitting
    },
  )
  for (const [index, element] of safe.entries()) {
    element.setAttribute(attribute, String(index))
  }
  return safe.length
}
