import { describe, expect, it } from 'vitest'
import { overrideStyle } from '@/browser/layout/layout-override.js'
import { pendingSourceOf, placeholderOf, type ReservingTools, reservedBoxOf } from '@/browser/layout/layout-reserved.js'
import { StandInElement } from '../../helpers/stand-in-element.js'

const TOOLS: ReservingTools = { overrideStyle, pendingSourceOf, placeholderOf }

const withAttributes = (tagName: string, attributes: Readonly<Record<string, string>>): StandInElement => {
  const element: StandInElement = new StandInElement(null, undefined, tagName)
  for (const [name, value] of Object.entries(attributes)) {
    element.setAttribute(name, value)
  }
  return element
}

const pictureOf = (image: StandInElement): StandInElement => {
  const picture: StandInElement = withAttributes('PICTURE', { id: 'harbour', class: 'framed' })
  picture.append(withAttributes('SOURCE', { srcset: '/wide.png', media: '(min-width: 500px)', width: '400' }))
  picture.append(image)
  return picture
}

describe('the box a replaced element reserves', () => {
  it('measures the placeholder with the element out of layout, and gives the element back as it was', () => {
    const element: StandInElement = new StandInElement(null)
    expect(reservedBoxOf(element, TOOLS)).toEqual({ width: 48, height: 27 })
    expect(element.written).toEqual(['before, display none'])
    expect(element.getAttribute('style')).toBeNull()
    expect(element.declarations.size).toBe(0)
  })

  it('gives back a display the element declared itself', () => {
    const element: StandInElement = new StandInElement('display: flex')
    element.style.setProperty('display', 'flex', '')
    reservedBoxOf(element, TOOLS)
    expect(element.declarations.get('display')).toEqual(['flex', ''])
  })

  it('takes the whole picture of an image out of layout, and gives it back', () => {
    const image: StandInElement = withAttributes('IMG', { src: '/b.png' })
    const picture: StandInElement = pictureOf(image)
    reservedBoxOf(image, TOOLS)
    expect(picture.written).toContain('before, display none')
    expect(picture.getAttribute('style')).toBeNull()
    expect(image.written).toEqual(['src'])
  })
})

describe('the placeholder of a replaced element', () => {
  it('waits for a source that is no address, without the sources an engine may hold already', () => {
    const image: StandInElement = withAttributes('IMG', {
      id: 'quay',
      src: '/b.png',
      srcset: '/a.png 400w',
      width: '8',
    })
    const { measured } = placeholderOf(image, TOOLS)
    expect(measured.getAttribute('src')).toBe('/b.png?airness-pending')
    expect(measured.getAttribute('loading')).toBe('lazy')
    expect(measured.getAttribute('srcset')).toBeNull()
    expect(measured.getAttribute('id')).toBeNull()
    expect(measured.getAttribute('width')).toBe('8')
  })

  it('gives no source to an element that is no image', () => {
    const { measured } = placeholderOf(withAttributes('VIDEO', { src: '/v.mp4', poster: '/b.png' }), TOOLS)
    expect(measured.getAttribute('src')).toBeNull()
    expect(measured.getAttribute('poster')).toBeNull()
  })

  it('keeps the conditions and sizes of the sources of a picture, and none of its files', () => {
    const image: StandInElement = withAttributes('IMG', { src: '/b.png' })
    const picture: StandInElement = pictureOf(image)
    const { measured, inserted, replaced } = placeholderOf(image, TOOLS)
    const [source, copy] = Array.from(inserted.children)
    expect(replaced).toBe(picture)
    expect(copy).toBe(measured)
    expect(inserted.getAttribute('class')).toBe('framed')
    expect(inserted.getAttribute('id')).toBeNull()
    expect(source?.getAttribute('srcset')).toBe('/b.png?airness-pending')
    expect(source?.getAttribute('media')).toBe('(min-width: 500px)')
    expect(source?.getAttribute('width')).toBe('400')
  })
})

const pendingFor = (currentSource: string | undefined, source: string | null = null): string =>
  pendingSourceOf({
    ...(currentSource !== undefined && { currentSrc: currentSource }),
    getAttribute: (): string | null => source,
  })

describe('the source the placeholder of an image waits for', () => {
  it.each([
    ['https://example.org/quay.png', 'https://example.org/quay.png?airness-pending'],
    ['https://example.org/quay?w=400', 'https://example.org/quay?w=400&airness-pending'],
    ['https://example.org/sprite.svg#quay', 'https://example.org/sprite.svg?airness-pending'],
    ['data:image/png;base64,AAAA', 'data:airness-pending'],
    ['blob:https://example.org/4f1c', 'blob:airness-pending'],
  ])('is another address the policy of a page that shows %s allows', (shown: string, pending: string) => {
    expect(pendingFor(shown)).toBe(pending)
  })

  it('is made from the declared source of an image that shows none yet', () => {
    expect(pendingFor('', '/quay.png')).toBe('/quay.png?airness-pending')
    expect(pendingFor(undefined, '/quay.png')).toBe('/quay.png?airness-pending')
    expect(pendingFor(undefined)).toBe('?airness-pending')
  })
})
