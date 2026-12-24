// Whether pointing at a control moves what stands beside it (rule `hover-shift`).
//
// A border that appears on hover, a heavier weight or a wider padding takes room the control did not have, so the
// control beside it moves away from the pointer that was on its way there. The browser itself reports what a change of
// layout moved, so a control that only grows or lifts by a transform, which moves nothing around it, is never named. A
// control that opens something on purpose, and says so with `aria-expanded`, may push what lies below.
import type { Locator, Page } from '@playwright/test'

/** The rule a control that moves its neighbours is reported under. */
export const HOVER_SHIFT_RULE: string = 'hover-shift'

const WATCH: string = '__airnessHoverShift'

// What the watch leaves on the page under that name: it ends the watch and hands over what was recorded.
declare const __airnessHoverShift: (() => readonly object[]) | undefined

// Record on the page what a change of layout moves, a batch at a time as the browser hands it over.
const watchInPage = (name: string): void => {
  const moved: unknown[] = []
  const observer: PerformanceObserver = new PerformanceObserver((list: PerformanceObserverEntryList): void => {
    // eslint-disable-next-line functional/immutable-data -- the browser hands over what moved a batch at a time
    moved.push(...list.getEntries())
  })
  observer.observe({ type: 'layout-shift' })
  Reflect.set(globalThis, name, (): readonly unknown[] => {
    const late: readonly unknown[] = observer.takeRecords()
    observer.disconnect()
    return [...moved, ...late]
  })
}

const movedInPage = (control: Element): string => {
  const entries: readonly object[] = typeof __airnessHoverShift === 'undefined' ? [] : __airnessHoverShift()
  const nodes: readonly Node[] = entries
    .flatMap((entry: object): unknown => Reflect.get(entry, 'sources'))
    .map((source: unknown): unknown =>
      typeof source === 'object' && source !== null ? Reflect.get(source, 'node') : undefined,
    )
    .filter((node: unknown): node is Node => node instanceof Node)
  const beside: Node | undefined = nodes.find(
    (node: Node): boolean => node.isConnected && !control.contains(node) && !node.contains(control),
  )
  if (beside === undefined || control.getAttribute('aria-expanded') === 'true') {
    return ''
  }
  const longest: number = 40
  const text: string = (beside.textContent ?? '').trim().replaceAll(/\s+/gu, ' ').slice(0, longest)
  return `${beside.nodeName.toLowerCase().replace('#', '')} "${text}"`
}

/**
 * Start recording what a change of layout moves.
 * @param page the page, settled, before the pointer reaches the control.
 */
export const watchShift = async (page: Page): Promise<void> => {
  await page.evaluate(watchInPage, WATCH)
}

/**
 * What moved beside a control since the watch started, and end the watch.
 * @param control the control, hovered and settled.
 * @returns the first thing that moved, named for a finding, or an empty string.
 */
export const movedBeside = async (control: Locator): Promise<string> => await control.evaluate(movedInPage)
