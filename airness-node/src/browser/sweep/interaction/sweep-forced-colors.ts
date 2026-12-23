// Whether a focus indicator survives the contrast themes of an operating system (rule `focus-forced-colors`).
//
// Windows High Contrast and its like replace a page's colours with the reader's own and drop every shadow, so a ring
// drawn by `box-shadow` alone, or a focus told by a change of background, is gone just for the readers who need it
// most. An outline is kept, a transparent one included, which such a theme paints. So only a control whose own box
// draws no outline as it is focused is shot again, with forced colours emulated, and one nothing then changes on fails.
import type { Page } from '@playwright/test'
import type { TargetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import type { FocusArea } from '#src/browser/scan/browser-rules'
import { type FocusVerdict, judgeFocusIndicator } from '#src/browser/scan/focus-region'
import { type DomDocument, type DomElement, EMPTY_VISIT, type Visit } from '#src/browser/sweep/sweep-shared'
import type { CarryFinding } from './sweep-pointer-only.js'

/** The rule a focus indicator a contrast theme removes is reported under. */
export const FORCED_COLORS_RULE: string = 'focus-forced-colors'

declare const document: DomDocument

const HOLDER_ATTRIBUTE: string = 'data-airness-forced-focus'

const hasOutlineInPage = (): boolean => {
  const active: DomElement | null = document.activeElement
  if (active === null) {
    return true
  }
  const { outlineStyle, outlineWidth }: CSSStyleDeclaration = globalThis.getComputedStyle(active)
  return outlineStyle !== 'none' && Number(outlineWidth.replace('px', '')) >= 1
}

const holdInPage = (attribute: string): void => {
  document.activeElement?.setAttribute(attribute, '')
}

const refocusInPage = (attribute: string): void => {
  const held: HTMLElement | null = document.querySelector<HTMLElement>(`[${CSS.escape(attribute)}]`)
  held?.focus({ preventScroll: true, focusVisible: true })
}

const releaseInPage = (attribute: string): void => {
  document.querySelector(`[${CSS.escape(attribute)}]`)?.removeAttribute(attribute)
}

/** A control's focus indicator, as judged. */
export interface JudgedFocus {
  /** How it shows in the page's own colours. */
  readonly verdict: FocusVerdict
  /** The finding under forced colours, if any. */
  readonly forced: Visit
}

/**
 * Judge a control's focus indicator, and where it shows only by what a contrast theme removes, judge it again under one.
 * @param page the page, held still, with the control focused by the keyboard.
 * @param place where the control is focused.
 * @param target the control and the area its indicator must reach.
 * @param target.facts the control and the exemptions above it.
 * @param target.area the area.
 * @param carry how a finding is judged against the control's exemptions.
 * @returns the verdict in the page's own colours, and the visit carrying the finding under forced ones.
 */
export const judgedFocus = async (
  page: Page,
  place: FindingPlace,
  { facts, area }: { readonly facts: TargetFacts; readonly area: FocusArea },
  carry: CarryFinding,
): Promise<JudgedFocus> => {
  const isOutlined: boolean = await page.evaluate(hasOutlineInPage)
  await page.evaluate(holdInPage, HOLDER_ATTRIBUTE)
  const verdict: FocusVerdict = await judgeFocusIndicator(page, area)
  if (isOutlined || verdict === 'unchanged' || verdict === 'out of view') {
    await page.evaluate(releaseInPage, HOLDER_ATTRIBUTE)
    return { verdict, forced: EMPTY_VISIT }
  }
  await page.emulateMedia({ forcedColors: 'active' })
  await page.evaluate(refocusInPage, HOLDER_ATTRIBUTE)
  const underTheme: FocusVerdict = await judgeFocusIndicator(page, area)
  await page.emulateMedia({ forcedColors: null })
  await page.evaluate(releaseInPage, HOLDER_ATTRIBUTE)
  return {
    verdict,
    forced:
      underTheme === 'unchanged'
        ? carry(
            findingAt(
              place,
              FORCED_COLORS_RULE,
              `${facts.label} shows its focus only by a shadow or a colour, which a contrast theme removes; add ` +
                'outline: 2px solid transparent, which such a theme paints',
            ),
            facts,
          )
        : EMPTY_VISIT,
  }
}
