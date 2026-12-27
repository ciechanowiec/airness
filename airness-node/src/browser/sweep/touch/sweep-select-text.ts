// The touch pass's reading of the room every select has for the option it shows (rule `select-clipped`), before
// anything on the page is tapped.
//
// The browser draws that text inside its own control, where no script can measure it, so each select is asked for its
// natural width instead, while it holds the option it shows and no other. Every width is read before the first select
// is stretched, since one that grows moves its neighbours. The options are put back, and the styles are not: the pass
// loads the page afresh before it taps. `select-text-policy` decides the verdict.
import type { Page } from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { carried } from '#src/browser/sweep/interaction/sweep-interaction'
import { merged, type Visit } from '#src/browser/sweep/sweep-shared'
import { SELECT_CLIPPED_RULE, type SelectFacts, selectTextDefect } from './select-text-policy.js'

/** The attribute naming, for one reading, each judged select by its place among them. */
const SELECT_ATTRIBUTE: string = 'data-airness-select'

// Marks every select that shows its option as text on one line, each with its place among them.
//
// Whether a reader sees one is asked of the browser, at the middle of the select: one in a box that cuts it to nothing,
// or clipped away, is not drawn there, whatever lies over it. A native select also stands transparent, or without its
// text, beneath a control that shows the choice in its place. One of `appearance: base-select` is drawn by its own
// button where it holds one, and wraps its text unless told not to, so only one that does neither is judged.
const markSelectsInPage = (attribute: string): void => {
  const halves: number = 2
  const faint: number = 0.1
  const base: string = 'base-select'
  const selector: string = 'select:not(:disabled, [multiple], [inert], [inert] *)'
  const isDrawn = (select: HTMLSelectElement): boolean => {
    select.scrollIntoView({ block: 'center', inline: 'nearest', behavior: 'instant' })
    const box: DOMRect = select.getBoundingClientRect()
    return document.elementsFromPoint(box.left + box.width / halves, box.top + box.height / halves).includes(select)
  }
  const isShowingText = (style: CSSStyleDeclaration): boolean =>
    Number(style.opacity) > faint &&
    style.textIndent === '0px' &&
    !/^rgba\(.*, 0\)$|\/ 0\)$/u.test(style.getPropertyValue('-webkit-text-fill-color'))
  const isOneLine = (select: HTMLSelectElement, style: CSSStyleDeclaration): boolean =>
    style.appearance !== base ||
    (style.getPropertyValue('text-wrap-mode') === 'nowrap' && select.querySelector(':scope > button') === null)
  const isHoldingOne = (select: HTMLSelectElement): boolean =>
    select.matches(selector) &&
    select.size <= 1 &&
    Array.from(select.selectedOptions).some((chosen: HTMLOptionElement): boolean => chosen.label.trim() !== '')
  const judged: readonly HTMLSelectElement[] = Array.from(document.querySelectorAll('select')).filter(
    (select: HTMLSelectElement): boolean =>
      isHoldingOne(select) &&
      select.checkVisibility({ opacityProperty: true, visibilityProperty: true }) &&
      isShowingText(getComputedStyle(select)) &&
      isOneLine(select, getComputedStyle(select)) &&
      isDrawn(select),
  )
  for (const [index, select] of judged.entries()) {
    select.setAttribute(attribute, String(index))
  }
}

// What each marked select shows, its width, and the width the page has for it: that of the innermost box that still
// fills the one around it. A column, a cell or a capped box further in can be widened, the margins of the page cannot.
const widthsInPage = (attribute: string): readonly Omit<SelectFacts, 'needed'>[] => {
  const unit: string = 'px'
  const pixelsOf = (style: CSSStyleDeclaration, property: string): number =>
    Number(style.getPropertyValue(property).replace(unit, ''))
  const roomWithin = (box: Element | null): { readonly width: number; readonly isFilled: boolean } => {
    if (box === null) {
      return { width: document.documentElement.clientWidth, isFilled: true }
    }
    const around: { readonly width: number; readonly isFilled: boolean } = roomWithin(box.parentElement)
    const style: CSSStyleDeclaration = getComputedStyle(box)
    if (!around.isFilled || ['inline', 'contents'].includes(style.display)) {
      return around
    }
    const outer: number =
      box.getBoundingClientRect().width + pixelsOf(style, 'margin-left') + pixelsOf(style, 'margin-right')
    const inner: number = box.clientWidth - pixelsOf(style, 'padding-left') - pixelsOf(style, 'padding-right')
    return outer < around.width - 1
      ? { width: around.width, isFilled: false }
      : { width: Math.min(around.width, inner), isFilled: true }
  }
  return Array.from(
    document.querySelectorAll<HTMLSelectElement>(`select[${CSS.escape(attribute)}]`),
    (select: HTMLSelectElement): Omit<SelectFacts, 'needed'> => ({
      text: (select.selectedOptions[0]?.label ?? '').trim(),
      width: pixelsOf(getComputedStyle(select), 'width'),
      room: roomWithin(select.parentElement).width,
    }),
  )
}

// The width each marked select takes when it holds the option it shows and no other.
const neededInPage = (attribute: string): readonly number[] =>
  Array.from(
    document.querySelectorAll<HTMLSelectElement>(`select[${CSS.escape(attribute)}]`),
    (select: HTMLSelectElement): number => {
      const held: readonly ChildNode[] = Array.from(select.childNodes)
      const at: number = select.selectedIndex
      for (const [property, value] of [
        ['transition', 'none'],
        ['flex', 'none'],
        ['min-width', '0'],
        ['max-width', 'none'],
        ['width', 'max-content'],
      ] as const) {
        select.style.setProperty(property, value, 'important')
      }
      select.replaceChildren(
        ...Array.from(select.selectedOptions, (chosen: HTMLOptionElement) => chosen.cloneNode(true)),
      )
      // A disabled option is chosen by nobody on its own, and the select would show nothing.
      Reflect.set(select, 'selectedIndex', 0)
      const needed: number = Number(getComputedStyle(select).width.replace('px', ''))
      select.replaceChildren(...held)
      Reflect.set(select, 'selectedIndex', at)
      return needed
    },
  )

const defectVisit = async (page: Page, place: FindingPlace, selector: string, defect: string): Promise<Visit> => {
  const facts: TargetFacts | undefined = await targetFacts(page, selector)
  return carried(findingAt(place, SELECT_CLIPPED_RULE, `${facts?.label ?? 'a select'} ${defect}`), facts)
}

/**
 * Judge the room every select on the page has for the option it shows.
 * @param page the page, on the touch phone, settled and not yet tapped, with the styles of Safari on iOS applied.
 * @param place where findings are made.
 * @returns the visit carrying the findings; the page must be loaded afresh before it is used again.
 */
export const readSelectText = async (page: Page, place: FindingPlace): Promise<Visit> => {
  await page.evaluate(markSelectsInPage, SELECT_ATTRIBUTE)
  const widths: readonly Omit<SelectFacts, 'needed'>[] = await page.evaluate(widthsInPage, SELECT_ATTRIBUTE)
  const needed: readonly number[] = await page.evaluate(neededInPage, SELECT_ATTRIBUTE)
  const visits: readonly Visit[] = await Promise.all(
    widths.flatMap((facts: Omit<SelectFacts, 'needed'>, index: number): readonly Promise<Visit>[] => {
      const defect: string | undefined = selectTextDefect({ ...facts, needed: needed[index] ?? 0 })
      return defect === undefined ? [] : [defectVisit(page, place, `[${SELECT_ATTRIBUTE}="${String(index)}"]`, defect)]
    }),
  )
  return merged(visits)
}
