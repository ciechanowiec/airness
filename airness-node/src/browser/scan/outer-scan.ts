// What the two rules that turn on a width of its own say beyond the baseline: the contrast of text over a picture on a
// narrower phone, and the slot of a picture on a wider desktop.
//
// A picture behind a heading is cropped to the window and the heading moves with it, so a letter can come to lie on a
// pale patch a few pixels below the phone the page is judged at. A `sizes` of `100vw` on a picture its container stops
// at 1280 pixels is right at the widest baseline and wrong on every wider window. Every other rule sees the same at both
// widths as at the baseline, or is judged between them by the width sweep, so only these two are asked there, of the page
// as it stands, resized: a whole visit at two more widths would cost every page two more loads.
import type { AxeBuilder } from '@axe-core/playwright'
import type { Page } from '@playwright/test'
import { measurePage } from '#src/browser/layout/layout'
import type { LayoutSnapshot } from '#src/browser/layout/layout-snapshot'
import {
  applyExemptions,
  type CandidateFinding,
  type DeclaredExemption,
  type ExemptedFindings,
  type UsedExemption,
} from './browser-exemptions.js'
import type { BrowserFinding, FindingPlace, Viewport } from './browser-findings.js'
import { restingCandidates } from './browser-rules.js'
import { VIEW_ROOT_SELECTOR } from './browser-scope.js'
import { NARROW_PHONE, outerViewportOf, WIDE_DESKTOP } from './browser-viewports.js'
import { choosePictures } from './picture-choice.js'
import { axeFindings, settleFindings } from './scanner.js'
import { TEXT_CONTRAST_RULE } from './text-contrast-policy.js'

/** The findings of every place one page was scanned at, with the exemptions they used and declared. */
export interface PageScan {
  readonly findings: readonly BrowserFinding[]
  readonly used: readonly UsedExemption[]
  readonly declared: readonly DeclaredExemption[]
}

/** A scan that found nothing and used no exemption. */
export const NOTHING_SCANNED: PageScan = { findings: [], used: [], declared: [] }

const CONTRAST_RULE: string = 'color-contrast'
const SIZES_RULE: string = 'image-sizes'

// The browser surface the page function touches, declared for the reason `settle.ts` records.
declare const document: { readonly querySelector: (selectors: string) => object | null }

const hasSizedPictureInPage = (): boolean => document.querySelector('img[srcset], picture > source[srcset]') !== null

const resized = async (page: Page, place: FindingPlace, viewport: Viewport): Promise<readonly BrowserFinding[]> => {
  await page.setViewportSize(viewport)
  await choosePictures(page, place.engine)
  return await settleFindings(page, place)
}

// What axe itself decides of a colour on a colour does not turn on the width, so only what the pixels decide is kept.
const narrowScan = async (page: Page, place: FindingPlace, isView: boolean): Promise<PageScan> => {
  const unsettled: readonly BrowserFinding[] = await resized(page, place, NARROW_PHONE)
  const contrast: readonly BrowserFinding[] = await axeFindings(
    page,
    place,
    (builder: AxeBuilder): AxeBuilder =>
      (isView ? builder.include(VIEW_ROOT_SELECTOR) : builder).withRules([CONTRAST_RULE]),
  )
  return {
    ...NOTHING_SCANNED,
    findings: [
      ...unsettled,
      ...contrast.filter((finding: BrowserFinding): boolean => finding.rule === TEXT_CONTRAST_RULE),
    ],
  }
}

const wideScan = async (page: Page, place: FindingPlace): Promise<PageScan> => {
  if (!(await page.evaluate(hasSizedPictureInPage))) {
    return NOTHING_SCANNED
  }
  const unsettled: readonly BrowserFinding[] = await resized(page, place, WIDE_DESKTOP)
  const snapshot: LayoutSnapshot = await measurePage(page, place.location)
  const judged: ExemptedFindings = applyExemptions(
    snapshot,
    place,
    restingCandidates(snapshot).filter((candidate: CandidateFinding): boolean => candidate.rule === SIZES_RULE),
  )
  return { findings: [...unsettled, ...judged.findings], used: judged.used, declared: [] }
}

/**
 * Judge a page beyond the baseline viewport it was just judged at: on a narrower phone after the phone, and on a wider
 * desktop after the desktop. The page keeps that size.
 * @param page the page, judged at the place's viewport.
 * @param place where it is.
 * @param isView whether only the marked roots of a layer's view are judged.
 * @returns what the two rules found there, nothing after any other viewport.
 */
export const outerScan = async (page: Page, place: FindingPlace, isView: boolean): Promise<PageScan> => {
  const outer: Viewport | undefined = outerViewportOf(place.viewport)
  if (outer === undefined) {
    return NOTHING_SCANNED
  }
  const beyond: FindingPlace = { ...place, viewport: outer }
  return outer === NARROW_PHONE ? await narrowScan(page, beyond, isView) : await wideScan(page, beyond)
}
