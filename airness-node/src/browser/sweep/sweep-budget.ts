// The budget each shard of a managed browser sweep pass runs under: the time it may spend, the queue its
// shards take items from, the visit of each item, with a second one for an item whose story did not finish, and the
// report it leaves for the summary.
import { mkdirSync, statSync } from 'node:fs'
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
import { extendTimeout, leaveEveryPage, sweepTurns } from './story/playwright-turns.js'
import { isSetAside, LOADED_AGAIN_LIMIT, type SetAsideItem, setAsideItems, strikeOff } from './story/set-aside.js'
import {
  failedStory,
  firstLoadNote,
  type StoryTimeout,
  storyTimeoutOf,
  twiceUnfinishedMessage,
  unrepeatedMessage,
} from './story/story-timeout.js'
import { endAlone, endVisit, startAlone, startPart, startVisit, type Turns } from './story/sweep-turns.js'
import { loadedAgainLine, noticeLine, partFailureMessage, passStartLine } from './sweep-progress.js'
import { isPassEndedHere, recordProgress, reportPartFindings, reportPass, reportPassEnd } from './sweep-progress-log.js'
import { claimOrder, firstUntaken, isClaimedFirst, takeNext, untakenCount } from './sweep-queue.js'
import {
  EMPTY_VISIT,
  engineDirectory,
  merged,
  type PassReport,
  reportFile,
  setAsideDirectory,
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
  readonly page: Page
  readonly pass: SweepPass
  readonly shard: Shard
  readonly engine: string
  readonly progressFile: string
  readonly queue: string
  /** Where the parts claim what only one of them should do, such as report the pass. */
  readonly claims: string
  /** Where the pass keeps the items whose story did not finish. */
  readonly setAside: string
  readonly turns: Turns
  readonly startedAt: number
  readonly deadline: number
}

// The parts of a pass start when a worker is free, so the pass starts with the first of them: the one that makes
// the claim, whose directory the file system dates by the real clock.
const passStartedAt = (claims: string): number => {
  isClaimedFirst(claims, 'started')
  return statSync(path.join(claims, 'started')).mtimeMs
}

/**
 * Start a shard's budget, set its test's timeout beyond it, and say which pass its process is on.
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
  const turns: Turns = sweepTurns(test.info())
  startPart(turns, {
    pass: `${visitorOfTags(test.info().tags)} ${engine} ${pass}`,
    passStartedAt: passStartedAt(claims),
  })
  const startedAt: number = performance.now()
  return {
    page,
    pass,
    shard,
    engine,
    progressFile: path.join(directory, 'progress.log'),
    queue,
    claims,
    setAside: setAsideDirectory(test.info(), { engine, pass }),
    turns,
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

const joined = <Item>(earlier: ShardVisits<Item>, later: ShardVisits<Item>): ShardVisits<Item> => ({
  visits: [...earlier.visits, ...later.visits],
  taken: [...earlier.taken, ...later.taken],
})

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

const storyTimeoutOrThrow = (error: unknown): StoryTimeout => {
  const timeout: StoryTimeout | undefined = storyTimeoutOf(error)
  if (timeout === undefined) {
    throw error
  }
  return timeout
}

/** How a visit ended: judged or given up at the item's limit, or at a story that did not finish rendering. */
type Ending = { readonly visit: Visit } | { readonly timeout: StoryTimeout }

const visitWithinLimit = async <Item>(visitor: ItemVisitor<Item>, item: Item, index: number): Promise<Ending> => {
  const limitMs: number = itemLimitMs(visitor.budget.pass, visitor.unitsOf?.(item) ?? 1)
  try {
    const visit: Visit | undefined = await withinLimit(visitor.visit(item, index), limitMs)
    if (visit === undefined) {
      await leaveEveryPage(visitor.budget.page)
    }
    return { visit: visit ?? limitFinding(visitor, item, limitMs) }
  } catch (error: unknown) {
    return { timeout: storyTimeoutOrThrow(error) }
  }
}

/** An item one part took: its visit, or none when it was set aside, and the time its part may have back. */
interface TakenItem {
  readonly visit: Visit | undefined
  readonly givenBackMs: number
}

const firstVisit = async <Item>(visitor: ItemVisitor<Item>, item: Item, index: number): Promise<Visit | undefined> => {
  const { budget, labelOf }: ItemVisitor<Item> = visitor
  const ending: Ending = await visitWithinLimit(visitor, item, index)
  if ('visit' in ending) {
    return ending.visit
  }
  const { timeout } = ending
  const reported: Visit = await timeout.leave()
  return isSetAside(budget.setAside, budget.claims, { index, label: labelOf(item), details: timeout.details })
    ? undefined
    : failedStory(timeout, unrepeatedMessage(timeout.details, LOADED_AGAIN_LIMIT), reported)
}

// The time a part held for another's second load, and the time a set-aside item took of it, are given back to its
// budget, so neither fails a pass that had time enough for its work. No more than a few items of a pass are set
// aside, so a Storybook that is broken still runs its pass out of its budget.
const takenItem = async <Item>(visitor: ItemVisitor<Item>, item: Item, index: number): Promise<TakenItem> => {
  const { turns }: Budget = visitor.budget
  const askedAt: number = performance.now()
  await startVisit(turns)
  const heldMs: number = performance.now() - askedAt
  try {
    // On a stack of its own, so the calls of each visit record its frames rather than a frame for every item
    // the part visited before it.
    const visit: Visit | undefined = await onFreshStack(
      async (): Promise<Visit | undefined> => await firstVisit(visitor, item, index),
    )
    const spentMs: number = performance.now() - askedAt - heldMs
    if (visit === undefined) {
      extendTimeout(test.info(), spentMs)
    }
    return { visit, givenBackMs: visit === undefined ? heldMs + spentMs : heldMs }
  } finally {
    endVisit(turns)
  }
}

