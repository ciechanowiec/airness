import { describe, expect, it } from 'vitest'
import { selectTextDefect } from '@/browser/sweep/touch/select-text-policy'
import { TOUCH_RULES } from '@/browser/sweep/touch/tap-policy'

const ROOM: number = 358

const judged = (width: number, needed: number): string | undefined =>
  selectTextDefect({ text: 'Awaiting payment', width, needed, room: ROOM })

describe('the option a select shows on a phone', () => {
  it('is a defect where the select is too narrow for it', () => {
    expect(judged(120.5, 163.2)).toBe(
      'cuts off "Awaiting payment", the option it shows, on a touch screen: it is 120px wide and takes 164px; ' +
        'give it that room there, as @media (pointer: coarse) can',
    )
  })

  it('passes where it fits, give or take rounding', () => {
    expect([judged(164, 163.2), judged(163.2, 163.2), judged(162.5, 163.2)]).toEqual([undefined, undefined, undefined])
  })

  it('is not judged where the page has no room for it, which no width of the select repairs', () => {
    expect(judged(300, 359)).toBeUndefined()
    expect(judged(300, 358)).toBeDefined()
  })

  it('is judged by the touch pass', () => {
    expect(TOUCH_RULES).toContain('select-clipped')
  })
})
