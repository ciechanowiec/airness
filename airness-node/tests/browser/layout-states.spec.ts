import { describe, expect, it } from 'vitest'
import { type SeenStates, statesClause } from '@/browser/layout-states.js'

type LayoutState = SeenStates['states'][number]

const WINDOW: number = 1024

const stateOf = (elements: number, clientWidth: number, documentHeight: number): LayoutState => ({
  elements,
  clientWidth,
  documentHeight,
})

const clauseOf = (...states: readonly LayoutState[]): string => statesClause({ states, windowHeight: WINDOW })

describe('what a page that never comes to rest goes through', () => {
  it('is nothing to name for a page seen in one state, or in none since it navigated', () => {
    expect(clauseOf(stateOf(12, 768, 1024))).toBe('')
    expect(clauseOf()).toBe('')
  })

  it('names each state and points to the scrollbar the taller one alone has', () => {
    const clause: string = clauseOf(stateOf(8, 768, 1024), stateOf(7, 756, 2016))
    expect(clause).toContain(
      '; it goes through 2 states: 8 elements, a client width of 768px and a document height of 1024px; ' +
        '7 elements, a client width of 756px and a document height of 2016px. The client width changes by the width of a scrollbar',
    )
    expect(clause).toContain('overflow-y: scroll on html')
  })

  it.each([
    ['the client width stays', [stateOf(8, 768, 1024), stateOf(7, 768, 2016)]],
    ['the narrower state needs no scrollbar', [stateOf(8, 768, 2016), stateOf(7, 756, 1024)]],
    ['the widths differ by more than a scrollbar', [stateOf(8, 768, 1024), stateOf(7, 600, 2016)]],
  ])('leaves the scrollbar out where %s', (_why: string, states: readonly LayoutState[]) => {
    expect(clauseOf(...states)).not.toContain('scrollbar')
  })

  it('names the first four states of a page that shows more', () => {
    const states: readonly LayoutState[] = [1, 2, 3, 4, 5, 6].map((elements: number) => stateOf(elements, 768, 1024))
    const clause: string = clauseOf(...states)
    expect(clause).toContain('goes through 6 states: 1 elements')
    expect(clause).toContain('4 elements, a client width of 768px and a document height of 1024px; and 2 more')
    expect(clause).not.toContain('5 elements')
  })
})
