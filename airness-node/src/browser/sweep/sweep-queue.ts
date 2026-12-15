// The queue the parts of a sweep pass share. Each part takes the next item no part has taken, so a part
// that meets slow items does not hold the pass while the others wait idle. An item is taken by creating
// a directory named by its place in the order the parts take the items, which succeeds for exactly one part. The directory lives in the run's
// output directory, which every run starts empty.
import { existsSync, mkdirSync, readdirSync } from 'node:fs'
import path from 'node:path'

const isTakenAlready = (error: unknown): boolean =>
  typeof error === 'object' &&
  error !== null &&
  'code' in error &&
  (error as { readonly code?: unknown }).code === 'EEXIST'

// Creating a directory succeeds for exactly one of the processes that try, which is the whole of the
// coordination the parts need.
const isClaimedNow = (entry: string): boolean => {
  try {
    mkdirSync(entry)
    return true
  } catch (error) {
    if (isTakenAlready(error)) {
      return false
    }
    throw error
  }
}

/**
 * Take the first item at or after `from` that no part has taken.
 * @param directory the pass's queue directory, which must exist.
 * @param count how many items the pass has.
 * @param from the index to start looking at.
 * @returns the index taken, or undefined when every item from there on is taken.
 */
export const takeNext = (directory: string, count: number, from: number): number | undefined => {
  if (from >= count) {
    return undefined
  }
  return isClaimedNow(path.join(directory, String(from))) ? from : takeNext(directory, count, from + 1)
}

/**
 * The first item at or after `from` that no part has taken, without taking it.
 * @param directory the pass's queue directory.
 * @param count how many items the pass has.
 * @param from the index to start looking at.
 * @returns its index, or undefined when every item from there on is taken.
 */
export const firstUntaken = (directory: string, count: number, from: number): number | undefined => {
  if (from >= count) {
    return undefined
  }
  return existsSync(path.join(directory, String(from))) ? firstUntaken(directory, count, from + 1) : from
}

/**
 * How many items of a pass no part has taken.
 * @param directory the pass's queue directory.
 * @param count how many items the pass has.
 * @returns the number not taken.
 */
export const untakenCount = (directory: string, count: number): number => count - readdirSync(directory).length

/**
 * Claim something the parts of a pass must do once between them, such as reporting how far it has got.
 * @param directory where the pass keeps its claims, which must exist and hold nothing but claims.
 * @param name what is claimed.
 * @returns true for the one part that claims it first.
 */
export const isClaimedFirst = (directory: string, name: string): boolean => isClaimedNow(path.join(directory, name))

/**
 * The order in which the parts of a pass take its items: the heaviest first, and items of equal weight in their own
 * order. Taken in the pass's own order, a heavy item that came last would start after every other was done and hold
 * the pass while the other parts waited idle. The order only decides when an item is visited: each keeps its own
 * index, and every part reads the same order from the same items.
 * @param items every item of the pass, in order.
 * @param unitsOf the units of work an item carries.
 * @returns the index of each item, in the order the parts take them.
 */
export const claimOrder = <Item>(items: readonly Item[], unitsOf: (item: Item) => number): readonly number[] => {
  const units: readonly number[] = items.map((item: Item): number => unitsOf(item))
  return units
    .map((_unit: number, index: number): number => index)
    .toSorted((first: number, second: number): number => (units[second] ?? 0) - (units[first] ?? 0) || first - second)
}
