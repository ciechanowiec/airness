// How the rendering pass judges what a page costs to draw again: an element drawn through a filter or a mask
// while it or what is inside it moves, and how many viewports' worth of composited layers a page keeps near
// what it shows, and how much of its document one style recalculation computes again while it scrolls. Each
// element is stated as the facts the browser reads off it, each layer as the layer tree reports it, each
// recalculation as the trace reports it.
import { describe, expect, it } from 'vitest'
import type { Viewport } from '@/browser/scan/browser-findings'
import {
  type CompositedLayer,
  documentRestyleMessage,
  type FilterFacts,
  filterInMotionMessage,
  type LayerMeasure,
  largestRecalculation,
  layerAreaMessage,
  layerMeasure,
  type RestyleFacts,
  type TraceEvent,
  traceEventsOf,
} from '@/browser/sweep/render-cost-policy'

const PHONE: Viewport = { width: 390, height: 844 }

const filtered = (fields: Partial<FilterFacts>): FilterFacts => ({
  width: 300,
  height: 200,
  hasBlur: true,
  hasBackdrop: false,
  hasMask: false,
  isMoving: false,
  hasMovingInside: false,
  hasOnlyCompositedMotion: false,
  hasRepaintingMedia: false,
  animatedProperties: [],
  ...fields,
})

const REPAIR: string = 'draw the effect once, as an image or a still gradient, or keep what moves outside it'

describe('a filter or a mask in motion', () => {
  it('fails an element whose own animation changes its filter or its mask, in every spelling', () => {
    expect([
      filterInMotionMessage('div.glow', filtered({ animatedProperties: ['filter', 'transform'] }), PHONE),
      filterInMotionMessage('div.pane', filtered({ animatedProperties: ['backdrop-filter'] }), PHONE),
      filterInMotionMessage('div.fade', filtered({ animatedProperties: ['mask-position'] }), PHONE),
      filterInMotionMessage('div.fade', filtered({ animatedProperties: ['webkit-mask-size'] }), PHONE),
    ]).toEqual([
      `div.glow animates its own filter, which is computed again on every frame; ${REPAIR}`,
      `div.pane animates its own backdrop-filter, which is computed again on every frame; ${REPAIR}`,
      `div.fade animates its own mask-position, which is computed again on every frame; ${REPAIR}`,
      `div.fade animates its own webkit-mask-size, which is computed again on every frame; ${REPAIR}`,
    ])
  })

  it('fails an element drawn through a filter, a backdrop filter or a mask over content that moves', () => {
    expect([
      filterInMotionMessage('div.glow', filtered({ hasMovingInside: true }), PHONE),
      filterInMotionMessage('div.pane', filtered({ hasBlur: false, hasBackdrop: true, hasMovingInside: true }), PHONE),
      filterInMotionMessage('div.fade', filtered({ hasBlur: false, hasMask: true, hasMovingInside: true }), PHONE),
      filterInMotionMessage('div.tint', filtered({ hasBlur: false, hasMovingInside: true }), PHONE),
    ]).toEqual([
      `div.glow is drawn through a filter over content that moves, so the effect is computed again on every frame; ${REPAIR}`,
      `div.pane is drawn through a backdrop filter over content that moves, so the effect is computed again on every frame; ${REPAIR}`,
      `div.fade is drawn through a mask over content that moves, so the effect is computed again on every frame; ${REPAIR}`,
      `div.tint is drawn through a filter over content that moves, so the effect is computed again on every frame; ${REPAIR}`,
    ])
  })

  it('passes a mask over what only slides or fades, and fails one over what moves otherwise or a filter over it', () => {
    const sliding: Partial<FilterFacts> = {
      hasBlur: false,
      hasMask: true,
      hasMovingInside: true,
    }
    expect([
      filterInMotionMessage('div.strip', filtered({ ...sliding, hasOnlyCompositedMotion: true }), PHONE),
      filterInMotionMessage(
        'div.strip',
        filtered({ ...sliding, isMoving: true, hasOnlyCompositedMotion: true }),
        PHONE,
      ),
      filterInMotionMessage('div.strip', filtered(sliding), PHONE),
      filterInMotionMessage('div.glow', filtered({ hasMovingInside: true, hasOnlyCompositedMotion: true }), PHONE),
      filterInMotionMessage(
        'div.pane',
        filtered({
          ...sliding,
          hasBackdrop: true,
          hasOnlyCompositedMotion: true,
        }),
        PHONE,
      ),
    ]).toEqual([
      undefined,
      undefined,
      `div.strip is drawn through a mask over content that moves, so the effect is computed again on every frame; ${REPAIR}`,
      `div.glow is drawn through a filter over content that moves, so the effect is computed again on every frame; ${REPAIR}`,
      `div.pane is drawn through a backdrop filter and mask over content that moves, so the effect is computed again on every frame; ${REPAIR}`,
    ])
  })

  it('fails a blur larger than the viewport that moves, and passes one that fits or stays put', () => {
    const large: Partial<FilterFacts> = {
      width: 1200,
      height: 900,
      isMoving: true,
    }
    expect([
      filterInMotionMessage('div.haze', filtered(large), PHONE),
      filterInMotionMessage('div.pane', filtered({ ...large, hasBlur: false, hasBackdrop: true }), PHONE),
      filterInMotionMessage('div.haze', filtered({ ...large, isMoving: false }), PHONE),
      filterInMotionMessage('div.haze', filtered({ isMoving: true }), PHONE),
      filterInMotionMessage('div.fade', filtered({ ...large, hasBlur: false, hasMask: true }), PHONE),
    ]).toEqual([
      `div.haze blurs over 3 viewports and moves, so the blur is computed again on every frame; ${REPAIR}`,
      `div.pane blurs over 3 viewports and moves, so the blur is computed again on every frame; ${REPAIR}`,
      undefined,
      undefined,
      undefined,
    ])
  })

  it('fails a filter over a canvas or a playing video, still or not, and leaves alone one smaller than a fingertip', () => {
    expect([
      filterInMotionMessage('div.chart-frame', filtered({ hasRepaintingMedia: true }), PHONE),
      filterInMotionMessage('div.tint', filtered({ hasBlur: false, hasRepaintingMedia: true }), PHONE),
      filterInMotionMessage('div.dot', filtered({ width: 24, height: 24, hasRepaintingMedia: true }), PHONE),
    ]).toEqual([
      `div.chart-frame is drawn through a filter over a canvas or a playing video, whose every new frame computes the filter again; ${REPAIR}`,
      `div.tint is drawn through a filter over a canvas or a playing video, whose every new frame computes the filter again; ${REPAIR}`,
      undefined,
    ])
  })

  it('passes a still element, and leaves alone one smaller than a fingertip target', () => {
    expect([
      filterInMotionMessage('div.glow', filtered({}), PHONE),
      filterInMotionMessage('svg.icon', filtered({ width: 24, height: 24, hasMovingInside: true }), PHONE),
    ]).toEqual([undefined, undefined])
  })
})

