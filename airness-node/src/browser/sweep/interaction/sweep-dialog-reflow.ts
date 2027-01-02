// The sweep's dialog reflow pass: each dialog a disclosure opens, held open while the width sweep resizes the
// page across the whole range and while the text stresses apply, judged by the reflow rules for what lies
// inside it.
//
// The disclosure pass judges an open dialog at the phone and the desktop widths alone, so a dialog that breaks
// between them, or only once its text is spaced or enlarged, is found here. Each dialog is opened on a page loaded
// afresh, because a stress cannot be taken back, and the page beneath it is judged at rest by the reflow passes,
// so only a defect that names an element inside the dialog is its own.
import { type Page, test } from '@playwright/test'
import { REFLOW_RULES } from '#src/browser/layout/layout-defects'
import type { BrowserFinding, FindingPlace, Viewport } from '#src/browser/scan/browser-findings'
import { STRESS_VIEWPORTS } from '#src/browser/scan/browser-viewports'
import { settleForScan } from '#src/browser/settle'
import {
  armBudget,
  type Budget,
  CHROME,
  DESKTOP,
  DISCLOSURE_ATTRIBUTE,
  type Discovery,
  type DomElement,
  EMPTY_VISIT,
  finishPass,
  healthOf,
  isChromium,
  itemLabel,
  loadLocation,
  locationOfItem,
  merged,
  type PageStep,
  type PlaceItem,
  passUnits,
  placeAt,
  preparePage,
  readDiscovery,
  type Shard,
  type ShardVisits,
  type SweepLocation,
  sampledLocations,
  shardLocations,
  type Visit,
  visitAll,
} from '#src/browser/sweep/sweep-shared'
import {
  chunkUnits,
  type DialogChunk,
  dialogChunksOf,
  isChromeChunk,
  isChunkDisclosure,
} from './dialog-reflow-policy.js'
import { isOpenedDialogShown } from './sweep-dialogs.js'
import { DISCLOSURES, markDisclosuresInPage } from './sweep-disclosure-controls.js'
import { type ClickedDialog, clickOpenDialog } from './sweep-disclosures.js'
import { type ReflowScope, type StressMode, stressOpenPage, sweepOpenPage } from './sweep-reflow.js'

/** The rules this pass judges a dialog by: the reflow rules across the widths, and the two text stresses. */
const DIALOG_REFLOW_RULES: readonly string[] = [...REFLOW_RULES, 'text-spacing', 'text-resize']

// The stresses a dialog is held to at a viewport, as the text-stress pass holds a page: WCAG 1.4.4 asks for text
// enlarged at a desktop width, where a narrow column is the reflow criterion's question.
const modesAt = (viewport: Viewport): readonly StressMode[] =>
  viewport.width === DESKTOP.width ? ['text-spacing', 'text-resize'] : ['text-spacing']

const selectorOf = (index: number): string => `[${DISCLOSURE_ATTRIBUTE}="${String(index)}"]`

// Loads the place afresh, settled and still, with its disclosures marked. A page renders the same elements in the
// same order on every load at one viewport, so a disclosure's index names the same control on each.
const freshPlace = async (page: Page, item: PlaceItem, place: FindingPlace): Promise<readonly BrowserFinding[]> => {
  const loaded: readonly BrowserFinding[] = await loadLocation(page, item.location, item.viewport, place)
  await settleForScan(page)
  await page.evaluate(markDisclosuresInPage, [DISCLOSURES, DISCLOSURE_ATTRIBUTE] as const)
  return loaded
}

// Whether the disclosure lies in the site chrome, which renders alike on every page and is opened only at the
// first place of the pass at its viewport.
const isInChrome = async (page: Page, index: number): Promise<boolean> =>
  await page
    .locator(selectorOf(index))
    .evaluate((element: DomElement, chrome: string): boolean => element.closest(chrome) !== null, CHROME)

/** One disclosure of a place: where it is, and the place's findings to report under. */
interface DialogPlace {
  readonly page: Page
  readonly item: PlaceItem
  readonly place: FindingPlace
  readonly index: number
}

// Each stress of the viewport, on the place loaded afresh with the dialog opened again.
const stressedDialog = async (at: DialogPlace, scope: ReflowScope): Promise<readonly Visit[]> =>
  await modesAt(at.item.viewport).reduce(
    async (earlier: Promise<readonly Visit[]>, mode: StressMode): Promise<readonly Visit[]> => {
      const visits: readonly Visit[] = await earlier
      const loaded: readonly BrowserFinding[] = await freshPlace(at.page, at.item, at.place)
      const reopened: ClickedDialog | undefined = await clickOpenDialog(at.page, at.index)
      const stressed: Visit = reopened === undefined ? EMPTY_VISIT : await stressOpenPage(at.page, at.item, mode, scope)
      return [...visits, { ...stressed, findings: [...loaded, ...stressed.findings] }]
    },
    Promise.resolve<readonly Visit[]>([]),
  )

