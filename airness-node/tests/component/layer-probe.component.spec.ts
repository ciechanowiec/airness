// How the rendering pass's layer probe touches the page: it is added and removed once around the traced scroll,
// and a layer read only shows and hides it, so no read changes the document's tree, which on a page with `:has()`
// rules would have the browser compute the style of the whole document again inside the trace.
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { addProbeInPage, PROBE_ID, removeProbeInPage, showProbeInPage } from '@/browser/sweep/layer-probe.js'

const probesOf = (): readonly Element[] => Array.from(document.querySelectorAll(`#${PROBE_ID}`))

const displayOf = (): string | undefined => document.querySelector<HTMLElement>(`#${PROBE_ID}`)?.style.display

// A page whose root reads a checked control through `:has()`, as a theme plugin's rule does, with some content.
beforeEach(() => {
  const style: HTMLStyleElement = document.createElement('style')
  style.append(':root:has(.tone-pick:checked) { --tone: #1d4ed8; }')
  const pick: HTMLInputElement = document.createElement('input')
  pick.setAttribute('type', 'checkbox')
  pick.setAttribute('class', 'tone-pick')
  const content: HTMLElement = document.createElement('main')
  content.append('Content')
  document.head.append(style)
  document.body.append(pick, content)
})

afterEach(() => {
  document.head.replaceChildren()
  document.body.replaceChildren()
})

describe('the layer probe', () => {
  it('is added once, hidden, and removed again', () => {
    addProbeInPage(PROBE_ID)
    addProbeInPage(PROBE_ID)

    expect(probesOf()).toHaveLength(1)
    expect(probesOf()[0]).toBe(document.body.lastElementChild)
    expect(displayOf()).toBe('none')

    removeProbeInPage(PROBE_ID)
    removeProbeInPage(PROBE_ID)

    expect(probesOf()).toEqual([])
  })

  it('is shown and hidden for each layer read without a change to the document tree', () => {
    addProbeInPage(PROBE_ID)
    const observer: MutationObserver = new MutationObserver((): void => {
      // The records are taken below, synchronously.
    })
    observer.observe(document, { childList: true, subtree: true })

    showProbeInPage([PROBE_ID, true])
    const shown: string | undefined = displayOf()
    showProbeInPage([PROBE_ID, false])
    const hidden: string | undefined = displayOf()
    const records: readonly MutationRecord[] = observer.takeRecords()
    observer.disconnect()

    expect(shown).toBe('block')
    expect(hidden).toBe('none')
    expect(records).toEqual([])
    expect(probesOf()).toHaveLength(1)
  })

  it('shows nothing when the page holds no probe', () => {
    showProbeInPage([PROBE_ID, true])

    expect(probesOf()).toEqual([])
  })
})
