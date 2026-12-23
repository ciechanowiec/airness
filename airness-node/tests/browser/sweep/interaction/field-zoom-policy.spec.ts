import { describe, expect, it } from 'vitest'
import { fieldZoomDefect } from '@/browser/sweep/interaction/field-zoom-policy'

describe('the text of a field on a phone', () => {
  it.each([
    ['input', 'text'],
    ['input', 'email'],
    ['input', 'date'],
    ['input', 'search'],
    ['select', ''],
    ['textarea', ''],
  ])('is a defect below 16px in a %s of type "%s"', (tag: string, type: string) => {
    expect(fieldZoomDefect({ tag, type, fontSize: 14 })).toBe(
      'sets its text at 14px on a touch screen, so Safari on iOS zooms the page when it takes focus; ' +
        'set at least 16px there, as font-size: max(16px, 1rem) does',
    )
  })

  it('passes at 16px and above', () => {
    expect([16, 18].map((fontSize: number) => fieldZoomDefect({ tag: 'input', type: 'text', fontSize }))).toEqual([
      undefined,
      undefined,
    ])
  })

  it.each(['checkbox', 'radio', 'range', 'color', 'file', 'submit', 'reset', 'button', 'image', 'hidden'])(
    'is not judged in an input of type %s, which holds no text to type',
    (type: string) => {
      expect(fieldZoomDefect({ tag: 'input', type, fontSize: 12 })).toBeUndefined()
    },
  )
})
