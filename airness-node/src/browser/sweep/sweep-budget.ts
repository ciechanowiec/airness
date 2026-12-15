// The budget each shard of a managed browser sweep pass runs under: the time it may spend, the queue its
// shards take items from, and the report it leaves for the summary.
import { mkdirSync } from 'node:fs'
import path from 'node:path'
import { expect, type Page, test } from '@playwright/test'
import {
  ITEM_LIMIT_RULE,
  itemLimitMs,
  PASS_BUDGET_RULE,
  partBudgetMs,
  type Shard,
  type ShardItem,
  type SweepPass,
} from '#src/browser/browser-run'
import { type BrowserFinding, distinctFindings, findingAt, findingLine } from '#src/browser/scan/browser-findings'
import { engineOf } from '#src/browser/scan/scanner'
import { withinLimit } from '#src/deadline'
import { writeJson } from '#src/project'
import { onFreshStack } from './fresh-stack.js'
import { partFailureMessage, passStartLine } from './sweep-progress.js'
import { recordProgress, reportPartFindings, reportPass } from './sweep-progress-log.js'
import { claimOrder, firstUntaken, takeNext, untakenCount } from './sweep-queue.js'
import {
  EMPTY_VISIT,
  engineDirectory,
  merged,
  type PassReport,
  reportFile,
  type Visit,
  visitedAs,
} from './sweep-records.js'
import { type Visitor, visitorOfTags } from './sweep-visitors.js'

// Grace beyond the pass budget, so the pass reports its own budget finding before Playwright's timeout.
const TIMEOUT_GRACE_MS: number = 120_000

/** The whole of a pass that is not split, which is discovery. */
export const WHOLE_PASS: Shard = { index: 0, count: 1 }

/** The time one shard of a pass may spend, where it records its progress, and the queue it takes from. */
export interface Budget {
  readonly pass: SweepPass
  readonly shard: Shard
  readonly engine: string
  readonly progressFile: string
  readonly queue: string
  /** Where the parts claim what only one of them should do, such as report the pass. */
  readonly claims: string
  readonly startedAt: number
  readonly deadline: number
}

/**
 * Start a shard's budget and set its test's timeout beyond it.
 * @param page the test's page, whose engine names the progress log.
 * @param pass the pass.
 * @param shard the shard.
 * @param units how many units of work the whole pass has.
 * @returns the budget.
 */
export const armBudget = (page: Page, pass: SweepPass, shard: Shard, units: number): Budget => {
  const budgetMs: number = partBudgetMs(pass, units, shard)
  test.info().setTimeout(budgetMs + TIMEOUT_GRACE_MS)
  const engine: string = engineOf(page)
  const directory: string = engineDirectory(test.info(), engine)
  const queue: string = path.join(directory, 'queue', pass)
  mkdirSync(queue, { recursive: true })
  const claims: string = path.join(directory, 'claims', pass)
  mkdirSync(claims, { recursive: true })
  const startedAt: number = performance.now()
  return {
    pass,
    shard,
    engine,
    progressFile: path.join(directory, 'progress.log'),
    queue,
    claims,
    startedAt,
    deadline: startedAt + budgetMs,
  }
}

/**
 * How many units of work a pass's items carry, for its budget.
 * @param items the pass's items.
 * @param unitsOf the units one item carries.
 * @returns their sum.
 */
export const passUnits = <Item>(items: readonly Item[], unitsOf: (item: Item) => number): number =>
  items.reduce((total: number, item: Item): number => total + unitsOf(item), 0)

/** How a pass visits its items. */
interface ItemVisitor<Item> {
  readonly budget: Budget
  readonly labelOf: (item: Item) => string
  /** Visit an item; the index is its place in the whole pass, not in the shard. */
  readonly visit: (item: Item, index: number) => Promise<Visit>
  /** The units of work an item carries, which scale the time it may take; one when the pass does not say. */
  readonly unitsOf?: (item: Item) => number
}

/** What one shard of a pass visited: a visit per item it took, and the items with their index in the pass. */
export interface ShardVisits<Item> {
  readonly visits: readonly Visit[]
  readonly taken: readonly ShardItem<Item>[]
}

const NOTHING_VISITED: ShardVisits<never> = { visits: [], taken: [] }

const budgetFinding = <Item>(items: readonly Item[], visitor: ItemVisitor<Item>, item: Item): Visit => {
  const { budget, labelOf }: ItemVisitor<Item> = visitor
  return {
    ...EMPTY_VISIT,
    findings: [
      findingAt(
        {
          location: labelOf(item),
          state: budget.pass,
          engine: '',
          viewport: undefined,
        },
        PASS_BUDGET_RULE,
        `part ${String(budget.shard.index + 1)} of the ${budget.pass} pass ran out of its budget at this item, ` +
          `with ${String(untakenCount(budget.queue, items.length))} of the pass's ${String(items.length)} items ` +
          'not yet taken by any part',
      ),
    ],
  }
}

