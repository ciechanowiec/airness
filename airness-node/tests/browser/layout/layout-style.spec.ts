// What the layout measurement reads from one element's computed style, stated as the strings a browser computes.
import { describe, expect, it } from 'vitest'
import {
  bordersOf,
  cornersOf,
  flowOf,
  isClippedToTextOf,
  lineHeightOf,
  type PageStyle,
  paintOrderOf,
  pinningOf,
} from '@/browser/layout/layout-style'

const styleOf = (computed: Readonly<Record<string, string>>): PageStyle => ({
  getPropertyValue: (property: string): string => computed[property] ?? '',
})

describe('the computed style of one element', () => {
  it('gives each border its width in pixels, its style and its colour', () => {
    expect(
      bordersOf(
        styleOf({
          'border-top-width': '2px',
          'border-top-style': 'solid',
          'border-top-color': 'rgb(0, 0, 0)',
          'border-left-width': '0px',
          'border-left-style': 'none',
        }),
      ),
    ).toEqual({
      top: { width: 2, style: 'solid', color: 'rgb(0, 0, 0)' },
      right: { width: 0, style: '', color: '' },
      bottom: { width: 0, style: '', color: '' },
      left: { width: 0, style: 'none', color: '' },
    })
  })

  it('gives each corner its horizontal radius in whole pixels, a percentage of the width, and none as square', () => {
    expect(
      cornersOf(
        styleOf({
          'border-top-left-radius': '8px',
          'border-top-right-radius': '12.4px 6px',
          'border-bottom-right-radius': '50%',
          'border-bottom-left-radius': '0px',
        }),
        200,
      ),
    ).toEqual({ topLeft: 8, topRight: 12, bottomRight: 100, bottomLeft: 0 })
    expect(cornersOf(styleOf({}), 200)).toEqual({ topLeft: 0, topRight: 0, bottomRight: 0, bottomLeft: 0 })
  })

  it('reads a line height in pixels, and normal as none', () => {
    expect([
      lineHeightOf(styleOf({ 'line-height': '24px' })),
      lineHeightOf(styleOf({ 'line-height': 'normal' })),
    ]).toEqual([24, 0])
  })

  it('reads the opacity, the stacking order and any turn', () => {
    expect(paintOrderOf(styleOf({ opacity: '0.5', 'z-index': '2', transform: 'none', rotate: '3deg' }))).toEqual({
      opacity: 0.5,
      zIndex: '2',
      transform: 'none',
      rotate: '3deg',
    })
  })

  it('reads what can show its boxes, or its children, out of document order', () => {
    expect(
      flowOf(
        styleOf({
          order: '-1',
          'flex-direction': 'column-reverse',
          'flex-wrap': 'nowrap',
          'grid-auto-flow': 'row dense',
          'grid-row-start': '2',
          'grid-row-end': 'auto',
          'grid-column-start': 'span 2',
          'grid-column-end': 'auto',
          direction: 'rtl',
          'writing-mode': 'horizontal-tb',
        }),
      ),
    ).toEqual({
      order: '-1',
      flexDirection: 'column-reverse',
      flexWrap: 'nowrap',
      gridAutoFlow: 'row dense',
      gridLines: ['2', 'auto', 'span 2', 'auto'],
      direction: 'rtl',
      writingMode: 'horizontal-tb',
    })
  })

  it('reads a background clipped to the text under its own name or only under the prefixed one', () => {
    expect([
      isClippedToTextOf(styleOf({ 'background-clip': 'text' })),
      isClippedToTextOf(styleOf({ 'background-clip': 'border-box', '-webkit-background-clip': 'text, text' })),
      isClippedToTextOf(styleOf({ 'background-clip': 'text, border-box' })),
      isClippedToTextOf(styleOf({})),
    ]).toEqual([true, true, false, false])
  })

  it('reads each inset in pixels and auto as none, with the backdrop filter', () => {
    expect(
      pinningOf(styleOf({ top: '0px', right: 'auto', bottom: '12.5px', left: 'auto', 'backdrop-filter': 'blur(8px)' })),
    ).toEqual({
      backdropFilter: 'blur(8px)',
      insets: { top: 0, right: undefined, bottom: 12.5, left: undefined },
    })
  })

  it('reads a backdrop filter set only under its prefixed name, and none where neither is set', () => {
    expect(
      pinningOf(styleOf({ 'backdrop-filter': 'none', '-webkit-backdrop-filter': 'blur(4px)' })).backdropFilter,
    ).toBe('blur(4px)')
    expect(pinningOf(styleOf({})).backdropFilter).toBe('none')
  })
})
