// The scan of a page in place, which a project's own specification calls on a state the sweep cannot reach. It runs the
// scanner of the sweep at every required viewport on the one page, resized rather than reloaded.
import type { AxeBuilder } from '@axe-core/playwright'
import { expect, type Page } from '@playwright/test'
import { LAYOUT_SCAN_VIEWPORTS } from '#src/browser/layout/layout'
import { LAYOUT_RULES } from '#src/browser/layout/layout-defects'
import { type DeclaredExemption, staleExemptions, type UsedExemption } from './browser-exemptions.js'
import {
  type BrowserFinding,
  distinctFindings,
  type FindingPlace,
  findingLine,
  type Viewport,
} from './browser-findings.js'
import { RESTING_ELEMENT_RULES } from './browser-rules.js'
import { hasMarkedLayerView, unmarkLayerView, VIEW_ROOT_SELECTOR } from './browser-scope.js'
import { NOTHING_SCANNED, outerScan, type PageScan } from './outer-scan.js'
import { choosePictures } from './picture-choice.js'
import {
  axeFindings,
  engineOf,
  isStressViewport,
  judgeRestingPlace,
  locationOf,
  type PlaceScan,
  settleFindings,
} from './scanner.js'

/** Every rule the resting scan applies to elements, for judging which exemptions are stale. */
const RESTING_RULES: readonly string[] = [...LAYOUT_RULES, ...RESTING_ELEMENT_RULES]

const placeOf = (page: Page, viewport: Viewport, state: string): FindingPlace => ({
  location: locationOf(page),
  state,
  engine: engineOf(page),
  viewport,
})

/**
 * Scan a page in place at every required viewport, then restore its viewport.
 *
 * What a project's own specification calls on a state the sweep cannot reach. The page is resized
 * rather than reloaded, so the state the specification drove it into is what is judged. A trusted stack
 * layer may identify the view's content roots, leaving its framework's frame outside that scan.
 * @param page the page, on the route and in the state to judge.
 * @param shouldRunAxe whether to run axe as well, at the phone and desktop viewports.
 * @returns every finding, stale exemptions included.
 */
export const scanPageInPlace = async (page: Page, shouldRunAxe: boolean): Promise<readonly BrowserFinding[]> => {
  const isView: boolean = await hasMarkedLayerView(page)
  try {
    return await scanMarkedPage(page, shouldRunAxe, isView)
  } finally {
    await unmarkLayerView(page)
  }
}

const scanMarkedPage = async (
  page: Page,
  shouldRunAxe: boolean,
  isView: boolean,
): Promise<readonly BrowserFinding[]> => {
  const original: Viewport | null = page.viewportSize()
  const scans: readonly PageScan[] = await LAYOUT_SCAN_VIEWPORTS.reduce(
    async (earlier: Promise<readonly PageScan[]>, viewport: Viewport): Promise<readonly PageScan[]> => {
      const done: readonly PageScan[] = await earlier
      await page.setViewportSize(viewport)
      await choosePictures(page, engineOf(page))
      const place: FindingPlace = placeOf(page, viewport, 'resting')
      const unsettled: readonly BrowserFinding[] = await settleFindings(page, place)
      const judged: PlaceScan = await judgeRestingPlace(page, place)
      const axe: readonly BrowserFinding[] =
        shouldRunAxe && isStressViewport(viewport)
          ? await axeFindings(
              page,
              place,
              (builder: AxeBuilder): AxeBuilder => (isView ? builder.include(VIEW_ROOT_SELECTOR) : builder),
            )
          : []
      const outer: PageScan = shouldRunAxe ? await outerScan(page, place, isView) : NOTHING_SCANNED
      return [
        ...done,
        {
          findings: [...unsettled, ...judged.findings, ...axe, ...outer.findings],
          used: [...judged.used, ...outer.used],
          declared: judged.declared,
        },
      ]
    },
    Promise.resolve<readonly PageScan[]>([]),
  )
  if (original !== null) {
    await page.setViewportSize(original)
  }
  return distinctFindings([
    ...scans.flatMap((scan: PageScan): readonly BrowserFinding[] => scan.findings),
    ...staleExemptions(
      scans.flatMap((scan: PageScan): readonly DeclaredExemption[] => scan.declared),
      scans.flatMap((scan: PageScan): readonly UsedExemption[] => scan.used),
      RESTING_RULES,
      engineOf(page),
    ),
  ])
}

/**
 * Measure the page as it stands at every required viewport, and report what is wrong with its layout,
 * text and media.
 *
 * The page is resized in place rather than reloaded, so whatever state a spec drove it into - a
 * signed-in view, an open dialog - is what gets measured. Its viewport is restored afterwards.
 * @param page the page to measure, already on the route and in the state to judge.
 * @returns one line per defect, empty when there is none.
 */
export const layoutDefectsOf = async (page: Page): Promise<readonly string[]> => {
  const findings: readonly BrowserFinding[] = await scanPageInPlace(page, false)
  return findings.map((finding: BrowserFinding): string => findingLine(finding))
}

/**
 * Fail the calling test when the page has a layout, text or media defect at any required viewport.
 *
 * Call it in a project's own specification for a page the sweep cannot reach - one behind a sign-in,
 * or one whose address exists only once a record does - after driving the page into the state to judge.
 * @param page the page to measure.
 * @returns nothing; it fails the test with one line per defect.
 */
export const expectNoLayoutDefects = async (page: Page): Promise<void> => {
  expect(await layoutDefectsOf(page), `layout defects on ${locationOf(page)}`).toEqual([])
}
