import { describe, expect, it } from 'vitest'
import { overrideStyle } from '@/browser/layout/layout-override.js'
import { reservedBoxOf } from '@/browser/layout/layout-reserved.js'
import { StandInElement } from '../../helpers/stand-in-element.js'

describe('the box a replaced element reserves', () => {
  it('measures the placeholder with the element out of layout, and gives the element back as it was', () => {
    const element: StandInElement = new StandInElement(null)
    expect(reservedBoxOf(element, { overrideStyle })).toEqual({ width: 48, height: 27 })
    expect(element.written).toEqual(['before, display none'])
    expect(element.getAttribute('style')).toBeNull()
    expect(element.declarations.size).toBe(0)
  })

  it('gives back a display the element declared itself', () => {
    const element: StandInElement = new StandInElement('display: flex')
    element.style.setProperty('display', 'flex', '')
    reservedBoxOf(element, { overrideStyle })
    expect(element.declarations.get('display')).toEqual(['flex', ''])
  })
})
