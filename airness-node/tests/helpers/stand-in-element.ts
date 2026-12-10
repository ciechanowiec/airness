// A page element as far as the layout measurement's own DOM writes see it: its declarations, its attributes,
// every attribute it was asked to write, and the box it reports. A page whose policy refuses inline style refuses
// a written style attribute, so the specs read what was written as well as what the element holds after.
import type { PageInlineStyle } from '@/browser/layout/layout-override.js'
import type { ReservableElement } from '@/browser/layout/layout-reserved.js'
import type { StickableElement } from '@/browser/layout/layout-stuck.js'

/* eslint-disable functional/immutable-data -- the stand-in element records the DOM writes the measurement makes, which is what the tests read */

/** Where the element's box starts, given the `position` its own declarations set, or undefined for its stylesheet's. */
export type BoxAt = (position: string | undefined) => { readonly left: number; readonly top: number } | undefined

export class StandInElement implements ReservableElement, StickableElement {
  private readonly boxAt: BoxAt

  readonly written: string[] = []
  readonly attributes: Map<string, string> = new Map<string, string>()
  readonly declarations: Map<string, readonly [string, string]> = new Map<string, readonly [string, string]>()
  readonly style: PageInlineStyle = {
    getPropertyValue: (property: string): string => this.declarations.get(property)?.[0] ?? '',
    getPropertyPriority: (property: string): string => this.declarations.get(property)?.[1] ?? '',
    setProperty: (property: string, value: string, priority: string): void => {
      this.declarations.set(property, [value, priority])
      this.attributes.set('style', this.attributes.get('style') ?? '')
    },
    removeProperty: (property: string): string => {
      this.declarations.delete(property)
      return ''
    },
  }

  constructor(style: string | null, boxAt: BoxAt = (): undefined => undefined) {
    this.boxAt = boxAt
    if (style !== null) {
      this.attributes.set('style', style)
    }
  }

  getAttribute(name: string): string | null {
    return this.attributes.get(name) ?? null
  }

  cloneNode(): ReservableElement {
    return new StandInElement(null)
  }

  // Removing the attribute removes its declarations, as a document does.
  removeAttribute(name: string): void {
    this.attributes.delete(name)
    if (name === 'style') {
      this.declarations.clear()
    }
  }

  setAttribute(name: string, value: string): void {
    this.written.push(name)
    this.attributes.set(name, value)
  }

  // Records whether the element was out of layout when the placeholder took its slot.
  before(): void {
    this.written.push(`before, display ${this.style.getPropertyValue('display') || 'own'}`)
  }

  remove(): void {
    this.written.push('remove')
  }

  getBoundingClientRect(): { readonly width: number; readonly height: number } {
    return { width: 48, height: 27 }
  }

  getClientRects(): ArrayLike<{ readonly left: number; readonly top: number }> {
    this.written.push('measure')
    const box: { readonly left: number; readonly top: number } | undefined = this.boxAt(
      this.declarations.get('position')?.[0],
    )
    return box === undefined ? [] : [box]
  }
}
/* eslint-enable functional/immutable-data -- the specs only read what the stand-in recorded */
