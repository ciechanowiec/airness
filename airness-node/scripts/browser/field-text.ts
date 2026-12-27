// The rule over a field's label, measured and judged as the sweep's resting scan does, finds each planted defect and
// stays silent on each look-alike in every pinned engine, and so does the rule over the option a select shows, read as
// the touch pass reads it on its phone in Chromium.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import { FIELD_STYLES, LABEL_CASES, SELECT_CASES } from '#browser/field-text-cases'
import type { Page } from '#browser/pinned-server'
import { expectPlanted, PINNED_ENGINES, type Reported } from '#browser/planted-cases'
import { measurePage } from '#harness/browser/layout/layout'
import type { CandidateFinding } from '#harness/browser/scan/browser-exemptions'
import type { FindingPlace } from '#harness/browser/scan/browser-findings'
import { restingCandidates } from '#harness/browser/scan/browser-rules'
import { PHONE } from '#harness/browser/scan/browser-viewports'
import type { Visit } from '#harness/browser/sweep/sweep-shared'
import { readSelectText } from '#harness/browser/sweep/touch/sweep-select-text'

const TOUCH_ENGINE: string = 'chromium'

const documentOf = (body: string): string =>
  '<!doctype html><html lang="en"><head><title>Form</title><meta name="viewport" content="width=device-width">' +
  `<style>${FIELD_STYLES}</style></head><body><main>${body}</main></body></html>`

const judgeLabels = async (page: Page): Promise<readonly Reported[]> =>
  restingCandidates(await measurePage(page, '/form')).filter(
    (candidate: CandidateFinding): boolean => candidate.rule === 'field-label',
  )

const PLACE: FindingPlace = { location: '/form', state: 'touch', engine: TOUCH_ENGINE, viewport: PHONE }

const judgeSelects = async (page: Page): Promise<readonly Reported[]> => {
  const { findings }: Visit = await readSelectText(page, PLACE)
  return findings
}

await expectPlanted('field-text', [
  {
    cases: LABEL_CASES,
    engines: PINNED_ENGINES,
    page: { viewport: PHONE, deviceScaleFactor: 1 },
    documentOf,
    judge: judgeLabels,
  },
  {
    cases: SELECT_CASES,
    engines: [TOUCH_ENGINE],
    page: { viewport: PHONE, hasTouch: true, isMobile: true },
    documentOf,
    judge: judgeSelects,
  },
])
