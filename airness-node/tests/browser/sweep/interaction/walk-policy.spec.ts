import { describe, expect, it } from 'vitest'
import { type Landing, nextOf, type WalkEnd, walkGap, walkLimit } from '@/browser/sweep/interaction/walk-policy.js'

describe('a keyboard walk', () => {
  it('leaves no gap once it crossed the page', () => {
    expect(walkGap({ kind: 'crossed' })).toBeUndefined()
  })

  it.each<readonly [WalkEnd, string]>([
    [{ kind: 'returned', at: 'a "Terms"' }, 'focus comes back to a "Terms", a stop on the way'],
    [{ kind: 'held', at: 'iframe' }, 'focus stays inside iframe and never leaves it'],
    [
      { kind: 'limit', stops: walkLimit(40) },
      'the page still offers new stops after 1040, the most one walk of it takes',
    ],
  ])('names where it ended and the rules it left unjudged, as for %j', (end: WalkEnd, cause: string) => {
    const gap: string | undefined = walkGap(end)
    expect(gap).toContain(`Tab does not cross the page: ${cause}`)
    expect(gap).toContain('pointer-only is not judged on the page, nor focus-visible, focus-contrast, focus-obscured')
  })
})

describe('what a walk does next', () => {
  const landing: Landing = { place: undefined, before: 2, isJudged: false }

  it.each<readonly [string, Partial<Landing>, number, ReturnType<typeof nextOf>]>([
    ['judges a new control', {}, 0, 'judge'],
    ['moves on to a further place inside a control it judged', { isJudged: true }, 0, 'press'],
    ['presses on while focus stays at the last place', { place: 2, isJudged: true }, 99, 'press'],
    ['ends at a control that holds focus', { place: 2, isJudged: true }, 100, { kind: 'held', at: 'x' }],
    ['ends once it is back at the first place', { place: 0, isJudged: true }, 0, { kind: 'crossed' }],
    ['ends at a place on the way', { place: 1, isJudged: true }, 0, { kind: 'returned', at: 'x' }],
  ])('%s', (_what, changed, inside, next) => {
    expect(nextOf({ ...landing, ...changed }, 'x', inside)).toEqual(next)
  })
})
