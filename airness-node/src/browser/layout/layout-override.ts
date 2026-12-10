// A declaration the measurement sets on a page element for one reading, and gives back after it.
//
// The function is handed to the page with the rest of the layout tools, by its source, so it reads nothing
// outside its own parameters.
//
// The declaration is set, and the element restored, through the CSS object model, which a content security policy
// refusing inline style does not govern. A style attribute written instead is refused: it was reported as the
// page's own violation, and a refused restore left the element changed, so the page moved under the scan. The
// element is read and restored in the same task, so nothing is painted in between.

/** An element's own declarations, read and written through the CSS object model. */
export interface PageInlineStyle {
  readonly getPropertyValue: (property: string) => string
  readonly getPropertyPriority: (property: string) => string
  readonly setProperty: (property: string, value: string, priority: string) => void
  readonly removeProperty: (property: string) => string
}

/** What an element offers a declaration set for one reading. */
export interface OverridableElement {
  readonly style: PageInlineStyle
  readonly getAttribute: (name: string) => string | null
  readonly removeAttribute: (name: string) => void
}

/**
 * Set one declaration on the element, above every other, until the returned function gives back what it had.
 * @param element the element.
 * @param property the property to set.
 * @param value the value it takes meanwhile.
 * @returns the function that restores the element: without a style attribute where it had none, otherwise with
 * the property removed or set back to its own value and priority.
 */
export const overrideStyle = (element: OverridableElement, property: string, value: string): (() => void) => {
  const hasOwnStyle: boolean = element.getAttribute('style') !== null
  const own: string = element.style.getPropertyValue(property)
  const priority: string = element.style.getPropertyPriority(property)
  element.style.setProperty(property, value, 'important')
  return (): void => {
    if (!hasOwnStyle) {
      element.removeAttribute('style')
    } else if (own === '') {
      element.style.removeProperty(property)
    } else {
      element.style.setProperty(property, own, priority)
    }
  }
}
