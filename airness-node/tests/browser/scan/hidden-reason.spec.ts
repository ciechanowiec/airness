import { describe, expect, it } from 'vitest'
import { type Appearance, hiddenReason } from '@/browser/scan/hidden-reason'

const SHOWN: Appearance = {
  isConnected: true,
  isFocusEmbedded: false,
  isRendered: true,
  isInert: false,
  opacity: 1,
  isPainted: true,
  hasFocus: true,
}

describe('why a control is not perceivable', () => {
  it('finds nothing wrong with a connected, rendered, opaque control painted in the viewport', () => {
    expect(hiddenReason(SHOWN)).toBeUndefined()
  })

  it.each([
    [{ isConnected: false }, 'it was taken out of the page'],
    [{ isFocusEmbedded: true }, 'focus rests in the document it embeds, which a look at this page cannot see'],
    [{ isRendered: false }, 'it does not render'],
    [{ isInert: true }, 'an inert ancestor holds it'],
    [{ opacity: 0 }, 'it is fully transparent'],
    [{ isPainted: false }, 'none of it is painted in the viewport'],
  ] as const)('names the condition it fails: %o', (change: Partial<Appearance>, reason: string) => {
    expect(hiddenReason({ ...SHOWN, ...change })).toBe(reason)
  })

  it('names the first condition it fails, in the order a look checks them', () => {
    expect(hiddenReason({ ...SHOWN, isRendered: false, opacity: 0, isPainted: false })).toBe('it does not render')
  })

  it('adds that focus has left a hidden control, and says nothing of focus while it shows', () => {
    expect(hiddenReason({ ...SHOWN, isPainted: false, hasFocus: false })).toBe(
      'none of it is painted in the viewport, and focus has left it',
    )
    expect(hiddenReason({ ...SHOWN, hasFocus: false })).toBeUndefined()
  })
})
