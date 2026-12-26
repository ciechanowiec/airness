// The characters set against a word, read from a real document through the inline elements around it.
import { afterEach, describe, expect, it } from 'vitest'
import { type BesideTools, flowTextOf, textBeside, tokenAround } from '@/browser/layout/tables/layout-words.js'

const TOOLS: BesideTools = { flowTextOf, textBeside }

// The component document styles no element, so those a browser sets inline say so themselves.
const INLINE_TAGS: ReadonlySet<string> = new Set<string>(['b', 'i', 'span'])

const elementOf = (tag: string, ...children: readonly (Node | string)[]): HTMLElement => {
  const element: HTMLElement = document.createElement(tag)
  element.style.setProperty('display', INLINE_TAGS.has(tag) ? 'inline' : 'block')
  element.append(...children)
  return element
}

const NAME: string = 'anna'

// The token around the name, set in an element of its own among the given neighbours in one block.
const tokenAmong = (childrenAround: (name: HTMLElement) => readonly (Node | string)[]): string => {
  const text: Text = document.createTextNode(NAME)
  document.body.append(elementOf('div', ...childrenAround(elementOf('b', text))))
  return tokenAround(text, { start: 0, end: NAME.length }, TOOLS)
}

afterEach(() => {
  document.body.replaceChildren()
})

describe('the characters set against a word', () => {
  it('ends at the spaces of its own text', () => {
    const text: Text = document.createTextNode('To (Lindqvist), today')
    document.body.append(elementOf('p', text))
    expect(tokenAround(text, { start: 4, end: 13 }, TOOLS)).toBe('(Lindqvist),')
    expect(tokenAround(text, { start: 0, end: 2 }, TOOLS)).toBe('To')
  })

  it('runs on through the inline elements beside it, up to a space', () => {
    expect(tokenAmong((name: HTMLElement) => ['to: ', name, elementOf('i', '@example'), '.com today'])).toBe(
      'anna@example.com',
    )
    expect(tokenAmong((name: HTMLElement) => ['mr_', elementOf('span', elementOf('i', 'x'), name)])).toBe('mr_xanna')
  })

  it('passes over a comment and an element that draws nothing', () => {
    const hidden: HTMLElement = elementOf('span', 'hidden')
    hidden.style.setProperty('display', 'none')
    expect(tokenAmong((name: HTMLElement) => [name, document.createComment('x'), hidden, '_1'])).toBe('anna_1')
  })

  it('ends at a line break and at a block', () => {
    expect(tokenAmong((name: HTMLElement) => [elementOf('div', '1'), name, elementOf('br'), '2'])).toBe(NAME)
  })

  it('reads a wbr as the zero-width space it stands for', () => {
    expect(tokenAmong((name: HTMLElement) => [name, elementOf('wbr'), 'lindqvist'])).toBe('anna\u{200B}lindqvist')
  })
})