const layer = (fields: Partial<CompositedLayer>): CompositedLayer => ({
  width: 390,
  height: 844,
  centreX: 195,
  centreY: 422,
  drawsContent: true,
  reasons: ['WillChangeTransform'],
  isDocument: false,
  label: 'div.panel',
  ...fields,
})

describe('the area of composited layers', () => {
  it('counts the layers the author promoted, by the viewports they cover', () => {
    const measure: LayerMeasure = layerMeasure(
      [
        layer({}),
        layer({
          width: 195,
          height: 422,
          label: 'div.card',
          reasons: ['ActiveTransformAnimation'],
        }),
        layer({
          width: 390,
          height: 60,
          label: 'header',
          reasons: ['Overlap', 'WillChangeTransform'],
        }),
      ],
      PHONE,
    )
    expect([measure.viewports.toFixed(3), measure.largest.map((share) => share.label)]).toEqual([
      '1.321',
      ['div.panel', 'div.card', 'header'],
    ])
  })

  it('leaves out a layer the browser gives an element only for being drawn over another layer', () => {
    expect(
      layerMeasure(
        [
          layer({ reasons: ['Overlap'], label: 'div.copy' }),
          layer({ reasons: ['AssumedOverlap'], label: 'nav.bar' }),
          layer({ reasons: ['WillChangeTransform'], label: 'div.drift' }),
        ],
        PHONE,
      ).largest.map((share) => share.label),
    ).toEqual(['div.drift'])
  })

  it('leaves out the document, its scrolling areas, the viewport and layers that draw nothing', () => {
    expect(
      layerMeasure(
        [
          layer({
            reasons: ['RootScroller', 'OverflowScrolling'],
            height: 4000,
          }),
          layer({ reasons: ['OverflowScrolling'] }),
          layer({ reasons: ['Viewport'], drawsContent: false }),
          layer({ isDocument: true }),
          layer({ drawsContent: false }),
          layer({ centreX: undefined, centreY: undefined }),
          layer({ reasons: [] }),
        ],
        PHONE,
      ),
    ).toEqual({ viewports: 0, largest: [] })
  })

  it('leaves out a video or a canvas the browser composites for being one, and counts one promoted beyond it', () => {
    expect(
      layerMeasure(
        [
          layer({ reasons: ['Video'], label: 'video.film' }),
          layer({ reasons: ['Canvas'], label: 'canvas.scene' }),
          layer({
            reasons: ['Canvas', 'WillChangeTransform'],
            label: 'canvas.drifting',
          }),
        ],
        PHONE,
      ).largest.map((share) => share.label),
    ).toEqual(['canvas.drifting'])
  })

  it('counts of a layer only what lies within a viewport of what is shown', () => {
    expect([
      layerMeasure([layer({ height: 844 * 10, centreY: 422 })], PHONE).viewports,
      layerMeasure([layer({ centreY: 422 + 844 * 3 })], PHONE).viewports,
      layerMeasure([layer({ width: 390 * 5, centreX: 195 })], PHONE).viewports,
    ]).toEqual([3, 0, 3])
  })

  it('fails a page beyond the budget, naming its largest layers, and passes one within it', () => {
    const measure: LayerMeasure = layerMeasure(
      [layer({ height: 844 * 3, centreY: 844 }), layer({ label: 'div.field' }), layer({ label: 'div.lantern' })],
      PHONE,
    )
    expect([layerAreaMessage(measure, 4), layerAreaMessage(measure, 5)]).toEqual([
      'composited layers cover 4.5 viewports near what is shown, beyond the budget of 4; the largest: div.panel ' +
        '(2.5), div.field (1), div.lantern (1); drop will-change and promoting transforms from what does not move, ' +
        'and keep layers no larger than they show',
      undefined,
    ])
  })
})

