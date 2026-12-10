// The page's own reading of how far a sticky box has stuck: its box as it stands against its box set `static`.
import { describe, expect, it } from 'vitest'
import { overrideStyle } from '@/browser/layout/layout-override.js'
import { stuckOffsetOf } from '@/browser/layout/layout-stuck.js'
import { type BoxAt, StandInElement } from '../../helpers/stand-in-element.js'

// A header whose place in the flow is (16, 40), stuck at the top of a page scrolled 1200px past it.
const stuckHeader: BoxAt = (position: string | undefined) => ({ left: 16, top: position === 'static' ? -1160 : 0 })

describe('how far a sticky box has stuck', () => {
  it('is not read for a box that is not sticky, which the reading leaves untouched', () => {
    const element: StandInElement = new StandInElement(null, stuckHeader)
    expect(stuckOffsetOf(element, 'relative', { overrideStyle })).toEqual({ x: 0, y: 0 })
    expect(element.written).toEqual([])
  })

  it('is the difference between the box as it stands and its place in the flow', () => {
    const element: StandInElement = new StandInElement(null, stuckHeader)
    expect(stuckOffsetOf(element, 'sticky', { overrideStyle })).toEqual({ x: 0, y: 1160 })
    expect(element.getAttribute('style')).toBeNull()
  })

  it('is read along both axes, rounded to whole pixels', () => {
    const element: StandInElement = new StandInElement(null, (position: string | undefined) =>
      position === 'static' ? { left: 300.4, top: 900.6 } : { left: 0, top: 744 },
    )
    expect(stuckOffsetOf(element, 'sticky', { overrideStyle })).toEqual({ x: -300, y: -157 })
  })

  it('gives back a position the element declared itself, with its priority', () => {
    const element: StandInElement = new StandInElement('position: sticky !important', stuckHeader)
    element.style.setProperty('position', 'sticky', 'important')
    stuckOffsetOf(element, 'sticky', { overrideStyle })
    expect(element.declarations.get('position')).toEqual(['sticky', 'important'])
    expect(element.written).not.toContain('style')
  })

  it('is zero for a box with nothing rendered, which is read no further', () => {
    const element: StandInElement = new StandInElement(null)
    expect(stuckOffsetOf(element, 'sticky', { overrideStyle })).toEqual({ x: 0, y: 0 })
    expect(element.declarations.size).toBe(0)
  })
})
