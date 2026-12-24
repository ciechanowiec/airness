// Hovering each control of a page: whether a pointer reaches it, whether its text still stands out, what it pushes
// aside, and whether what it opens can be closed again.
import type { Locator, Page } from '@playwright/test'
import { type TargetFacts, targetFacts } from '#src/browser/layout/layout'
import { classifyHitTarget, type HitTargetClassification, type HitTargetProbe } from '#src/browser/scan/a11y-hit-target'
import { axeElementFindings } from '#src/browser/scan/axe-probe'
import { contrastRules } from '#src/browser/scan/axe-rules'
import { type BrowserFinding, type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { settleForScan } from '#src/browser/settle'
import { onFreshStack } from '#src/browser/sweep/fresh-stack'
import { hitTargetInPage } from '#src/browser/sweep/interaction/sweep-hit-target'
import type { CarryFinding } from '#src/browser/sweep/interaction/sweep-pointer-only'
import { type DomElement, EMPTY_VISIT, merged, PROBE_ATTRIBUTE, type Visit } from '#src/browser/sweep/sweep-shared'
import { projectSettings } from '#src/project-settings'
import { HOVER_POPUP_RULE, rememberShown, undismissedPopup } from './hover-popup.js'
import { HOVER_SHIFT_RULE, movedBeside, watchShift } from './hover-shift.js'

/** The rules a hovered control is judged by beside contrast and reach. */
export const HOVER_RULES: readonly string[] = [HOVER_SHIFT_RULE, HOVER_POPUP_RULE]

const PROBE_SELECTOR: string = `[${PROBE_ATTRIBUTE}]`

// The contrast rules a hovered control is probed with, at the level the project holds text to.
const CONTRAST_RULES: readonly string[] = contrastRules(projectSettings.accessibilityContrast)

/** One control to hover, and how a finding on it is judged. */
interface HoverProbe {
  readonly page: Page
  readonly control: Locator
  readonly carry: CarryFinding
}

const POINTER_ACTION_TIMEOUT_MS: number = 5000

const probeHitTarget = async (control: Locator): Promise<HitTargetProbe> => {
  await control.scrollIntoViewIfNeeded({ timeout: POINTER_ACTION_TIMEOUT_MS })
  return await control.evaluate(hitTargetInPage)
}

const markProbe = async (control: Locator, isMarked: boolean): Promise<void> => {
  await control.evaluate(
    (element: DomElement, [name, marked]: readonly [string, boolean]): void => {
      element.toggleAttribute(name, marked)
    },
    [PROBE_ATTRIBUTE, isMarked] as const,
  )
}

// What only a control under the pointer shows: whether it pushes its neighbours, and whether what it opened over other
// text closes on Escape, which is pressed last, once everything else about the hovered page has been read.
const hoverAnswers = async (
  { page, control, carry }: HoverProbe,
  place: FindingPlace,
  facts: TargetFacts | undefined,
): Promise<readonly Visit[]> => {
  const label: string = facts?.label ?? 'a control'
  const moved: string = await movedBeside(control)
  const popup: string = await undismissedPopup(page, PROBE_SELECTOR)
  return [
    ...(moved === ''
      ? []
      : [
          carry(
            findingAt(
              place,
              HOVER_SHIFT_RULE,
              `${label} pushes ${moved} when pointed at; keep its size, with a border that is there and transparent at ` +
                'rest, or move it by a transform',
            ),
            facts,
          ),
        ]),
    ...(popup === ''
      ? []
      : [
          carry(
            findingAt(
              place,
              HOVER_POPUP_RULE,
              `${label} opens "${popup}" over other text when pointed at, and Escape does not close it`,
            ),
            facts,
          ),
        ]),
  ]
}

const hoverControl = async (probe: HoverProbe, place: FindingPlace): Promise<Visit> => {
  const { page, control, carry }: HoverProbe = probe
  const reach: HitTargetClassification = classifyHitTarget(await probeHitTarget(control))
  await markProbe(control, true)
  const facts: TargetFacts | undefined = await targetFacts(page, PROBE_SELECTOR)
  if (reach.verdict === 'obscured') {
    await markProbe(control, false)
    return carry(
      findingAt(place, 'obscured', `${facts?.label ?? 'a control'} cannot be reached by a pointer: ${reach.reason}`),
      facts,
    )
  }
  if (reach.verdict !== 'hoverable') {
    await markProbe(control, false)
    return EMPTY_VISIT
  }
  await rememberShown(page)
  await watchShift(page)
  await control.hover({ timeout: POINTER_ACTION_TIMEOUT_MS })
  await settleForScan(page)
  const hoverPlace: FindingPlace = { ...place, state: 'hover' }
  const contrast: readonly BrowserFinding[] = await axeElementFindings(page, hoverPlace, PROBE_SELECTOR, CONTRAST_RULES)
  const answers: readonly Visit[] = await hoverAnswers(probe, hoverPlace, facts)
  await markProbe(control, false)
  return merged([{ ...EMPTY_VISIT, findings: contrast }, ...answers])
}

/**
 * Hover each control in turn, each on a stack of its own: the step of every later control awaits the one before it, and
 * would add its frame to each call the control makes.
 * @param page the page, held still.
 * @param controls the controls.
 * @param place where the page is loaded.
 * @param carry how a finding is judged against the exemptions of its control.
 * @returns one visit per control.
 */
export const hoverEach = async (
  page: Page,
  controls: readonly Locator[],
  place: FindingPlace,
  carry: CarryFinding,
): Promise<readonly Visit[]> =>
  await controls.reduce(
    async (earlier: Promise<readonly Visit[]>, control: Locator): Promise<readonly Visit[]> => [
      ...(await earlier),
      await onFreshStack(async (): Promise<Visit> => await hoverControl({ page, control, carry }, place)),
    ],
    Promise.resolve<readonly Visit[]>([]),
  )