const FRAME: string = 'MAIN'

const recalculation = (elementCount: number, frame: string = FRAME): TraceEvent => ({
  name: 'UpdateLayoutTree',
  ph: 'X',
  tid: 1,
  args: { beginData: { frame }, elementCount },
})

const restyle = (fields: Partial<RestyleFacts>): RestyleFacts => ({
  restyled: 804,
  elements: 809,
  rootChanges: [],
  ...fields,
})

const RESTYLE_REPAIR: string =
  'keep state that changes as the page scrolls off the root and the body, on the element it belongs to, and let ' +
  'what reads it reach it through a sibling or a descendant selector rather than an inherited custom property or ' +
  ':root:has()'

describe('a whole-document restyle while the page scrolls', () => {
  it('reads the largest recalculation of the frame from complete events and from begun and ended ones', () => {
    expect([
      largestRecalculation([recalculation(1), recalculation(804), recalculation(12)], FRAME),
      largestRecalculation(
        [
          { name: 'UpdateLayoutTree', ph: 'B', tid: 7, args: { beginData: { frame: FRAME } } },
          { name: 'UpdateLayoutTree', ph: 'B', tid: 8, args: { beginData: { frame: FRAME } } },
          { name: 'UpdateLayoutTree', ph: 'E', tid: 8, args: { elementCount: 3 } },
          { name: 'UpdateLayoutTree', ph: 'E', tid: 7, args: { elementCount: 640 } },
        ],
        FRAME,
      ),
    ]).toEqual([804, 640])
  })

  it('reads the events the protocol hands over, leaving out what is not an event', () => {
    expect(
      traceEventsOf([
        { name: 'UpdateLayoutTree', ph: 'X', tid: 4, ts: 10, args: { beginData: { frame: FRAME }, elementCount: 9 } },
        { name: 'Paint', ph: 'X', tid: 4, args: { data: { frame: FRAME } } },
        { name: 'UpdateLayoutTree', ph: 'X' },
        'not an event',
      ]),
    ).toEqual([
      { name: 'UpdateLayoutTree', ph: 'X', tid: 4, args: { beginData: { frame: FRAME }, elementCount: 9 } },
      { name: 'Paint', ph: 'X', tid: 4, args: {} },
    ])
  })

  it('ignores other frames, other events and a begun recalculation that never ended', () => {
    expect([
      largestRecalculation([recalculation(900, 'STORY')], FRAME),
      largestRecalculation([{ name: 'Layout', ph: 'X', tid: 1, args: { elementCount: 900 } }], FRAME),
      largestRecalculation(
        [{ name: 'UpdateLayoutTree', ph: 'B', tid: 7, args: { beginData: { frame: FRAME } } }],
        FRAME,
      ),
      largestRecalculation([], FRAME),
    ]).toEqual([0, 0, 0, 0])
  })

  it('fails a recalculation of most of the document, naming what changed on the root and the body', () => {
    expect([
      documentRestyleMessage(restyle({})),
      documentRestyleMessage(
        restyle({
          rootChanges: [
            { element: 'body', attribute: 'class' },
            { element: 'html', attribute: 'style' },
            { element: 'html', attribute: 'data-scrolled' },
          ],
        }),
      ),
    ]).toEqual([
      `a style recalculation while the page scrolled computed again 804 of its 809 elements (99%); ${RESTYLE_REPAIR}`,
      'a style recalculation while the page scrolled computed again 804 of its 809 elements (99%), while html ' +
        `changed style, data-scrolled and body changed class; ${RESTYLE_REPAIR}`,
    ])
  })

  it('judges the share at half the document and the count at three hundred elements', () => {
    expect([
      documentRestyleMessage(restyle({ restyled: 500, elements: 1000 })) === undefined,
      documentRestyleMessage(restyle({ restyled: 499, elements: 1000 })) === undefined,
      documentRestyleMessage(restyle({ restyled: 300, elements: 300 })) === undefined,
      documentRestyleMessage(restyle({ restyled: 299, elements: 299 })) === undefined,
    ]).toEqual([false, true, false, true])
  })

  it('counts a document that lost elements during the scroll as large as what was computed again', () => {
    expect(documentRestyleMessage(restyle({ restyled: 400, elements: 350 }))).toBe(
      `a style recalculation while the page scrolled computed again 400 of its 400 elements (100%); ${RESTYLE_REPAIR}`,
    )
  })

  it('passes a page whose recalculations stayed with the elements that read the change', () => {
    expect(documentRestyleMessage(restyle({ restyled: 1 }))).toBeUndefined()
  })
})
