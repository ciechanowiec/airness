// Whether what a pointer opens by resting on a control can be sent away again (rule `hover-dismissible`).
//
// A tooltip or a menu that opens on hover lies over what the reader was reading, and a reader who magnifies the screen
// may have nothing left to point at that would close it. WCAG 1.4.13 asks for a way to close it without moving the
// pointer, which is Escape. Only what covers other text is judged, since what covers nothing is in nobody's way, and
// only what is an element: the browser draws the tooltip of a `title` itself, and a tooltip drawn by `::before` is no
// element a script could find.
import type { Page } from '@playwright/test'
import { isMetInPage } from '#src/browser/sweep/sweep-poll'

/** The rule a popup Escape does not close is reported under. */
export const HOVER_POPUP_RULE: string = 'hover-dismissible'

const SHOWN: string = '__airnessShown'
const POPUP_ATTRIBUTE: string = 'data-airness-hover-popup'
const CLOSE_WAIT_MS: number = 1000

const rememberInPage = (name: string): void => {
  const shown: readonly Element[] = Array.from(document.querySelectorAll('body *')).filter(
    (element: Element): boolean => element.checkVisibility({ opacityProperty: true, visibilityProperty: true }),
  )
  Reflect.set(globalThis, name, new WeakSet<Element>(shown))
}

// Mark the box the hover opened: the outermost of the elements that were not shown before, taken out of the flow, with
// text of its own.
const markPopupInPage = ([name, attribute]: readonly [string, string]): string => {
  const before: unknown = Reflect.get(globalThis, name)
  const least: number = 8
  const longest: number = 40
  const textOf = (element: Element | undefined): string =>
    (element?.textContent ?? '').trim().replaceAll(/\s+/gu, ' ').slice(0, longest)
  const isOutOfFlow = (element: Element): boolean =>
    ['absolute', 'fixed'].includes(getComputedStyle(element).position) || element.matches(':popover-open')
  const isLarge = ({ width, height }: DOMRect): boolean => width > least && height > least
  const popup: Element | undefined = Array.from(document.querySelectorAll('body *')).find(
    (element: Element): boolean =>
      before instanceof WeakSet &&
      !before.has(element) &&
      isLarge(element.getBoundingClientRect()) &&
      isOutOfFlow(element) &&
      element.checkVisibility({ opacityProperty: true, visibilityProperty: true }) &&
      textOf(element) !== '',
  )
  popup?.setAttribute(attribute, '')
  return textOf(popup)
}

// Whether the marked box lies over text that was there before it, other than that of the control it belongs to.
const isCoveringInPage = ([name, attribute, control]: readonly [string, string, string]): boolean => {
  const before: unknown = Reflect.get(globalThis, name)
  const popup: Element | null = document.querySelector(`[${CSS.escape(attribute)}]`)
  if (popup === null || !(before instanceof WeakSet)) {
    return false
  }
  const opener: Element | null = document.querySelector(control)
  const overlap: number = 4
  const box: DOMRect = popup.getBoundingClientRect()
  const range: Range = document.createRange()
  const isUnder = (text: Node): boolean => {
    range.selectNodeContents(text)
    return Array.from(range.getClientRects()).some(
      (line: DOMRect): boolean =>
        Math.min(line.right, box.right) - Math.max(line.left, box.left) > overlap &&
        Math.min(line.bottom, box.bottom) - Math.max(line.top, box.top) > overlap,
    )
  }
  return Array.from(document.querySelectorAll('body *')).some(
    (element: Element): boolean =>
      before.has(element) &&
      !popup.contains(element) &&
      opener?.contains(element) !== true &&
      Array.from(element.childNodes).some(
        (child: Node): boolean =>
          child.nodeType === Node.TEXT_NODE && (child.textContent ?? '').trim() !== '' && isUnder(child),
      ),
  )
}

const unmarkInPage = (attribute: string): void => {
  document.querySelector(`[${CSS.escape(attribute)}]`)?.removeAttribute(attribute)
}

/**
 * Remember what a page shows, so that what a hover opens can be told from it.
 * @param page the page, settled, before the pointer reaches the control.
 */
export const rememberShown = async (page: Page): Promise<void> => {
  await page.evaluate(rememberInPage, SHOWN)
}

const isClosedBy = async (page: Page, act: () => Promise<void>): Promise<boolean> => {
  await act()
  return await isMetInPage(
    page,
    `document.querySelector('[${POPUP_ATTRIBUTE}]')?.checkVisibility({ opacityProperty: true, visibilityProperty: true }) !== true`,
    CLOSE_WAIT_MS,
  )
}

/**
 * Press Escape where hovering a control opened a box over other text, and see whether the box goes.
 * @param page the page, settled with the control hovered.
 * @param control a selector that finds the control.
 * @returns the start of what the box says where it stayed until the pointer left, or an empty string.
 */
export const undismissedPopup = async (page: Page, control: string): Promise<string> => {
  const text: string = await page.evaluate(markPopupInPage, [SHOWN, POPUP_ATTRIBUTE] as const)
  if (text === '') {
    return ''
  }
  const isCovering: boolean = await page.evaluate(isCoveringInPage, [SHOWN, POPUP_ATTRIBUTE, control] as const)
  const isKept: boolean =
    isCovering &&
    !(await isClosedBy(page, async () => {
      await page.keyboard.press('Escape')
    }))
  // A box that stays once the pointer has left opened by itself in the meantime, as a cookie notice does.
  const isHeld: boolean =
    isKept &&
    (await isClosedBy(page, async () => {
      await page.mouse.move(0, 0)
    }))
  await page.evaluate(unmarkInPage, POPUP_ATTRIBUTE)
  return isHeld ? text : ''
}
