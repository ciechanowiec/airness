import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { setImmediate as nextTurn } from 'node:timers/promises'
import { describe, expect, it } from 'vitest'
import {
  endAlone,
  endVisit,
  partsAtWork,
  startAlone,
  startPart,
  startVisit,
  type Turns,
} from '@/browser/sweep/story/sweep-turns'

const RESTING: string = 'anonymous chromium resting'
const TOUCH: string = 'anonymous chromium touch'

/** The parts of one sweep, each by its process number. */
type PartOf = (pid: number) => Turns

// A part whose process has ended is one of the numbers in `ended`.
const inSweep = async (
  run: (partOf: PartOf, directory: string) => Promise<void> | void,
  ended: readonly number[] = [],
): Promise<void> => {
  const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-sweep-turns-'))
  try {
    await run(
      (pid: number): Turns => ({
        directory,
        pid,
        isAlive: (other: number): boolean => !ended.includes(other),
        pause: async (): Promise<void> => {
          await nextTurn()
        },
      }),
      directory,
    )
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}

/** Something a part waits for, and whether it has come. */
interface Wait {
  readonly done: Promise<void>
  readonly isOver: () => boolean
}

const waiting = (start: Promise<void>): Wait => {
  const over: string[] = []
  const untilOver = async (): Promise<void> => {
    await start
    // eslint-disable-next-line functional/immutable-data -- the wait is over from here on, which the test looks at between turns
    over.push('over')
  }
  return {
    done: untilOver(),
    isOver: (): boolean => over.length > 0,
  }
}

const TURNS_GIVEN: number = 20

const giveTurns = async (count: number = TURNS_GIVEN): Promise<void> => {
  if (count === 0) {
    return
  }
  await nextTurn()
  await giveTurns(count - 1)
}

describe('the parts at work', () => {
  it('are counted by their pass and across the sweep, without those between items', async () => {
    await inSweep(async (partOf: PartOf): Promise<void> => {
      startPart(partOf(11), { pass: RESTING, passStartedAt: 5000 })
      startPart(partOf(12), { pass: RESTING, passStartedAt: 5000 })
      startPart(partOf(13), { pass: TOUCH, passStartedAt: 9000 })
      startPart(partOf(14), { pass: TOUCH, passStartedAt: 9000 })
      await startVisit(partOf(11))
      await startVisit(partOf(13))
      await startVisit(partOf(14))
      endVisit(partOf(14))
      expect(partsAtWork(partOf(11))).toEqual({
        own: { pass: RESTING, passStartedAt: 5000 },
        all: [
          { pass: RESTING, passStartedAt: 5000 },
          { pass: TOUCH, passStartedAt: 9000 },
        ],
      })
    })
  })

  it('are the one that looks alone while the others hold for it', async () => {
    await inSweep(async (partOf: PartOf): Promise<void> => {
      startPart(partOf(11), { pass: RESTING, passStartedAt: 5000 })
      startPart(partOf(12), { pass: RESTING, passStartedAt: 5000 })
      await startAlone(partOf(11))
      expect(partsAtWork(partOf(11)).all).toHaveLength(1)
    })
  })

  it('leave out one whose process has ended and one that says nothing readable', async () => {
    await inSweep(
      async (partOf: PartOf, directory: string): Promise<void> => {
        startPart(partOf(11), { pass: RESTING, passStartedAt: 5000 })
        startPart(partOf(12), { pass: RESTING, passStartedAt: 5000 })
        await startVisit(partOf(11))
        await startVisit(partOf(12))
        await startVisit(partOf(13))
        writeFileSync(path.join(directory, 'part', '13'), '{}')
        expect(partsAtWork(partOf(11)).all).toHaveLength(1)
      },
      [12],
    )
  })

  it('are none before one starts', async () => {
    await inSweep((partOf: PartOf): void => {
      expect(partsAtWork(partOf(11))).toEqual({ own: undefined, all: [] })
    })
  })
})

describe('the turns the parts take', () => {
  it('let the parts visit side by side while none asks to be alone', async () => {
    await inSweep(async (partOf: PartOf): Promise<void> => {
      await startVisit(partOf(11))
      const second: Wait = waiting(startVisit(partOf(12)))
      await second.done
      expect(second.isOver()).toBe(true)
    })
  })

  it('leave a part alone only once every other has finished the item it is on', async () => {
    await inSweep(async (partOf: PartOf): Promise<void> => {
      await startVisit(partOf(12))
      const alone: Wait = waiting(startAlone(partOf(11)))
      await giveTurns()
      expect(alone.isOver()).toBe(false)
      endVisit(partOf(12))
      await alone.done
      expect(alone.isOver()).toBe(true)
    })
  })

  it('hold every other part from the moment one asks to be alone until it is done', async () => {
    await inSweep(async (partOf: PartOf): Promise<void> => {
      await startAlone(partOf(11))
      const visit: Wait = waiting(startVisit(partOf(12)))
      await giveTurns()
      expect(visit.isOver()).toBe(false)
      endAlone(partOf(11))
      await visit.done
      expect(visit.isOver()).toBe(true)
    })
  })

  it('give those that ask to be alone one turn after another', async () => {
    await inSweep(async (partOf: PartOf): Promise<void> => {
      await startAlone(partOf(12))
      const first: Wait = waiting(startAlone(partOf(11)))
      const last: Wait = waiting(startAlone(partOf(13)))
      await giveTurns()
      expect([first.isOver(), last.isOver()]).toEqual([false, false])
      endAlone(partOf(12))
      await first.done
      await giveTurns()
      expect(last.isOver()).toBe(false)
      endAlone(partOf(11))
      await last.done
      expect(last.isOver()).toBe(true)
    })
  })

  it('do not wait for a process that ended without giving its turn back', async () => {
    await inSweep(
      async (partOf: PartOf, directory: string): Promise<void> => {
        for (const mark of ['visiting', 'alone']) {
          mkdirSync(path.join(directory, mark))
          writeFileSync(path.join(directory, mark, '7'), '')
        }
        const alone: Wait = waiting(startAlone(partOf(11)))
        await alone.done
        endAlone(partOf(11))
        const visit: Wait = waiting(startVisit(partOf(12)))
        await visit.done
        expect([alone.isOver(), visit.isOver()]).toEqual([true, true])
      },
      [7],
    )
  })
})