const secondVisit = async <Item>(visitor: ItemVisitor<Item>, item: Item, first: SetAsideItem): Promise<Visit> => {
  const ending: Ending = await visitWithinLimit(visitor, item, first.index)
  if ('timeout' in ending) {
    const { timeout } = ending
    return failedStory(timeout, twiceUnfinishedMessage(first.details, timeout.details), await timeout.leave())
  }
  const note: string = firstLoadNote(first.label, first.details)
  console.info(noticeLine(note))
  return { ...ending.visit, notes: [...ending.visit.notes, note] }
}

// Each second visit has the item's whole limit, which its test is given on top of the budget of the part: the
// budget was measured for the pass's items, and the part that ends the pass may have spent its own.
const visitSetAside = async <Item>(
  items: readonly Item[],
  visitor: ItemVisitor<Item>,
  first: SetAsideItem,
): Promise<ShardVisits<Item>> => {
  const { budget }: ItemVisitor<Item> = visitor
  const item: Item | undefined = items[first.index]
  if (item === undefined) {
    throw new Error(`the ${budget.pass} pass set aside an item it does not have: ${first.label}`)
  }
  extendTimeout(test.info(), itemLimitMs(budget.pass, visitor.unitsOf?.(item) ?? 1) + TIMEOUT_GRACE_MS)
  const visit: Visit = await onFreshStack(async (): Promise<Visit> => await secondVisit(visitor, item, first))
  strikeOff(budget.setAside, first)
  recordProgress(budget, `${first.label} again`)
  return { visits: [visit], taken: [{ item, index: first.index }] }
}

// The part that visited the pass's last item visits again what every part set aside, with no other part of the
// sweep visiting anything beside it.
const visitAgain = async <Item>(items: readonly Item[], visitor: ItemVisitor<Item>): Promise<ShardVisits<Item>> => {
  const { budget }: ItemVisitor<Item> = visitor
  const waiting: readonly SetAsideItem[] = setAsideItems(budget.setAside)
  if (waiting.length === 0) {
    return NOTHING_VISITED
  }
  const labels: readonly string[] = waiting.map((item: SetAsideItem): string => item.label)
  await startAlone(budget.turns)
  console.info(loadedAgainLine(budget.engine, budget.pass, labels))
  try {
    return await waiting.reduce(
      async (earlier: Promise<ShardVisits<Item>>, first: SetAsideItem): Promise<ShardVisits<Item>> =>
        joined(await earlier, await visitSetAside(items, visitor, first)),
      Promise.resolve<ShardVisits<Item>>(NOTHING_VISITED),
    )
  } finally {
    endAlone(budget.turns)
  }
}

// What follows an item: the second visits when it was the last of the pass, or the part's next item.
const visitRest = async <Item>(
  items: readonly Item[],
  visitor: ItemVisitor<Item>,
  order: readonly number[],
  from: number,
): Promise<ShardVisits<Item>> => {
  if (!isPassEndedHere(visitor.budget, items.length)) {
    reportPass(visitor.budget, items.length)
    return await visitFrom(items, visitor, order, from)
  }
  const again: ShardVisits<Item> = await visitAgain(items, visitor)
  reportPassEnd(visitor.budget, items.length)
  return again
}

// The first item no part has taken is named as the one the budget ran out at.
const outOfBudget = <Item>(
  items: readonly Item[],
  visitor: ItemVisitor<Item>,
  order: readonly number[],
  from: number,
): ShardVisits<Item> => {
  const place: number = firstUntaken(visitor.budget.queue, items.length, from) ?? items.length
  const left: Item | undefined = items[order[place] ?? -1]
  return left === undefined ? NOTHING_VISITED : { visits: [budgetFinding(items, visitor, left)], taken: [] }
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
    return outOfBudget(items, visitor, order, from)
  }
  const place: number = takeNext(budget.queue, items.length, from) ?? items.length
  const index: number = order[place] ?? -1
  const item: Item | undefined = items[index]
  if (item === undefined) {
    return NOTHING_VISITED
  }
  const { visit, givenBackMs }: TakenItem = await takenItem(visitor, item, index)
  const progress: string = `${String(index + 1)}/${String(items.length)} ${labelOf(item)}`
  recordProgress(budget, visit === undefined ? `${progress} set aside, its story did not finish` : progress)
  const onward: ItemVisitor<Item> = { ...visitor, budget: { ...budget, deadline: budget.deadline + givenBackMs } }
  const rest: ShardVisits<Item> = await visitRest(items, onward, order, place + 1)
  // An item set aside is counted by the part that visits it again.
  return visit === undefined ? rest : joined({ visits: [visit], taken: [{ item, index }] }, rest)
}

/**
 * Take items of a pass from the queue its shards share, the heaviest first, and visit each, until none is left or
 * the shard runs out of budget, which it reports at the first item it left untaken. An item whose story does not
 * finish rendering is set aside, and the shard that visits the pass's last item then visits it once more, while
 * every other part of the sweep holds.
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
    revealed: all.revealed ?? [],
    elapsedMs: Math.round(performance.now() - budget.startedAt),
  }
  writeJson(reportFile(test.info(), { engine, pass, shard: budget.shard }), report)
  const lines: readonly string[] = findings.map((finding: BrowserFinding): string => findingLine(finding))
  reportPartFindings(budget, lines)
  expect(lines.length, partFailureMessage(pass, budget.shard, lines)).toBe(0)
}
