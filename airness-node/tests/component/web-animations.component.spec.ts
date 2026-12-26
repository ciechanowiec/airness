// What the shipped setup makes of the DOM's partial Web Animations: Motion, which looks for the method on
// `Element.prototype` itself, does not find it, and a component that calls it still does.
import { describe, expect, it } from 'vitest'

describe('the Web Animations of a component suite', () => {
  it('are hidden from a library that looks for them on the element prototype', () => {
    expect(Object.hasOwn(Element.prototype, 'animate')).toBe(false)
  })

  it('still run for a component that calls them', async () => {
    const animation: Animation = await document.createElement('p').animate({ opacity: [0, 1] }, 1).finished
    expect(animation.playState).toBe('finished')
  })
})
