import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  isSetAside,
  LOADED_AGAIN_LIMIT,
  type SetAsideItem,
  setAsideItems,
  strikeOff,
} from '@/browser/sweep/story/set-aside'

/** Where a pass keeps its items and its claims. */
interface PassDirectories {
  readonly items: string
  readonly claims: string
}

const inPass = (run: (pass: PassDirectories) => void): void => {
  const root: string = mkdtempSync(path.join(tmpdir(), 'airness-set-aside-'))
  const claims: string = path.join(root, 'claims')
  mkdirSync(claims)
  try {
    run({ items: path.join(root, 'set-aside'), claims })
  } finally {
    rmSync(root, { recursive: true, force: true })
  }
}

const itemAt = (index: number): SetAsideItem => ({
  index,
  label: `story:${String(index)}`,
  details: `load ${String(index)}`,
})

describe('the items a pass keeps for a second load', () => {
  it('are read back in the order of the pass, whichever part kept each', () => {
    inPass(({ items, claims }: PassDirectories): void => {
      expect([isSetAside(items, claims, itemAt(11)), isSetAside(items, claims, itemAt(2))]).toEqual([true, true])
      expect(setAsideItems(items)).toEqual([itemAt(2), itemAt(11)])
    })
  })

  it('are no more than the limit, so a Storybook that is broken fails without a second load of each story', () => {
    inPass(({ items, claims }: PassDirectories): void => {
      const kept: readonly boolean[] = Array.from({ length: LOADED_AGAIN_LIMIT + 2 }, (_unused: unknown, index) =>
        isSetAside(items, claims, itemAt(index)),
      )
      expect(kept).toEqual([true, true, true, false, false])
      expect(setAsideItems(items)).toEqual([itemAt(0), itemAt(1), itemAt(2)])
    })
  })

  it('stay within the limit once some are struck off, since the limit is on second loads and not on items kept', () => {
    inPass(({ items, claims }: PassDirectories): void => {
      for (const index of [0, 1, 2]) {
        isSetAside(items, claims, itemAt(index))
      }
      strikeOff(items, itemAt(1))
      expect(setAsideItems(items)).toEqual([itemAt(0), itemAt(2)])
      expect(isSetAside(items, claims, itemAt(3))).toBe(false)
    })
  })

  it('are none for a pass that kept none', () => {
    inPass(({ items }: PassDirectories): void => {
      expect(setAsideItems(items)).toEqual([])
    })
  })

  it('leave out a file that holds no item', () => {
    inPass(({ items, claims }: PassDirectories): void => {
      isSetAside(items, claims, itemAt(4))
      writeFileSync(path.join(items, '5.json'), '{"index":"5"}')
      expect(setAsideItems(items)).toEqual([itemAt(4)])
    })
  })
})
