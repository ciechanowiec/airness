import { describe, expect, it } from 'vitest'
import { hiddenWithin, REVEAL_WINDOW_MS, type RevealTiming } from '@/browser/scan/reveal-window'

const TIMING: RevealTiming = { windowMs: 60, ceilingMs: 400, intervalMs: 5 }

const resolvingAfter = async <Result>(ms: number, result: Result): Promise<Result> =>
  await new Promise<Result>((resolve): void => {
    setTimeout(resolve, ms, result)
  })

// Whether a control shows within the window, for looks that answer only whether it is perceivable.
const isRevealedWithin = async (isPerceivableNow: (remainingMs: number) => Promise<boolean>): Promise<boolean> =>
  (await hiddenWithin(
    async (remainingMs: number): Promise<string | undefined> =>
      (await isPerceivableNow(remainingMs)) ? undefined : 'hidden',
    TIMING,
  )) === undefined

// A look at a control the page keeps hidden.
const isHidden = async (): Promise<boolean> => await resolvingAfter(0, false)

// A look at a control the page took away before it could be read.
const isUnreadable = async (): Promise<boolean> => {
  await resolvingAfter(0, undefined)
  throw new Error('detached')
}

/** Looks that answer in turn what a page shows, and what they had left to answer once the reveal ended. */
interface ScriptedLooks {
  readonly isPerceivableNow: () => Promise<boolean>
  readonly unanswered: () => readonly boolean[]
}

const scripted = (answers: readonly boolean[], delayMs: number = 0): ScriptedLooks => {
  const pending: Iterator<boolean> = answers[Symbol.iterator]()
  return {
    isPerceivableNow: async (): Promise<boolean> => {
      const next: IteratorResult<boolean> = pending.next()
      if (next.done === true) {
        throw new Error('looked more often than the page was scripted for')
      }
      return await resolvingAfter(delayMs, next.value)
    },
    unanswered: (): readonly boolean[] => [...{ [Symbol.iterator]: (): Iterator<boolean> => pending }],
  }
}

describe('how long a control has to become perceivable', () => {
  it('gives the page a window of a second and a half', () => {
    expect(REVEAL_WINDOW_MS).toBe(1500)
  })

  it('accepts a control the first look finds perceivable, and looks no more', async () => {
    const looks: ScriptedLooks = scripted([true, true])
    expect(await isRevealedWithin(looks.isPerceivableNow)).toBe(true)
    expect(looks.unanswered()).toEqual([true])
  })

  it('accepts a control in plain view whose one look outlasts the whole window, as on a busy host', async () => {
    const looks: ScriptedLooks = scripted([true], TIMING.windowMs * 3)
    expect(await isRevealedWithin(looks.isPerceivableNow)).toBe(true)
  })

  it('accepts a control a later look within the window finds perceivable', async () => {
    const looks: ScriptedLooks = scripted([false, false, true, true])
    expect(await isRevealedWithin(looks.isPerceivableNow)).toBe(true)
    expect(looks.unanswered()).toEqual([true])
  })

  it('refuses a control that stays hidden through the window, having looked again until it closed', async () => {
    const started: number = performance.now()
    expect(await isRevealedWithin(isHidden)).toBe(false)
    expect(performance.now() - started).toBeGreaterThanOrEqual(TIMING.windowMs - 1)
  })

  it('refuses a control whose slow look, begun inside the window, finds it hidden, and looks no more', async () => {
    const looks: ScriptedLooks = scripted([false, true], TIMING.windowMs * 2)
    expect(await isRevealedWithin(looks.isPerceivableNow)).toBe(false)
    expect(looks.unanswered()).toEqual([true])
  })

  it('refuses a control whose look outlasts its ceiling, as on a page that renders no frame', async () => {
    const never: Promise<boolean> = new Promise<boolean>((): void => {
      // Never settles: a page that stopped rendering.
    })
    const started: number = performance.now()
    expect(await isRevealedWithin(async (): Promise<boolean> => await never)).toBe(false)
    expect(performance.now() - started).toBeLessThan(TIMING.ceilingMs * 2)
  })

  it('passes on the failure of a look that cannot read the control', async () => {
    await expect(isRevealedWithin(isUnreadable)).rejects.toThrow('detached')
  })

  it('gives each look what remains of the window, and never less than a millisecond', async () => {
    const isHiddenWithinBounds = async (remainingMs: number): Promise<boolean> => {
      expect(remainingMs).toBeGreaterThanOrEqual(1)
      expect(remainingMs).toBeLessThanOrEqual(TIMING.windowMs)
      return await resolvingAfter(10, false)
    }
    expect(await isRevealedWithin(isHiddenWithinBounds)).toBe(false)
  })
})

// A look at a control the page took away before it could be read, by a look that names reasons.
const unreadableReason = async (): Promise<string | undefined> => {
  await resolvingAfter(0, undefined)
  throw new Error('detached')
}

// Looks that answer in turn why the page hides a control, each after its own delay, and then as the last one did.
const reasoning = (answers: readonly (readonly [string | undefined, number])[]) => {
  const pending: Iterator<readonly [string | undefined, number]> = answers[Symbol.iterator]()
  const last: readonly [string | undefined, number] = answers.at(-1) ?? [undefined, 0]
  return async (): Promise<string | undefined> => {
    const next: IteratorResult<readonly [string | undefined, number]> = pending.next()
    const [reason, delayMs]: readonly [string | undefined, number] = next.done === true ? last : next.value
    return await resolvingAfter(delayMs, reason)
  }
}

describe('why a control stayed hidden through the reveal window', () => {
  it('names nothing once a look finds the control perceivable', async () => {
    const look: () => Promise<string | undefined> = reasoning([
      ['it is fully transparent', 0],
      [undefined, 0],
    ])
    expect(await hiddenWithin(look, TIMING)).toBeUndefined()
  })

  it('names what the last look found when none within the window finds the control perceivable', async () => {
    const look: () => Promise<string | undefined> = reasoning([
      ['it is fully transparent', 0],
      ['none of it is painted in the viewport', TIMING.intervalMs],
    ])
    expect(await hiddenWithin(look, TIMING)).toBe('none of it is painted in the viewport')
  })

  it('says the page rendered no frame to look in when its only look outlasts the ceiling', async () => {
    const look: () => Promise<string | undefined> = reasoning([['it is fully transparent', TIMING.ceilingMs * 2]])
    expect(await hiddenWithin(look, TIMING)).toBe('the page rendered no frame in which to look at it')
  })

  it('keeps what an earlier look found when a later one outlasts the ceiling', async () => {
    const look: () => Promise<string | undefined> = reasoning([
      ['it does not render', 0],
      [undefined, TIMING.ceilingMs * 2],
    ])
    expect(await hiddenWithin(look, TIMING)).toBe('it does not render')
  })

  it('passes on a look that fails', async () => {
    await expect(hiddenWithin(unreadableReason, TIMING)).rejects.toThrow('detached')
  })
})
