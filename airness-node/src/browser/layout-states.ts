// What a page that never comes to rest goes back and forth between, for the finding that says so (rule
// `page-not-stable`). A count that changed tells an agent nothing of why; the few states a page keeps returning to, each
// by its element count, its client width and its document height, usually do.
//
// The one cause that shows in them whole is a scrollbar. Where it takes room, as a styled one does, a page too tall for
// the window is given one, and the client width shrinks by it. WebKit lets the width media queries read shrink with it,
// as no other engine does. So where a script draws another layout on each side of a breakpoint, and the one above it
// overflows the window while the one below fits, the page switches on every frame: the bar brings the layout below,
// which needs no bar, and without the bar the layout above comes back.
/** How a page is laid out at one moment. */
interface LayoutState {
  readonly elements: number
  readonly clientWidth: number
  readonly documentHeight: number
}

/** The states a page was seen in, in the order it first showed them, and the height of its window. */
export interface SeenStates {
  readonly states: readonly LayoutState[]
  readonly windowHeight: number
}

// The states a finding names. A page that shows more is growing or animating rather than going back and forth.
const NAMED_STATES: number = 4

const written = ({ elements, clientWidth, documentHeight }: LayoutState): string =>
  `${String(elements)} elements, a client width of ${String(clientWidth)}px and a document height of ` +
  `${String(documentHeight)}px`

// The widest scrollbar a difference between two client widths is put down to.
const SCROLLBAR_LIMIT: number = 32

const isScrollbarLoop = ({ states, windowHeight }: SeenStates): boolean => {
  const widths: readonly number[] = states.map((state: LayoutState): number => state.clientWidth)
  const widest: number = Math.max(...widths)
  const narrowest: number = Math.min(...widths)
  return (
    widest > narrowest &&
    widest - narrowest <= SCROLLBAR_LIMIT &&
    states.some((state: LayoutState): boolean => state.clientWidth === narrowest && state.documentHeight > windowHeight)
  )
}

const SCROLLBAR_CAUSE: string =
  '. The client width changes by the width of a scrollbar, which the page has only while it is taller than the window. ' +
  'WebKit takes the scrollbar off the width media queries read, so at a breakpoint it brings a layout that fits without ' +
  'it, and the taller one then comes back. Keep the scrollbar in both, with overflow-y: scroll on html, or remove the ' +
  '::-webkit-scrollbar style that makes it take room'

/**
 * What a page goes back and forth between, for the end of a finding.
 * @param seen the states it was seen in.
 * @returns the clause, empty for a page seen in one state only.
 */
export const statesClause = (seen: SeenStates): string => {
  const { states } = seen
  if (states.length <= 1) {
    return ''
  }
  const named: string = states
    .slice(0, NAMED_STATES)
    .map((state: LayoutState): string => written(state))
    .join('; ')
  const others: number = states.length - NAMED_STATES
  const more: string = others > 0 ? `; and ${String(others)} more` : ''
  const cause: string = isScrollbarLoop(seen) ? SCROLLBAR_CAUSE : ''
  return `; it goes through ${String(states.length)} states: ${named}${more}${cause}`
}
