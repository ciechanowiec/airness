// A measurement carried as text comes back exactly as the page described it, including the values JSON cannot
// spell and the properties that hold undefined, and a value that is not plain data fails rather than changing.
import { isDeepStrictEqual } from 'node:util'
import { describe, expect, it } from 'vitest'
import { TEXT_MARK, textInPage, valueOfText } from '@/browser/layout/layout-json'

const textOf = (value: unknown): string => textInPage(value, TEXT_MARK)

const roundTrip = (value: unknown): unknown => valueOfText(textOf(value))

/** A value of the shape a measurement holds, with every value JSON cannot spell in an object, an array and alone. */
const MEASURED: unknown = {
  viewportWidth: 1280,
  scrollX: -0,
  rootBackground: 'rgba(0, 0, 0, 0)',
  nodes: [
    {
      index: 0,
      parent: -1,
      label: 'body',
      exemption: undefined,
      insets: { top: -0, left: Number.NaN, right: Number.POSITIVE_INFINITY, bottom: Number.NEGATIVE_INFINITY },
      rects: [{ x: 0.5, y: -12.25, width: 300, height: 18 }],
      textRects: [],
      isInert: true,
    },
    { index: 1, parent: 0, isUnmeasured: true, tag: 'div', exemption: 'overlap' },
  ],
  values: [undefined, -0, Number.NaN, Number.POSITIVE_INFINITY, Number.NEGATIVE_INFINITY, null, 0, '', false],
  fontFaces: [],
  nested: { empty: {}, deeper: { list: [[undefined], [{ only: undefined }]] } },
  // Plain strings that spell what a mark carries stay strings.
  spelled: ['undefined', '-0', 'NaN', 'Infinity', '__airnessValue'],
}

describe('the text a measurement travels as', () => {
  it('brings back every value as it was, including undefined properties, -0, NaN and the infinities', () => {
    const back: unknown = roundTrip(MEASURED)
    expect(isDeepStrictEqual(back, MEASURED)).toBe(true)
  })

  it('keeps a property that holds undefined as a property', () => {
    const back: unknown = roundTrip({ exemption: undefined })
    expect(back).toHaveProperty('exemption', undefined)
    expect(Object.keys(back ?? {})).toEqual(['exemption'])
  })

  it('brings back a value JSON cannot spell when it is the whole answer', () => {
    expect(roundTrip(undefined)).toBeUndefined()
    expect(Object.is(roundTrip(-0), -0)).toBe(true)
    expect(roundTrip(Number.NaN)).toBeNaN()
    expect(roundTrip(Number.NEGATIVE_INFINITY)).toBe(Number.NEGATIVE_INFINITY)
  })

  it('refuses a value that is not plain data rather than letting it arrive changed', () => {
    expect(() => textOf({ seen: new Map([['a', 1]]) })).toThrow('not plain data')
    expect(() => textOf({ seen: new Set([1]) })).toThrow('not plain data')
    expect(() => textOf({ look: (): number => 1 })).toThrow('a function')
    expect(() => textOf({ count: 1n })).toThrow('a bigint')
  })

  it('refuses an object that already holds the mark, which it could not bring back', () => {
    expect(() => textOf({ held: { __airnessValue: 'undefined' } })).toThrow('keyed __airnessValue')
  })
})
