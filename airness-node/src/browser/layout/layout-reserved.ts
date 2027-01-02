// What a replaced element reserves before its source arrives, measured in the page.
//
// The function is handed to the page with the rest of the layout tools, by its source, so it reads nothing
// outside its own parameters and the tools it is handed.
import type { OverridableElement, overrideStyle } from './layout-override.js'

/** What a measured element offers the measurement. */
export interface ReservableElement extends OverridableElement {
  readonly tagName: string
  readonly currentSrc?: string
  readonly parentElement: ReservableElement | null
  readonly children: ArrayLike<ReservableElement>
  readonly append: (node: ReservableElement) => void
  readonly cloneNode: (isDeep: boolean) => ReservableElement
  readonly setAttribute: (name: string, value: string) => void
  readonly before: (node: ReservableElement) => void
  readonly remove: () => void
  readonly getBoundingClientRect: () => { readonly width: number; readonly height: number }
}

/** The elements that stand for a replaced element while the box it reserves is read. */
interface Placeholder {
  /** The copy whose box is read. */
  readonly measured: ReservableElement
  /** What takes the slot in the page: the copy, or the copy of the picture that holds it. */
  readonly inserted: ReservableElement
  /** What leaves the layout meanwhile: the element, or its picture. */
  readonly replaced: ReservableElement
}

/** The tools the measurement uses. */
export interface ReservingTools {
  readonly overrideStyle: typeof overrideStyle
  readonly pendingSourceOf: typeof pendingSourceOf
  readonly placeholderOf: typeof placeholderOf
}

// An image still to be loaded and an image with no source at all are laid out differently: only the first reserves the
// size its `width` and `height` name where its style leaves both lengths to the image, and Firefox draws the second as
// empty text. So the copy of an image has a source, which loads lazily and is gone before the page could ask for it.
// A copy that kept the image's own source, or a `<source>` of its picture, would show the picture at once wherever the
// engine still holds it, and a page whose requests are intercepted holds none, so the same page would be judged
// differently with the interception and without.
/**
 * The address the copy of an image waits for: the one the image shows, with a query no engine holds a picture under.
 * WebKit holds even a picture it is never to ask for to the page's content security policy, which allows this one.
 * @param element the image.
 * @returns the address.
 */
export const pendingSourceOf = (element: Pick<ReservableElement, 'currentSrc' | 'getAttribute'>): string => {
  const mark: string = 'airness-pending'
  // An image that chose no file yet has an empty one, which the declared source stands in for.
  const shown: string = [element.currentSrc, element.getAttribute('src')].find(Boolean) ?? ''
  // A picture written into the page has no query, and its policy allows another of its scheme.
  const scheme: string | undefined = /^(?:data|blob):/iu.exec(shown)?.[0]
  const [address = '']: readonly string[] = shown.split('#', 1)
  const separator: string = address.includes('?') ? '&' : '?'
  return scheme === undefined ? `${address}${separator}${mark}` : `${scheme}${mark}`
}

/**
 * A shallow copy of a replaced element that waits for its source, in a copy of its picture where it has one.
 * @param element the replaced element.
 * @param tools the step that names what the copy waits for.
 * @returns the copy, what takes its slot, and what it stands for.
 */
export const placeholderOf = (
  element: ReservableElement,
  tools: Pick<ReservingTools, 'pendingSourceOf'>,
): Placeholder => {
  const pending: string = tools.pendingSourceOf(element)
  const measured: ReservableElement = element.cloneNode(false)
  for (const source of ['src', 'srcset', 'poster', 'srcdoc', 'data']) {
    measured.removeAttribute(source)
  }
  measured.removeAttribute('id')
  measured.setAttribute('alt', '')
  measured.setAttribute('aria-hidden', 'true')
  measured.style.setProperty('visibility', 'hidden', 'important')
  if (element.tagName.toLowerCase() === 'img') {
    measured.setAttribute('loading', 'lazy')
    measured.setAttribute('src', pending)
  }
  const picture: ReservableElement | null = element.parentElement
  if (picture?.tagName.toLowerCase() !== 'picture') {
    return { measured, inserted: measured, replaced: element }
  }
  const inserted: ReservableElement = picture.cloneNode(false)
  inserted.removeAttribute('id')
  for (const child of Array.from(picture.children)) {
    const copy: ReservableElement = child === element ? measured : child.cloneNode(false)
    if (child !== element) {
      copy.setAttribute('srcset', pending)
    }
    inserted.append(copy)
  }
  return { measured, inserted, replaced: picture }
}

// The space a replaced element reserves before its source arrives is the box a copy of it takes while it waits for
// one. The copy takes the element's own slot while the element is out of layout, and is read and removed again in the
// same task, so nothing is painted. Laid out beside the element instead, a flex or grid row would share its space
// between the two. Both are hidden through the CSS object model, for the reason `layout-override.ts` records.
/**
 * The box the element takes before its source arrives.
 * @param element the replaced element.
 * @param tools the steps that copy the element and hide it for the reading.
 * @returns the reserved box.
 */
export const reservedBoxOf = (
  element: ReservableElement,
  tools: ReservingTools,
): { readonly width: number; readonly height: number } => {
  const { measured, inserted, replaced }: Placeholder = tools.placeholderOf(element, tools)
  const restore: () => void = tools.overrideStyle(replaced, 'display', 'none')
  replaced.before(inserted)
  const box: { readonly width: number; readonly height: number } = measured.getBoundingClientRect()
  inserted.remove()
  // Without its source the copy has nothing left to ask for once the page's own task ends.
  measured.removeAttribute('src')
  restore()
  return box
}
