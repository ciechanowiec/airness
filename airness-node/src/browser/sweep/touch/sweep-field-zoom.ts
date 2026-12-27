// The touch pass's reading of every field's text size (rule `field-zoom`), before anything on the page is tapped.
//
// The context emulates a touch phone, so a style that asks for a coarse pointer or a narrow window is the one
// measured. What only Safari on iOS applies is switched on for the reading: component libraries such as daisyUI raise
// a field's text to 16px where `@supports (-webkit-touch-callout: none)` holds, the usual test for that browser,
// often only while the field has focus. Each such condition is replaced by one every browser meets, and each field is
// measured while it is focused, which is when Safari decides. The reading therefore changes the page, and the pass
// loads it afresh before it taps. `field-zoom-policy` decides the verdict.
import type { Page } from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { carried } from '#src/browser/sweep/interaction/sweep-interaction'
import { type DomDocument, merged, type Visit } from '#src/browser/sweep/sweep-shared'
import { FIELD_ZOOM_RULE, fieldZoomDefect, type ZoomFacts } from './field-zoom-policy.js'

/** A stylesheet, or a rule that groups others. */
interface RuleList {
  readonly cssRules: ArrayLike<GroupingRule>
  readonly insertRule: (text: string, index: number) => number
  readonly deleteRule: (index: number) => void
}

/** A rule, with the rules inside it where it groups any. */
interface GroupingRule extends Partial<RuleList> {
  readonly cssText: string
  readonly conditionText?: string
}

// The browser surface the page functions below touch, declared for the reason `settle.ts` records.
declare const document: DomDocument & {
  readonly styleSheets: ArrayLike<RuleList>
  readonly adoptedStyleSheets: readonly RuleList[]
}

/** The attribute naming, for one reading, each rendered field by its place among them. */
const FIELD_ATTRIBUTE: string = 'data-airness-zoom'

// Replaces every condition only Safari on iOS meets by one every browser meets, wherever the rule stands, so its
// layer, its media query and its place in the order stay what they were.
const applySafariStylesInPage = (): void => {
  const safari: RegExp = /\(\s*-webkit-touch-callout\s*:\s*none\s*\)/giu
  const apply = (list: Partial<RuleList>, rules: readonly GroupingRule[]): void => {
    for (const [index, rule] of rules.entries()) {
      if (rule.conditionText?.includes('-webkit-touch-callout') === true) {
        list.deleteRule?.(index)
        list.insertRule?.(rule.cssText.replaceAll(safari, '(display: block)'), index)
      } else {
        apply(rule, Array.from(rule.cssRules ?? []))
      }
    }
  }
  for (const sheet of [...Array.from(document.styleSheets), ...document.adoptedStyleSheets]) {
    try {
      apply(sheet, Array.from(sheet.cssRules))
    } catch {
      // Another origin's sheet refuses to be read, so what it says of Safari stays unseen.
    }
  }
}

const fieldsInPage = (attribute: string): readonly ZoomFacts[] => {
  const fields: readonly HTMLElement[] = Array.from(document.querySelectorAll('input, select, textarea')).filter(
    (field: Element): field is HTMLElement =>
      field instanceof HTMLElement &&
      !field.matches(':disabled') &&
      field.closest('[inert]') === null &&
      field.checkVisibility(),
  )
  return fields.map((field: HTMLElement, index: number): ZoomFacts => {
    field.setAttribute(attribute, String(index))
    field.focus({ preventScroll: true })
    const fontSize: number = Number(getComputedStyle(field).fontSize.replace('px', ''))
    field.blur()
    return {
      tag: field.tagName.toLowerCase(),
      type: field instanceof HTMLInputElement ? field.type : '',
      fontSize,
    }
  })
}

const defectVisit = async (page: Page, place: FindingPlace, selector: string, defect: string): Promise<Visit> => {
  const facts: TargetFacts | undefined = await targetFacts(page, selector)
  return carried(findingAt(place, FIELD_ZOOM_RULE, `${facts?.label ?? 'a field'} ${defect}`), facts)
}

/** What reading the fields of a page came to. */
export interface FieldReading {
  readonly visit: Visit
  /** Whether the page held a field, whose reading focused it and changed the page's styles. */
  readonly hasFields: boolean
}

/**
 * Judge the text size of every field on the page.
 * @param page the page, on the touch phone, settled and not yet tapped.
 * @param place where findings are made.
 * @returns the visit carrying the findings, and whether the page must be loaded afresh before it is used again.
 */
export const readFieldZoom = async (page: Page, place: FindingPlace): Promise<FieldReading> => {
  if ((await page.locator('input, select, textarea').count()) === 0) {
    return { visit: merged([]), hasFields: false }
  }
  await page.evaluate(applySafariStylesInPage)
  const fields: readonly ZoomFacts[] = await page.evaluate(fieldsInPage, FIELD_ATTRIBUTE)
  const visits: readonly Visit[] = await Promise.all(
    fields.flatMap((facts: ZoomFacts, index: number): readonly Promise<Visit>[] => {
      const defect: string | undefined = fieldZoomDefect(facts)
      return defect === undefined ? [] : [defectVisit(page, place, `[${FIELD_ATTRIBUTE}="${String(index)}"]`, defect)]
    }),
  )
  return { visit: merged(visits), hasFields: true }
}