// The dialog the disclosure opens on the page as loaded, swept across the widths it stays open at, then stressed.
const judgedDialog = async (at: DialogPlace, isChromeOwner: boolean): Promise<readonly Visit[]> => {
  if (!isChromeOwner && (await isInChrome(at.page, at.index))) {
    return []
  }
  const dialog: ClickedDialog | undefined = await clickOpenDialog(at.page, at.index)
  if (dialog === undefined) {
    return []
  }
  const scope: ReflowScope = {
    dialog: dialog.opener,
    isHeld: async (): Promise<boolean> => await isOpenedDialogShown(at.page),
  }
  return [await sweepOpenPage(at.page, at.item.location, scope), ...(await stressedDialog(at, scope))]
}

const dialogReflowVisit = async (page: Page, item: DialogChunk, isChromeOwner: boolean): Promise<Visit> => {
  const place: FindingPlace = placeAt(page, item.location, item.viewport, 'dialog-reflow')
  const loaded: readonly BrowserFinding[] = await freshPlace(page, item, place)
  const count: number = await page.locator(`[${DISCLOSURE_ATTRIBUTE}]`).count()
  const indices: readonly number[] = Array.from({ length: count }, (_unused: unknown, index: number): number => index)
  const mine: readonly number[] = indices.filter((index: number): boolean => isChunkDisclosure(item, index))
  const judged: readonly Visit[] = await mine.reduce(
    async (earlier: Promise<readonly Visit[]>, index: number, position: number): Promise<readonly Visit[]> => {
      const visits: readonly Visit[] = await earlier
      // The chunk's first disclosure is opened on the page as first loaded; each after it on the page loaded afresh,
      // since the one before may have left a dialog open or the page resized.
      const reloaded: readonly BrowserFinding[] = position === 0 ? [] : await freshPlace(page, item, place)
      const dialog: readonly Visit[] = await judgedDialog({ page, item, place, index }, isChromeOwner)
      return [...visits, { ...EMPTY_VISIT, findings: reloaded }, ...dialog]
    },
    Promise.resolve<readonly Visit[]>([]),
  )
  return merged([{ ...EMPTY_VISIT, findings: loaded }, ...judged, await healthOf(page, place)])
}

const dialogItems = (locations: readonly SweepLocation[]): readonly DialogChunk[] =>
  locations.flatMap((location: SweepLocation): readonly DialogChunk[] =>
    STRESS_VIEWPORTS.flatMap((viewport: Viewport): readonly DialogChunk[] => dialogChunksOf({ location, viewport })),
  )

/**
 * The dialog reflow pass over one page alone, without the dialogs of the page chrome, which the sweep judges on a
 * page it reached.
 * @param location the page.
 * @returns the pass's visits of it, in order.
 */
export const dialogReflowSteps = (location: SweepLocation): readonly PageStep[] =>
  dialogItems([location]).map(
    (item: DialogChunk): PageStep => ({
      pass: 'dialog-reflow',
      units: chunkUnits(item),
      visit: async (page: Page): Promise<Visit> => await dialogReflowVisit(page, item, false),
    }),
  )

/**
 * Open each dialog on one shard of the sampled locations at the phone and the desktop widths, and judge what lies
 * inside it while the width sweep resizes the page across the whole range and while the text stresses apply.
 * @param page the test's page.
 * @param shard the part of the pass this test visits.
 */
export const expectDialogReflow = async (page: Page, shard: Shard): Promise<void> => {
  test.info().skip(!isChromium(page), 'the dialog reflow pass runs in Chromium')
  const discovery: Discovery = readDiscovery(test.info())
  const items: readonly DialogChunk[] = dialogItems(sampledLocations(discovery))
  const budget: Budget = armBudget(page, 'dialog-reflow', shard, passUnits(items, chunkUnits))
  await preparePage(page)
  const { visits, taken }: ShardVisits<DialogChunk> = await visitAll(items, {
    budget,
    unitsOf: chunkUnits,
    labelOf: itemLabel,
    visit: async (item: DialogChunk): Promise<Visit> => await dialogReflowVisit(page, item, isChromeChunk(items, item)),
  })
  finishPass(page, {
    budget,
    pass: 'dialog-reflow',
    visits,
    judgedRules: DIALOG_REFLOW_RULES,
    locations: shardLocations(taken, locationOfItem),
  })
}
