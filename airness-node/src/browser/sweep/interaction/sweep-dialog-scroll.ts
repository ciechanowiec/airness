// Whether the page behind an open modal dialog scrolls (rule `dialog-scroll-through`).
//
// A modal dialog takes the page out of use until it closes, so a wheel or a finger over its backdrop must not move
// what lies beneath: a reader who closes the dialog would find another place than the one they left. A native
// `showModal()` makes the page inert and still lets it scroll. The wheel is turned over the backdrop, or over the
// dialog where it leaves none, towards whichever end of the page has room, and the page is put back where it was.
import type { Page } from '@playwright/test'
import type { TargetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { isMetInPage } from '#src/browser/sweep/sweep-poll'
import { type DomDocument, EMPTY_VISIT, type Visit } from '#src/browser/sweep/sweep-shared'
import type { CarryFinding } from './sweep-pointer-only.js'

/** The rule a page that scrolls behind a modal dialog is reported under. */
export const DIALOG_SCROLL_RULE: string = 'dialog-scroll-through'

declare const document: DomDocument
declare const scrollY: number

const WHEEL_STEP: number = 240
const SCROLL_WAIT_MS: number = 400

/** Where to turn the wheel, which way, and where the page stood before. */
interface WheelPlan {
  readonly left: number
  readonly top: number
  readonly step: number
  readonly from: number
}

const wheelPlanInPage = ([selector, step]: readonly [string, number]): WheelPlan | undefined => {
  const root: { readonly scrollHeight: number; readonly clientHeight: number; readonly clientWidth: number } =
    document.documentElement
  const room: number = root.scrollHeight - root.clientHeight
  const dialog: Element | null = document.querySelector<HTMLElement>(selector)
  if (dialog === null || room < 1) {
    return undefined
  }
  const inset: number = 6
  const half: number = 0.5
  const box: DOMRect = dialog.getBoundingClientRect()
  const corners: readonly (readonly [number, number])[] = [
    [inset, root.clientHeight - inset],
    [root.clientWidth - inset, root.clientHeight - inset],
    [inset, inset],
    [root.clientWidth - inset, inset],
  ]
  const [toLeft, toTop]: readonly [number, number] = corners.find(
    ([left, top]: readonly [number, number]): boolean =>
      left < box.left || left > box.right || top < box.top || top > box.bottom,
  ) ?? [box.left + box.width * half, box.top + box.height * half]
  return { left: toLeft, top: toTop, step: room - scrollY >= 1 ? step : -step, from: scrollY }
}

const scrollBackInPage = (top: number): void => {
  globalThis.scrollTo({ top, behavior: 'instant' })
}

/**
 * Turn the wheel over the backdrop of the open modal dialog, and report a page that scrolls behind it.
 * @param page the page, settled with the dialog open.
 * @param place where the dialog is open.
 * @param dialog the dialog's selector and its opener, whose exemptions excuse the finding.
 * @param dialog.selector the selector.
 * @param dialog.opener the opener.
 * @param carry how a finding is judged against the opener's exemptions.
 * @returns the visit carrying the finding.
 */
export const dialogScrollVisit = async (
  page: Page,
  place: FindingPlace,
  { selector, opener }: { readonly selector: string; readonly opener: TargetFacts | undefined },
  carry: CarryFinding,
): Promise<Visit> => {
  const plan: WheelPlan | undefined = await page.evaluate(wheelPlanInPage, [selector, WHEEL_STEP] as const)
  if (plan === undefined) {
    return EMPTY_VISIT
  }
  await page.mouse.move(plan.left, plan.top)
  await page.mouse.wheel(0, plan.step)
  const hasMoved: boolean = await isMetInPage(page, `Math.abs(scrollY - ${String(plan.from)}) >= 1`, SCROLL_WAIT_MS)
  if (!hasMoved) {
    return EMPTY_VISIT
  }
  await page.evaluate(scrollBackInPage, plan.from)
  return carry(
    findingAt(
      place,
      DIALOG_SCROLL_RULE,
      `${opener?.label ?? 'a dialog opener'}: the page scrolls behind the open dialog; set overflow: hidden on html ` +
        'while a modal dialog is open, as html:has(dialog:modal) can',
    ),
    opener,
  )
}
