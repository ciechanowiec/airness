import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { claimOrder, firstUntaken, isClaimedFirst, takeNext, untakenCount } from '@/browser/sweep/sweep-queue'

const inQueue = (run: (queue: string) => void): void => {
  const queue: string = mkdtempSync(path.join(tmpdir(), 'airness-sweep-queue-'))
  try {
    run(queue)
  } finally {
    rmSync(queue, { recursive: true, force: true })
  }
}

describe('the queue the parts of a sweep pass share', () => {
  it('gives each item to exactly one part, and a part that is held up leaves the rest to the others', () => {
    inQueue((queue: string): void => {
      const slow: number | undefined = takeNext(queue, 5, 0)
      const fast: readonly (number | undefined)[] = [
        takeNext(queue, 5, 0),
        takeNext(queue, 5, 2),
        takeNext(queue, 5, 3),
        takeNext(queue, 5, 4),
        takeNext(queue, 5, 5),
      ]
      expect([slow, ...fast]).toEqual([0, 1, 2, 3, 4, undefined])
      expect(takeNext(queue, 5, 0)).toBeUndefined()
    })
  })

  it('names the first untaken item without taking it, and counts the untaken ones', () => {
    inQueue((queue: string): void => {
      takeNext(queue, 4, 0)
      takeNext(queue, 4, 2)
      expect([firstUntaken(queue, 4, 0), firstUntaken(queue, 4, 0), untakenCount(queue, 4)]).toEqual([1, 1, 2])
      expect(firstUntaken(queue, 4, 3)).toBe(3)
      takeNext(queue, 4, 0)
      takeNext(queue, 4, 0)
      expect([firstUntaken(queue, 4, 0), untakenCount(queue, 4)]).toEqual([undefined, 0])
    })
  })

  it('grants each claim to the first part that makes it, and keeps separate claims apart', () => {
    inQueue((claims: string): void => {
      expect([
        isClaimedFirst(claims, 'beat-41'),
        isClaimedFirst(claims, 'beat-41'),
        isClaimedFirst(claims, 'beat-42'),
        isClaimedFirst(claims, 'finished'),
        isClaimedFirst(claims, 'finished'),
      ]).toEqual([true, false, true, true, false])
    })
  })
})

/** An item of a pass and the units of work it carries. */
interface Weighed {
  readonly label: string
  readonly units: number
}

const unitsOf = (item: Weighed): number => item.units

describe('the order in which the parts of a pass take its items', () => {
  it('takes the heaviest items first, so the slowest does not start last and hold the pass', () => {
    const items: readonly Weighed[] = [
      { label: 'home', units: 3 },
      { label: 'about', units: 1 },
      { label: 'catalogue', units: 40 },
      { label: 'contact', units: 7 },
    ]
    expect(claimOrder(items, unitsOf)).toEqual([2, 3, 0, 1])
  })

  it('keeps items of equal weight in their own order', () => {
    const items: readonly Weighed[] = [
      { label: 'a', units: 2 },
      { label: 'b', units: 5 },
      { label: 'c', units: 2 },
      { label: 'd', units: 5 },
    ]
    expect(claimOrder(items, unitsOf)).toEqual([1, 3, 0, 2])
  })

  it("keeps the pass's own order when every item weighs the same", () => {
    expect(claimOrder(['a', 'b', 'c'], (): number => 1)).toEqual([0, 1, 2])
  })

  it('names every item exactly once', () => {
    const items: readonly Weighed[] = Array.from(
      { length: 50 },
      (_unused: unknown, index: number): Weighed => ({
        label: String(index),
        units: (index * 37) % 11,
      }),
    )
    expect(claimOrder(items, unitsOf).toSorted((first: number, second: number): number => first - second)).toEqual(
      items.map((_item: Weighed, index: number): number => index),
    )
  })
})
