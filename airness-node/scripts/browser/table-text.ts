// The rules over the text and controls of table cells, measured and judged as the sweep's resting scan does, find each
// planted defect and stay silent on each look-alike in every pinned engine.
//
// Run from this module after `pnpm run build`, with the pinned Playwright image present. Named cases alone run when
// their names, or parts of them, are given as arguments.
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import { TABLE_CASES, TABLE_STYLES, type TableCase } from '#browser/table-text-cases'
import { measurePage } from '#harness/browser/layout/layout'
import { reflowCandidates } from '#harness/browser/layout/layout-defects'
import type { LayoutSnapshot } from '#harness/browser/layout/layout-snapshot'
import type { CandidateFinding } from '#harness/browser/scan/browser-exemptions'
import { restingCandidates } from '#harness/browser/scan/browser-rules'

const ENGINES: readonly string[] = ['chromium', 'firefox', 'webkit']
const VIEWPORT: { readonly width: number; readonly height: number } = { width: 390, height: 844 }

const ARGUMENT_OFFSET: number = 2
const named: readonly string[] = process.argv.slice(ARGUMENT_OFFSET)
const cases: readonly TableCase[] = TABLE_CASES.filter(
  (each: TableCase): boolean => named.length === 0 || named.some((name: string): boolean => each.name.includes(name)),
)

const documentOf = (body: string): string =>
  `<!doctype html><html lang="en"><head><title>Table</title><style>${TABLE_STYLES}</style></head>` +
  `<body><main>${body}</main></body></html>`

const JUDGED: ReadonlySet<string> = new Set<string>(TABLE_CASES.flatMap((each: TableCase) => each.rules))

const shortfallOf = async (page: Page, engine: string, each: TableCase): Promise<readonly string[]> => {
  await page.setContent(documentOf(each.body))
  const measured: LayoutSnapshot = await measurePage(page, '/table')
  const found: readonly CandidateFinding[] = [...restingCandidates(measured), ...reflowCandidates(measured)].filter(
    (candidate: CandidateFinding): boolean => JUDGED.has(candidate.rule),
  )
  const rules: readonly string[] = [...new Set<string>(found.map((candidate: CandidateFinding) => candidate.rule))]
  return rules.join(' ') === each.rules.join(' ')
    ? []
    : [
        `${engine}: ${each.name}: expected ${each.rules.join(', ') || 'nothing'}, found ` +
          (found.map((candidate: CandidateFinding) => `[${candidate.rule}] ${candidate.message}`).join('; ') ||
            'nothing'),
      ]
}

const engineShortfalls = async (server: PinnedServer, engine: string): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  try {
    const page: Page = await browser.newPage({ viewport: VIEWPORT, deviceScaleFactor: 1 })
    return await cases.reduce(
      async (earlier: Promise<readonly string[]>, each: TableCase): Promise<readonly string[]> => [
        ...(await earlier),
        ...(await shortfallOf(page, engine, each)),
      ],
      Promise.resolve<readonly string[]>([]),
    )
  } finally {
    await browser.close()
  }
}

const server: PinnedServer = await startPinnedServer('table-text')
try {
  const perEngine: readonly (readonly string[])[] = await Promise.all(
    ENGINES.map(async (engine: string): Promise<readonly string[]> => await engineShortfalls(server, engine)),
  )
  const shortfalls: readonly string[] = perEngine.flat()
  if (shortfalls.length > 0) {
    throw new Error(`The table rules must judge every case alike in every engine:\n${shortfalls.join('\n')}`)
  }
  console.info(`every pinned engine judges ${String(cases.length)} table cases as planted`)
} finally {
  server.stop()
}
