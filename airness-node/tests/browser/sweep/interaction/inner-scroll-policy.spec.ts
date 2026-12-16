import { describe, expect, it } from 'vitest'
import {
  gestureDelta,
  isSidewaysScroller,
  roomToward,
  type ScrollerPosition,
  scrollBlockedMessage,
  wheelOrder,
} from '@/browser/sweep/interaction/inner-scroll-policy'

const at = (scrollLeft: number, isRightToLeft: boolean = false): ScrollerPosition => ({
  scrollLeft,
  maximum: 600,
  isRightToLeft,
})

describe('which scrollers are driven', () => {
  it('drives a box whose content is wider than it and that scrolls sideways', () => {
    expect([isSidewaysScroller('auto', 900, 300), isSidewaysScroller('scroll', 900, 300)]).toEqual([true, true])
  })

  it('leaves a box that clips, shows its overflow, or barely overflows', () => {
    expect([
      isSidewaysScroller('hidden', 900, 300),
      isSidewaysScroller('visible', 900, 300),
      isSidewaysScroller('auto', 301, 300),
    ]).toEqual([false, false, false])
  })
})

describe('the order of the gestures', () => {
  it('goes towards the end first from the start or the middle', () => {
    expect([wheelOrder(at(0)), wheelOrder(at(300))]).toEqual([
      ['right', 'left'],
      ['right', 'left'],
    ])
  })

  it('goes back first from the end', () => {
    expect(wheelOrder(at(600))).toEqual(['left', 'right'])
  })

  it('puts the end on the left in right-to-left content', () => {
    expect([wheelOrder(at(0, true)), wheelOrder(at(-600, true))]).toEqual([
      ['left', 'right'],
      ['right', 'left'],
    ])
  })
})

describe('the room a scroller has', () => {
  it('is the rest of its range towards the end and its progress towards the start', () => {
    expect([roomToward(at(200), 'right'), roomToward(at(200), 'left')]).toEqual([400, 200])
  })

  it('reads the start at the right edge in right-to-left content', () => {
    expect([roomToward(at(-200, true), 'left'), roomToward(at(-200, true), 'right')]).toEqual([400, 200])
  })
})

describe('the size of a gesture', () => {
  it('asks for half a narrow scroller and at most 200px, signed by its direction', () => {
    expect([gestureDelta(240, 'right'), gestureDelta(1200, 'left')]).toEqual([120, -200])
  })
})

describe('scroll blocked', () => {
  it('passes a scroller that moved both ways', () => {
    expect(
      scrollBlockedMessage('div.table', [
        { direction: 'right', room: 600, moved: 200 },
        { direction: 'left', room: 200, moved: 200 },
      ]),
    ).toBeUndefined()
  })

  it('fails a scroller that swallows the gesture back towards its start', () => {
    expect(
      scrollBlockedMessage('div.table', [
        { direction: 'right', room: 600, moved: 200 },
        { direction: 'left', room: 200, moved: 0 },
      ]),
    ).toContain('div.table lets its content run wider than itself, but a horizontal wheel gesture to the left did not')
  })

  it('names both directions when neither moved it', () => {
    expect(
      scrollBlockedMessage('div.table', [
        { direction: 'right', room: 600, moved: 0 },
        { direction: 'left', room: 1, moved: 0 },
        { direction: 'left', room: 300, moved: 0.5 },
      ]),
    ).toContain('gesture to the right and to the left did not')
  })

  it('does not judge a direction the scroller had no room to move in', () => {
    expect(scrollBlockedMessage('div.table', [{ direction: 'left', room: 0, moved: 0 }])).toBeUndefined()
  })
})
