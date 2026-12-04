// The probe the rendering pass reads the browser's composited layers with. Chromium reports its layer tree only
// after a frame that changed the layers, and a still page draws no such frame, so each read shows a promoted pixel
// that draws almost nothing, which gives the pixel a layer of its own, and hides it again once the tree is reported.
//
// WHY THE PROBE STAYS IN THE PAGE. Adding an element to the document, or taking one away, has the browser ask
// again of every element a `:has()` rule depends on whether the rule still holds. On a page that reads state
// through `:has()` on its root and on an ancestor of its content, as a theme read from a checked control and a
// drawer opened by a checkbox do, that question can make the browser compute the style of the whole document
// again. The pass traces the style recalculations while the page scrolls, so a probe added during the trace would
// be counted as a whole-document restyle of the page's own. The probe is therefore added once, before the trace
// starts, and taken away once it has ended, and a read only changes the probe's own display, which the browser
// computes again for the probe alone.
import type { DomDocument } from './sweep-shared.js'

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument

/** The id of the probe. */
export const PROBE_ID: string = 'airness-layer-probe'

/** How a layer the probe draws is labelled, so the pass leaves it out of the page's own layers. */
export const PROBE_LABEL: string = `div#${PROBE_ID}`

/**
 * Adds the probe to the page, hidden: a pixel promoted to a layer of its own whenever it is shown. A probe the
 * page already holds is kept.
 * @param id the probe's id.
 */
export const addProbeInPage = (id: string): void => {
  if (document.querySelector(`#${id}`) !== null) {
    return
  }
  const probe: HTMLDivElement = document.createElement('div')
  probe.setAttribute('id', id)
  for (const [name, value] of [
    ['display', 'none'],
    ['position', 'fixed'],
    ['left', '0'],
    ['top', '0'],
    ['width', '1px'],
    ['height', '1px'],
    ['pointer-events', 'none'],
    ['will-change', 'transform'],
    ['background', 'rgb(0 0 0 / 1%)'],
  ] as const) {
    probe.style.setProperty(name, value)
  }
  document.body.append(probe)
}

/**
 * Shows the probe, which adds its layer to the tree, or hides it, which takes the layer away; the document's tree
 * is left as it is.
 * @param shown the probe's id, and whether it is shown.
 */
export const showProbeInPage = (shown: readonly [string, boolean]): void => {
  const [id, isShown]: readonly [string, boolean] = shown
  document.querySelector<HTMLElement>(`#${id}`)?.style.setProperty('display', isShown ? 'block' : 'none')
}

/**
 * Takes the probe away again.
 * @param id the probe's id.
 */
export const removeProbeInPage = (id: string): void => {
  document.querySelector(`#${id}`)?.remove()
}
