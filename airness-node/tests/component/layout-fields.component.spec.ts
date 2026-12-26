// What the page reads of a field and of a table's numbers, from a real document. The document lays nothing out, so
// no digit has a width here; the browser sweep of the visual pages measures those.
import { afterEach, describe, expect, it } from 'vitest'
import type { DigitCell, FieldFacts } from '@/browser/layout/layout-facts.js'
import { fieldOf } from '@/browser/layout/layout-fields.js'
import { type DigitElement, digitCellsOf } from '@/browser/layout/tables/layout-digits.js'

const rendered = (markup: string): void => {
  document.body.replaceChildren(document.createRange().createContextualFragment(markup))
}

const factsOf = (selector: string): FieldFacts | undefined => {
  const element: Element | null = document.querySelector(selector)
  return element === null ? undefined : fieldOf(element)
}

afterEach(() => {
  document.body.replaceChildren()
})

describe('what a field says it collects', () => {
  it('is read from the field, in lower case', () => {
    rendered('<input type="EMAIL" name="contact" id="mail" autocomplete=" Email " />')
    expect(factsOf('input')).toEqual({ type: 'email', name: 'contact', id: 'mail', autocomplete: 'email' })
  })

  it('is a text field where no type is stated, and off where only the form says so', () => {
    rendered(
      '<form autocomplete="off"><input name="phone" /></form><form autocomplete="on"><input id="other" /></form>',
    )
    expect(factsOf('[name="phone"]')).toEqual({ type: 'text', name: 'phone', id: '', autocomplete: 'off' })
    expect(factsOf('#other')).toEqual({ type: 'text', name: '', id: 'other', autocomplete: '' })
  })

  it.each([
    '<input type="email" disabled />',
    '<input type="email" readonly />',
    '<fieldset disabled><input type="email" /></fieldset>',
    '<div aria-disabled="true"><input type="email" /></div>',
    '<textarea class="email"></textarea>',
  ])('is nothing for %s', (markup: string) => {
    rendered(markup)
    expect(factsOf('input, textarea')).toBeUndefined()
  })
})

const cellsOf = (markup: string): readonly DigitCell[] => {
  rendered(markup)
  const elements: readonly DigitElement[] = Array.from(document.querySelectorAll('body *'))
  return digitCellsOf(elements)
}

const placed = (cells: readonly DigitCell[]): readonly string[] =>
  cells.map((cell: DigitCell): string => `${String(cell.table)}/${String(cell.column)}: ${cell.text}`)

describe('the cells of a table that hold digits', () => {
  it('are listed with their table, their column and their text, whatever elements the text is set in', () => {
    const rows: string = '<tr><th>Bolts</th><td> 111 </td></tr><tr><th>Wire</th><td><b>8</b>8.<i>50</i></td></tr>'
    expect(placed(cellsOf(`<p>12</p><table><tbody>${rows}</tbody></table>`))).toEqual(['1/2: 111', '1/2: 88.50'])
  })

  it('count a spanning cell as the columns it spans', () => {
    expect(placed(cellsOf('<table><tr><td colspan="2">Total</td><td>111</td></tr></table>'))).toEqual(['0/3: 111'])
  })

  it('belong to the nearest table', () => {
    const inner: string = '<table><tr><td>11</td></tr></table>'
    expect(placed(cellsOf(`<table id="outer"><tr><td>${inner}</td></tr></table>`))).toContain('4/1: 11')
  })

  it('leave out single digits and sentences', () => {
    const sentence: string = 'Opens on 12 March 2026 at 10:30 in the main hall'
    expect(cellsOf(`<table><tr><td>7</td><td>none</td><td>${sentence}</td></tr></table>`)).toEqual([])
  })

  it('report no width in a document that draws nothing', () => {
    expect(cellsOf('<table><tr><td>42</td></tr></table>').map((cell: DigitCell) => cell.widths)).toEqual([{}])
  })
})
