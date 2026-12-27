// The items of a pass whose story did not finish rendering, kept for the one second load each is given once every
// other item of the pass is done. The parts of a pass are separate processes, so an item one part sets aside is a
// file whichever part finishes the pass reads. A pass keeps no more than a few: a machine that was busy for a moment
// holds up a story or two, while a Storybook that is broken holds up every one of them, and must fail at once rather
// than have the sweep stand still for each.
import { existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { isClaimedFirst } from '#src/browser/sweep/sweep-queue'
import { isRecord } from '#src/json-shapes'

/** The most items one pass loads again. */
export const LOADED_AGAIN_LIMIT: number = 3

/** An item whose first load did not finish. */
export interface SetAsideItem {
  /** Its place among the items of the pass. */
  readonly index: number
  /** How the pass names it. */
  readonly label: string
  /** What the first load said. */
  readonly details: string
}

const isSetAsideItem = (value: unknown): value is SetAsideItem =>
  isRecord(value) &&
  typeof value['index'] === 'number' &&
  typeof value['label'] === 'string' &&
  typeof value['details'] === 'string'

const itemFile = (directory: string, index: number): string => path.join(directory, `${String(index)}.json`)

/**
 * Keep an item for its second load, unless its pass already keeps as many as it may.
 * @param directory where the pass keeps them.
 * @param claims the pass's claims, which let the parts count the items they keep between them.
 * @param item the item.
 * @returns whether the item was kept.
 */
export const isSetAside = (directory: string, claims: string, item: SetAsideItem): boolean => {
  const isKept: boolean = Array.from({ length: LOADED_AGAIN_LIMIT }, (_unused: unknown, slot: number): number => slot)
    // `some` stops at the first slot this part claims, so one item takes one.
    .some((slot: number): boolean => isClaimedFirst(claims, `again-${String(slot)}`))
  if (isKept) {
    mkdirSync(directory, { recursive: true })
    writeFileSync(itemFile(directory, item.index), JSON.stringify(item))
  }
  return isKept
}

/**
 * The items a pass still owes a second load.
 * @param directory where the pass keeps them.
 * @returns the items, in the order of the pass; none when the pass kept none.
 */
export const setAsideItems = (directory: string): readonly SetAsideItem[] =>
  (existsSync(directory) ? readdirSync(directory) : [])
    .map((name: string): unknown => JSON.parse(readFileSync(path.join(directory, name), 'utf8')))
    .filter((item: unknown): item is SetAsideItem => isSetAsideItem(item))
    .toSorted((first: SetAsideItem, second: SetAsideItem): number => first.index - second.index)

/**
 * Strike an item off once its second load has been judged or has failed.
 * @param directory where the pass keeps them.
 * @param item the item.
 */
export const strikeOff = (directory: string, item: SetAsideItem): void => {
  rmSync(itemFile(directory, item.index), { force: true })
}
