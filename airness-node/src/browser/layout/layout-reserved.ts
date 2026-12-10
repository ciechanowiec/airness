// What a replaced element reserves before its source arrives, measured in the page.
//
// The function is handed to the page with the rest of the layout tools, by its source, so it reads nothing
// outside its own parameters and the tools it is handed.
import type { OverridableElement, overrideStyle } from './layout-override.js'

/** What a measured element offers the measurement. */
export interface ReservableElement extends OverridableElement {
  readonly cloneNode: (isDeep: boolean) => ReservableElement
  readonly setAttribute: (name: string, value: string) => void
  readonly before: (node: ReservableElement) => void
  readonly remove: () => void
  readonly getBoundingClientRect: () => { readonly width: number; readonly height: number }
}

/** The tools the measurement uses. */
export interface ReservingTools {
  readonly overrideStyle: typeof overrideStyle
}

// The space a replaced element reserves before its source arrives is the box the same element takes
// with no source at all. A shallow copy with every source removed takes the element's own slot while the
// element is out of layout, and is read and removed again in the same task, so nothing is painted. Laid
// out beside the element instead, a flex or grid row would share its space between the two. Both are hidden
// through the CSS object model, for the reason `layout-override.ts` records.
/**
 * The box the element takes with no source at all.
 * @param element the replaced element.
 * @param tools the step that hides the element for the reading.
 * @returns the reserved box.
 */
export const reservedBoxOf = (
  element: ReservableElement,
  tools: ReservingTools,
): { readonly width: number; readonly height: number } => {
  const placeholder: ReservableElement = element.cloneNode(false)
  for (const source of ['src', 'srcset', 'poster', 'srcdoc', 'data']) {
    placeholder.removeAttribute(source)
  }
  placeholder.removeAttribute('id')
  placeholder.setAttribute('alt', '')
  placeholder.setAttribute('aria-hidden', 'true')
  placeholder.style.setProperty('visibility', 'hidden', 'important')
  const restore: () => void = tools.overrideStyle(element, 'display', 'none')
  element.before(placeholder)
  const measured: { readonly width: number; readonly height: number } = placeholder.getBoundingClientRect()
  placeholder.remove()
  restore()
  return measured
}
