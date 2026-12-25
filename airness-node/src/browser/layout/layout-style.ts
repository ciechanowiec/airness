// The steps of the layout measurement that read one element's computed style alone: its borders and corners, its
// line height, how it is painted against the others, and the order its boxes are shown in.
//
// Each is handed to the page with the rest of the layout tools, by its source, so it reads nothing outside its
// own parameters.
import type {
  FlowStyle,
  LayoutBorder,
  LayoutBorders,
  LayoutCorners,
  LayoutInsets,
  LayoutNode,
  MediaFacts,
} from './layout-snapshot.js'

/** An element's computed style, as the page reports it. */
export interface PageStyle {
  readonly getPropertyValue: (property: string) => string
}

/**
 * The four computed borders.
 * @param style the element's computed style.
 * @returns each side's width, style and colour.
 */
export const bordersOf = (style: PageStyle): LayoutBorders => {
  const side = (name: string): LayoutBorder => ({
    // A computed border width is always a pixel length, `0px` for a side drawn with no border.
    width: Number(style.getPropertyValue(`border-${name}-width`).replace('px', '')),
    style: style.getPropertyValue(`border-${name}-style`),
    color: style.getPropertyValue(`border-${name}-color`),
  })
  return {
    top: side('top'),
    right: side('right'),
    bottom: side('bottom'),
    left: side('left'),
  }
}

/**
 * The horizontal radius of each computed corner. A computed radius is a length, or a percentage of the box where
 * one was set, followed by the vertical radius where that differs.
 * @param style the element's computed style.
 * @param width the width of the element's border box, which a percentage is of.
 * @returns each corner's radius in whole CSS pixels, 0 for a square corner.
 */
export const cornersOf = (style: PageStyle, width: number): LayoutCorners => {
  const whole: number = 100
  const corner = (name: string): number => {
    const horizontal: string = style.getPropertyValue(`border-${name}-radius`).trim().split(/\s+/u, 1)[0] ?? ''
    const value: number = Number(horizontal.replace(/px$|%$/u, ''))
    if (!Number.isFinite(value)) {
      return 0
    }
    return Math.round(horizontal.endsWith('%') ? (value * width) / whole : value)
  }
  return {
    topLeft: corner('top-left'),
    topRight: corner('top-right'),
    bottomRight: corner('bottom-right'),
    bottomLeft: corner('bottom-left'),
  }
}

/**
 * The computed line height. `normal` reads as NaN, which the rules take as 0: no line height to shrink a text
 * rect to.
 * @param style the element's computed style.
 * @returns the line height in CSS pixels, or 0 for `normal`.
 */
export const lineHeightOf = (style: PageStyle): number => {
  const lineHeight: number = Number(style.getPropertyValue('line-height').replace('px', ''))
  return Number.isFinite(lineHeight) ? lineHeight : 0
}

/**
 * What decides how an element is painted against the others.
 * @param style the element's computed style.
 * @returns its opacity, stacking order, transform and rotation.
 */
export const paintOrderOf = (style: PageStyle): Pick<LayoutNode, 'opacity' | 'rotate' | 'transform' | 'zIndex'> => ({
  opacity: Number(style.getPropertyValue('opacity')),
  zIndex: style.getPropertyValue('z-index'),
  transform: style.getPropertyValue('transform'),
  rotate: style.getPropertyValue('rotate'),
})

/**
 * Whether every background layer is clipped to the text, so the background colours the glyphs rather than the box.
 * WebKit may report the clip only under its prefixed name.
 * @param style the element's computed style.
 * @returns true when each layer of `background-clip` is `text`.
 */
export const isClippedToTextOf = (style: PageStyle): boolean =>
  [style.getPropertyValue('background-clip'), style.getPropertyValue('-webkit-background-clip')].some(
    (clip: string): boolean =>
      clip !== '' && clip.split(',').every((layer: string): boolean => layer.trim() === 'text'),
  )

/**
 * What decides whether a pinned box hides what passes beneath it: the filter it lays over what lies behind it, and
 * the edges it sticks at. WebKit may report the filter only under its prefixed name.
 * @param style the element's computed style.
 * @returns its backdrop filter and its insets, each in CSS pixels or undefined for `auto`.
 */
export const pinningOf = (style: PageStyle): Pick<LayoutNode, 'backdropFilter' | 'insets'> => {
  const inset = (side: string): number | undefined => {
    const value: number = Number(style.getPropertyValue(side).replace('px', ''))
    return Number.isFinite(value) ? value : undefined
  }
  const backdrop: string = style.getPropertyValue('backdrop-filter')
  return {
    backdropFilter:
      backdrop === '' || backdrop === 'none' ? style.getPropertyValue('-webkit-backdrop-filter') || 'none' : backdrop,
    insets: {
      top: inset('top'),
      right: inset('right'),
      bottom: inset('bottom'),
      left: inset('left'),
    } satisfies LayoutInsets,
  }
}

/**
 * What can show the element's boxes, or its children's, in an order other than the document's.
 * @param style the element's computed style.
 * @returns its flex and grid flow, its own order and placement, and the way its lines run.
 */
export const flowOf = (style: PageStyle): FlowStyle => ({
  order: style.getPropertyValue('order'),
  flexDirection: style.getPropertyValue('flex-direction'),
  flexWrap: style.getPropertyValue('flex-wrap'),
  gridAutoFlow: style.getPropertyValue('grid-auto-flow'),
  gridLines: ['grid-row-start', 'grid-row-end', 'grid-column-start', 'grid-column-end'].map(
    (property: string): string => style.getPropertyValue(property),
  ),
  direction: style.getPropertyValue('direction'),
  writingMode: style.getPropertyValue('writing-mode'),
})

/**
 * The size of an element's content box.
 * @param box the size of its border box.
 * @param box.width its width.
 * @param box.height its height.
 * @param style its computed style.
 * @returns the width and height inside its borders and padding, in whole CSS pixels.
 */
export const contentSizeOf = (
  box: { readonly width: number; readonly height: number },
  style: PageStyle,
): Pick<MediaFacts, 'contentHeight' | 'contentWidth'> => {
  const pixels = (property: string): number => Number(style.getPropertyValue(property).replace('px', '')) || 0
  const inset = (first: string, second: string): number =>
    pixels(`padding-${first}`) +
    pixels(`padding-${second}`) +
    pixels(`border-${first}-width`) +
    pixels(`border-${second}-width`)
  return {
    contentWidth: Math.round(box.width - inset('left', 'right')),
    contentHeight: Math.round(box.height - inset('top', 'bottom')),
  }
}
