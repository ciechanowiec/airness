// Runs a contract of planted cases: each case is one page, drawn in the pinned browser engines and judged as the sweep
// judges it, and must be reported under exactly the rules planted in it.
//
// Named cases alone run when their names, or parts of them, are given to the script as arguments.
import { type Browser, type Page, type PinnedServer, startPinnedServer } from '#browser/pinned-server'

/** One page's content, and the rules it must be reported under; none for a look-alike that holds no defect. */
export interface PlantedCase {
  readonly name: string
  readonly body: string
  readonly rules: readonly string[]
}

/** What a rule reported: its name, and what it says. */
export interface Reported {
  readonly rule: string
  readonly message: string
}

/** Cases judged alike: in which engines, on what page, and how. */
export interface PlantedGroup {
  readonly cases: readonly PlantedCase[]
  readonly engines: readonly string[]
  /** The options the page is opened with. */
  readonly page: Parameters<Browser['newPage']>[0]
  /** The document around the content of a case. */
  readonly documentOf: (body: string) => string
  readonly judge: (page: Page) => Promise<readonly Reported[]>
}

/** Every engine the harness pins. */
export const PINNED_ENGINES: readonly string[] = ['chromium', 'firefox', 'webkit']

const ARGUMENT_OFFSET: number = 2
const named: readonly string[] = process.argv.slice(ARGUMENT_OFFSET)
const chosen = (cases: readonly PlantedCase[]): readonly PlantedCase[] =>
  cases.filter(
    (each: PlantedCase): boolean =>
      named.length === 0 || named.some((name: string): boolean => each.name.includes(name)),
  )

const shortfallOf = async (
  page: Page,
  engine: string,
  each: PlantedCase,
  group: PlantedGroup,
): Promise<readonly string[]> => {
  await page.setContent(group.documentOf(each.body))
  const found: readonly Reported[] = await group.judge(page)
  const rules: readonly string[] = [...new Set<string>(found.map(({ rule }: Reported): string => rule))]
  return rules.join(' ') === each.rules.join(' ')
    ? []
    : [
        `${engine}: ${each.name}: expected ${each.rules.join(', ') || 'nothing'}, found ` +
          (found.map(({ rule, message }: Reported): string => `[${rule}] ${message}`).join('; ') || 'nothing'),
      ]
}

const groupShortfalls = async (
  server: PinnedServer,
  engine: string,
  group: PlantedGroup,
): Promise<readonly string[]> => {
  const browser: Browser = await server.connect(engine)
  try {
    const page: Page = await browser.newPage(group.page)
    return await chosen(group.cases).reduce(
      async (earlier: Promise<readonly string[]>, each: PlantedCase): Promise<readonly string[]> => [
        ...(await earlier),
        ...(await shortfallOf(page, engine, each, group)),
      ],
      Promise.resolve<readonly string[]>([]),
    )
  } finally {
    await browser.close()
  }
}

/**
 * Judge every case of a contract, and throw naming each one an engine judged otherwise than planted.
 * @param contract the name of the contract.
 * @param groups its cases.
 */
export const expectPlanted = async (contract: string, groups: readonly PlantedGroup[]): Promise<void> => {
  const server: PinnedServer = await startPinnedServer(contract)
  try {
    const perEngine: readonly (readonly string[])[] = await Promise.all(
      groups.flatMap((group: PlantedGroup): readonly Promise<readonly string[]>[] =>
        group.engines.map(
          async (engine: string): Promise<readonly string[]> => await groupShortfalls(server, engine, group),
        ),
      ),
    )
    const shortfalls: readonly string[] = perEngine.flat()
    if (shortfalls.length > 0) {
      throw new Error(`Every case of ${contract} must be judged as planted:\n${shortfalls.join('\n')}`)
    }
    const judged: number = groups.flatMap((group: PlantedGroup): readonly PlantedCase[] => chosen(group.cases)).length
    console.info(`every pinned engine judges ${String(judged)} cases of ${contract} as planted`)
  } finally {
    server.stop()
  }
}
