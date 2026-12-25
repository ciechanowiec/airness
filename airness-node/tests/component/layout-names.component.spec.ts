// The name an element is announced by, read from a real document.
import { afterEach, describe, expect, it } from 'vitest'
import { nameOf } from '@/browser/layout/layout-names.js'

const elementOf = (tag: string, attributes: Readonly<Record<string, string>>, text: string = ''): HTMLElement => {
  const element: HTMLElement = document.createElement(tag)
  for (const [name, value] of Object.entries(attributes)) {
    element.setAttribute(name, value)
  }
  element.append(text)
  document.body.append(element)
  return element
}

afterEach(() => {
  document.body.replaceChildren()
})

describe('the name of an element', () => {
  it('prefers the elements aria-labelledby names, then aria-label, then the text', () => {
    elementOf('span', { id: 'month' }, 'May')
    elementOf('span', { id: 'move' }, 'Next')
    const attributes: Readonly<Record<string, string>> = { 'aria-label': 'Forward', title: 'Later' }
    expect(nameOf(elementOf('button', { ...attributes, 'aria-labelledby': 'move month' }, '>'))).toBe('Next May')
    expect(nameOf(elementOf('button', { ...attributes, 'aria-labelledby': 'absent' }, '>'))).toBe('Forward')
    expect(nameOf(elementOf('button', { title: 'Later' }, 'Next'))).toBe('Next')
    expect(nameOf(elementOf('button', { title: 'Later' }, ' '))).toBe('Later')
  })

  it('reads the label of a field, and never the options of a select', () => {
    elementOf('label', { for: 'state' }, 'State')
    expect(nameOf(elementOf('select', { id: 'state' }))).toBe('State')
    expect(nameOf(elementOf('select', {}, 'Ready'))).toBe('')
    expect(nameOf(elementOf('input', { placeholder: 'Search' }))).toBe('Search')
  })

  it('reads the alternative text of an image', () => {
    expect(nameOf(elementOf('img', { alt: 'Parcel' }))).toBe('Parcel')
  })
})
