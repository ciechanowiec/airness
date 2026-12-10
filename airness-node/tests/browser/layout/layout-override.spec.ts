import { describe, expect, it } from 'vitest'
import { overrideStyle } from '@/browser/layout/layout-override.js'
import { StandInElement } from '../../helpers/stand-in-element.js'

describe('a declaration set for one reading', () => {
  it('holds above every other until it is given back', () => {
    const element: StandInElement = new StandInElement(null)
    const restore: () => void = overrideStyle(element, 'position', 'static')
    expect(element.declarations.get('position')).toEqual(['static', 'important'])
    restore()
    expect(element.declarations.has('position')).toBe(false)
  })

  it('leaves an element without a style attribute without one', () => {
    const element: StandInElement = new StandInElement(null)
    overrideStyle(element, 'display', 'none')()
    expect(element.getAttribute('style')).toBeNull()
    expect(element.declarations.size).toBe(0)
  })

  it('restores an empty style attribute through the object model rather than writing it', () => {
    const element: StandInElement = new StandInElement('')
    overrideStyle(element, 'display', 'none')()
    expect(element.getAttribute('style')).toBe('')
    expect(element.declarations.size).toBe(0)
    expect(element.written).not.toContain('style')
  })

  it('gives back a value the element declared, with its priority', () => {
    const element: StandInElement = new StandInElement('display: flex !important')
    element.style.setProperty('display', 'flex', 'important')
    overrideStyle(element, 'display', 'none')()
    expect(element.declarations.get('display')).toEqual(['flex', 'important'])
    expect(element.written).not.toContain('style')
  })

  it("keeps the element's other declarations", () => {
    const element: StandInElement = new StandInElement('color: red')
    element.style.setProperty('color', 'red', '')
    overrideStyle(element, 'position', 'static')()
    expect([...element.declarations]).toEqual([['color', ['red', '']]])
  })
})
