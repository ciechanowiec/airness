// IntersectionObserver supplies the painted intersection after ancestor clipping, transforms and
// scrolling. Visibility alone treats a zero-opacity element as visible and cannot establish this.
import { expect, type JSHandle, type Locator, type Page } from '@playwright/test'
import { type Appearance, FOCUS_ON_NOTHING, hiddenReason } from '#src/browser/scan/hidden-reason'
import { hiddenWithin } from '#src/browser/scan/reveal-window'

interface ElementInPage {
  readonly parentElement: ElementInPage | null
  readonly isConnected: boolean
  readonly shadowRoot: { readonly activeElement: ElementInPage | null } | null
  readonly checkVisibility: (options: {
    readonly opacityProperty: boolean
    readonly visibilityProperty: boolean
  }) => boolean
  readonly closest: (selector: string) => ElementInPage | null
  readonly matches: (selector: string) => boolean
}

interface Observation {
  readonly intersectionRect: { readonly width: number; readonly height: number }
}

interface Observer {
  readonly observe: (element: ElementInPage) => void
  readonly disconnect: () => void
}

declare const IntersectionObserver: new (
  callback: (entries: readonly Observation[], observer: Observer) => void,
) => Observer
declare const getComputedStyle: (element: ElementInPage) => { readonly opacity: string }
declare const document: { readonly activeElement: ElementInPage | null; readonly body: ElementInPage | null }

// What one look finds of the element a control resolves to, or nothing when it resolves to none. It takes the
// matches as they stand at the look, so finding the control waits on nothing and a busy host only delays the look,
// which the reveal window then lets finish; more than one match leaves the control unreadable. It runs in the page,
// so it names nothing outside itself.
const appearanceInPage = async (matches: ElementInPage[]): Promise<Appearance | null> => {
  if (matches.length > 1) {
    throw new Error(`the control resolves to ${String(matches.length)} elements`)
  }
  const element: ElementInPage | undefined = matches[0]
  if (element === undefined) {
    return null
  }
  const opacity = (node: ElementInPage | null): number =>
    node === null ? 1 : Number(getComputedStyle(node).opacity) * opacity(node.parentElement)
  // The element focus rests on, followed into open shadow roots.
  const deepest = (node: ElementInPage | null): ElementInPage | null => {
    const inner: ElementInPage | null | undefined = node?.shadowRoot?.activeElement
    return inner === null || inner === undefined ? node : deepest(inner)
  }
  const isWithin = (node: ElementInPage | null): boolean =>
    node !== null && (node === element || isWithin(node.parentElement))
  // A frame whose document holds focus is the top document's active element, yet matches no `:focus`: the focused
  // control is in the frame's own document.
  const isFocusEmbedded = (): boolean =>
    deepest(document.activeElement) === element && 'contentWindow' in element && !element.matches(':focus')
  const seen: Omit<Appearance, 'isPainted'> = {
    isConnected: element.isConnected,
    isFocusEmbedded: isFocusEmbedded(),
    isRendered: element.checkVisibility({ opacityProperty: true, visibilityProperty: true }),
    isInert: element.closest('[inert]') !== null,
    opacity: opacity(element),
    hasFocus: isWithin(deepest(document.activeElement)),
  }
  const canPaint = (): boolean =>
    seen.isConnected && !seen.isFocusEmbedded && seen.isRendered && !seen.isInert && seen.opacity > 0
  if (!canPaint()) {
    return { ...seen, isPainted: false }
  }
  return await new Promise<Appearance>((resolve: (appearance: Appearance) => void): void => {
    const observer: Observer = new IntersectionObserver((entries: readonly Observation[], observed: Observer): void => {
      observed.disconnect()
      const box: Observation['intersectionRect'] | undefined = entries[0]?.intersectionRect
      resolve({ ...seen, isPainted: box !== undefined && box.width > 0 && box.height > 0 })
    })
    observer.observe(element)
  })
}

// The element that holds focus, followed into open shadow roots, or none when only the document body does.
const focusedInPage = (): ElementInPage[] => {
  const deepest = (node: ElementInPage | null): ElementInPage | null => {
    const inner: ElementInPage | null | undefined = node?.shadowRoot?.activeElement
    return inner === null || inner === undefined ? node : deepest(inner)
  }
  const active: ElementInPage | null = deepest(document.activeElement)
  return active === null || active === document.body ? [] : [active]
}

// Why one look finds the element not perceivable, or nothing when it is.
const reasonOf = (appearance: Appearance | null): string | undefined =>
  appearance === null ? FOCUS_ON_NOTHING : hiddenReason(appearance)

// One look at the control, at what it resolves to when the look reaches the page. The look then waits for the
// browser's next frame, however long the host takes to render it. Waiting for the control under a timeout cut from
// the reveal window instead would count a busy host's delay in answering against the page.
const lookAt = (control: Locator) => async (): Promise<string | undefined> =>
  reasonOf(await control.evaluateAll(appearanceInPage))

// Whether the control showed within the reveal window; a control that cannot be read did not.
const isRevealed = async (control: Locator): Promise<boolean> => {
  try {
    return (await hiddenWithin(lookAt(control))) === undefined
  } catch {
    return false
  }
}

/**
 * Assert a control becomes perceivable without scrolling or focusing it on the test's behalf.
 * @param control the element whose own interaction must leave it visible.
 */
export const expectPerceivable = async (control: Locator): Promise<void> => {
  expect(
    await isRevealed(control),
    'the control must have painted area in the viewport, nonzero ancestor opacity and no inert ancestor',
  ).toBe(true)
}

/**
 * Measure the same obligation for an aggregating sweep. An unreadable control fails too.
 * @param control the control being judged.
 * @returns whether it met the bounded visibility assertion.
 */
export const isPerceivableWithin = async (control: Locator): Promise<boolean> => await isRevealed(control)

// The first line of what a look that failed reported.
const firstLineOf = (error: unknown): string =>
  error instanceof Error ? (error.message.split('\n', 1)[0] ?? error.message) : String(error)

/**
 * Why the element that holds focus now is not perceivable within the reveal window, or nothing when it is.
 *
 * The element is taken once, as the focus walk reached it, and every look judges that element: looking up `:focus`
 * again would judge whatever holds focus at the moment of each look, and would fail when, for an instant, nothing
 * does. Each look reports which condition the element fails, so a finding names what hid it.
 * @param page the page whose focus is judged.
 * @returns undefined when the focused element is perceivable; otherwise why it is not.
 */
export const focusedHiddenReason = async (page: Page): Promise<string | undefined> => {
  const handle: JSHandle<ElementInPage[]> = await page.evaluateHandle(focusedInPage)
  try {
    return await hiddenWithin(
      async (): Promise<string | undefined> => reasonOf(await handle.evaluate(appearanceInPage)),
    )
  } catch (error: unknown) {
    return `it could not be read: ${firstLineOf(error)}`
  } finally {
    await handle.dispose()
  }
}