const MS_PER_SECOND: number = 1000

const limitFinding = <Item>(visitor: ItemVisitor<Item>, item: Item, limitMs: number): Visit => ({
  ...EMPTY_VISIT,
  findings: [
    findingAt(
      {
        location: visitor.labelOf(item),
        state: visitor.budget.pass,
        engine: visitor.budget.engine,
        viewport: undefined,
      },
      ITEM_LIMIT_RULE,
      `the ${visitor.budget.pass} pass gave up on this item after ${String(limitMs / MS_PER_SECOND)}s: the visit did ` +
        'not finish, so nothing on it was judged',
    ),
  ],
})

const visitWithinLimit = async <Item>(visitor: ItemVisitor<Item>, item: Item, index: number): Promise<Visit> => {
  const limitMs: number = itemLimitMs(visitor.budget.pass, visitor.unitsOf?.(item) ?? 1)
  return (await withinLimit(visitor.visit(item, index), limitMs)) ?? limitFinding(visitor, item, limitMs)
}

// The parts take the items by their place in the claim order, from `from` on; an item keeps its own index.
const visitFrom = async <Item>(
  items: readonly Item[],
  visitor: ItemVisitor<Item>,
  order: readonly number[],
  from: number,
): Promise<ShardVisits<Item>> => {
  const { budget, labelOf }: ItemVisitor<Item> = visitor
  if (performance.now() > budget.deadline) {
    const left: Item | undefined = items[order[firstUntaken(budget.queue, items.length, from) ?? items.length] ?? -1]
    return left === undefined ? NOTHING_VISITED : { visits: [budgetFinding(items, visitor, left)], taken: [] }
  }
  const place: number = takeNext(budget.queue, items.length, from) ?? items.length
  const index: number = order[place] ?? -1
  const item: Item | undefined = items[index]
  if (item === undefined) {
    return NOTHING_VISITED
  }
  // On a stack of its own, so the calls of each visit record its frames rather than a frame for every item
  // the part visited before it.
  const visited: Visit = await onFreshStack(async (): Promise<Visit> => await visitWithinLimit(visitor, item, index))
  recordProgress(budget, `${String(index + 1)}/${String(items.length)} ${labelOf(item)}`)
  reportPass(budget, items.length)
  const rest: ShardVisits<Item> = await visitFrom(items, visitor, order, place + 1)
  return {
    visits: [visited, ...rest.visits],
    taken: [{ item, index }, ...rest.taken],
  }
}

/**
 * Take items of a pass from the queue its shards share, the heaviest first, and visit each, until none is left or
 * the shard runs out of budget, which it reports at the first item it left untaken.
 * @param items every item of the pass, in order.
 * @param visitor the budget, and how to name and visit an item.
 * @returns the visits, a budget finding among them when the shard stopped early, and the items it took.
 */
export const visitAll = async <Item>(
  items: readonly Item[],
  visitor: ItemVisitor<Item>,
): Promise<ShardVisits<Item>> => {
  const { budget }: ItemVisitor<Item> = visitor
  if (items.length > 0 && budget.shard.index === 0) {
    console.info(passStartLine(budget.engine, budget.pass, items.length, budget.shard.count))
  }
  return await visitFrom(items, visitor, claimOrder(items, visitor.unitsOf ?? ((): number => 1)), 0)
}

/** What a finished pass hands to its report. */
interface FinishedPass {
  readonly budget: Budget
  readonly pass: SweepPass
  readonly visits: readonly Visit[]
  readonly judgedRules: readonly string[]
  readonly locations: readonly string[]
}

/**
 * Write a shard's report for the summary, and fail the shard's test on any finding, with one message that
 * names the findings rather than a comparison of every one.
 * @param page the test's page.
 * @param finished the pass, its visits, the rules it judged and the locations it covered.
 */
export const finishPass = (page: Page, finished: FinishedPass): void => {
  const { budget, pass, visits, judgedRules, locations }: FinishedPass = finished
  const all: Visit = merged(visits)
  const visitor: Visitor = visitorOfTags(test.info().tags)
  const findings: readonly BrowserFinding[] = distinctFindings(visitedAs(all.findings, visitor))
  const engine: string = engineOf(page)
  const report: PassReport = {
    pass,
    engine,
    shard: budget.shard,
    findings,
    used: all.used,
    declared: all.declared,
    judgedRules,
    places: visits.length,
    locations,
    notes: [...new Set<string>(all.notes)],
    elapsedMs: Math.round(performance.now() - budget.startedAt),
  }
  writeJson(reportFile(test.info(), { engine, pass, shard: budget.shard }), report)
  const lines: readonly string[] = findings.map((finding: BrowserFinding): string => findingLine(finding))
  reportPartFindings(budget, lines)
  expect(lines.length, partFailureMessage(pass, budget.shard, lines)).toBe(0)
}
