// The rules over the text and controls of table cells, measured and judged as the sweep's resting scan does, find each
// planted defect and stay silent on each look-alike in every pinned engine.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present.
import type { Page } from '#browser/pinned-server'
import { expectPlanted, PINNED_ENGINES, type PlantedCase, type Reported } from '#browser/planted-cases'
import { TABLE_CASES, TABLE_STYLES } from '#browser/table-text-cases'
import { measurePage } from '#harness/browser/layout/layout'
import { reflowCandidates } from '#harness/browser/layout/layout-defects'
import type { LayoutSnapshot } from '#harness/browser/layout/layout-snapshot'
import type { CandidateFinding } from '#harness/browser/scan/browser-exemptions'
import { restingCandidates } from '#harness/browser/scan/browser-rules'
import { PHONE } from '#harness/browser/scan/browser-viewports'

const documentOf = (body: string): string =>
  `<!doctype html><html lang="en"><head><title>Table</title><style>${TABLE_STYLES}</style></head>` +
  `<body><main>${body}</main></body></html>`

const JUDGED: ReadonlySet<string> = new Set<string>(TABLE_CASES.flatMap((each: PlantedCase) => each.rules))

const judge = async (page: Page): Promise<readonly Reported[]> => {
  const measured: LayoutSnapshot = await measurePage(page, '/table')
  return [...restingCandidates(measured), ...reflowCandidates(measured)].filter(
    (candidate: CandidateFinding): boolean => JUDGED.has(candidate.rule),
  )
}

await expectPlanted('table-text', [
  { cases: TABLE_CASES, engines: PINNED_ENGINES, page: { viewport: PHONE, deviceScaleFactor: 1 }, documentOf, judge },
])
