// A pill-shaped label broken over several lines (rule `pill-wrapped`).
//
// A small label with round ends, such as a status or a count, is drawn for one line. Squeezed until it breaks, it turns
// into a lopsided blob, and its ends cut into the first and the last line. Nothing overflows and every word is readable,
// so no other rule sees it.
//
// A box counts as a pill where it paints a ground or a border and its radius reaches half its height. That height is the
// one it has, whatever it holds, or the one it would have on a single line, where its text is short enough for a label:
// a speech bubble is that round too, and holds sentences on purpose. A box as wide as it is tall is a disc rather than a
// pill. Controls and links pass, since a button may wrap on a phone, and so does a box that holds one, a box of several
// texts, such as a name above a role, and a line break the author wrote.

import {
  isPreformatted,
  linesOf,
  type PlacedWord,
  type TextBlock,
  textBlocksOf,
} from '#src/browser/layout/layout-lines'
import {
  hasBorderOn,
  isVisibleColor,
  type LayoutCorners,
  type LayoutNode,
  type LayoutRect,
  type LayoutSide,
  type LayoutSnapshot,
} from '#src/browser/layout/layout-snapshot'
import { ancestorsOf } from '#src/browser/layout/layout-text'
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'

/** The rule a wrapped pill is reported under. */
export const PILL_WRAPPED_RULE: string = 'pill-wrapped'

/** The most characters a label holds; a longer text is a sentence. */
const LABEL_CHARACTERS: number = 30

/** How much wider than tall a pill is at least. */
const PILL_PROPORTION: number = 1.5

const HALVES: number = 2

const SIDES: readonly LayoutSide[] = ['top', 'right', 'bottom', 'left']
const CORNERS: readonly (keyof LayoutCorners)[] = ['topLeft', 'topRight', 'bottomRight', 'bottomLeft']

// What a reader operates: a button may wrap where a label may not.
const OPERABLE_TAGS: ReadonlySet<string> = new Set<string>(['a', 'button', 'label', 'option', 'summary'])

const KEPT_BREAKS: ReadonlySet<string> = new Set<string>(['pre', 'pre-line', 'pre-wrap', 'break-spaces'])

const isOperable = (node: LayoutNode): boolean =>
  node.control !== undefined || node.field !== undefined || OPERABLE_TAGS.has(node.tag)

const isPainted = (node: LayoutNode): boolean =>
  isVisibleColor(node.backgroundColor) ||
  node.backgroundImage !== 'none' ||
  SIDES.some((side: LayoutSide): boolean => hasBorderOn(node, side))

const topsOf = (words: readonly PlacedWord[]): readonly number[] =>
  linesOf(words).map((line: readonly PlacedWord[]): number =>
    Math.min(...line.map(({ rect }: PlacedWord): number => rect.top)),
  )

const charactersOf = (words: readonly PlacedWord[]): number =>
  Math.round(words.reduce((sum: number, word: PlacedWord): number => sum + word.characters, 0))

// Whether the ends of a box are half circles, at the height it has or, for a label, at the height of one line.
const isPill = (node: LayoutNode, words: readonly PlacedWord[], tops: readonly number[]): boolean => {
  const [box, ...fragments]: readonly LayoutRect[] = node.rects
  if (box === undefined || fragments.length > 0) {
    return false
  }
  const height: number = box.bottom - box.top
  const oneLine: number = height - ((tops.at(-1) ?? 0) - (tops[0] ?? 0))
  const drawn: number = charactersOf(words) > LABEL_CHARACTERS ? height : oneLine
  const radius: number = Math.min(...CORNERS.map((corner: keyof LayoutCorners): number => node.corners[corner]))
  return box.right - box.left >= height * PILL_PROPORTION && radius * HALVES >= drawn
}

// The nearest box around a text that paints anything, the block of the text included.
const paintedBoxOf = (snapshot: LayoutSnapshot, block: LayoutNode): LayoutNode | undefined =>
  [block, ...ancestorsOf(snapshot, block)].find((node: LayoutNode): boolean => isPainted(node))

const isWithin = (snapshot: LayoutSnapshot, box: LayoutNode, node: LayoutNode): boolean =>
  node === box || ancestorsOf(snapshot, node).includes(box)

// Whether the box and what it holds are one plain text: nothing to operate, no second text and no written line break.
const isPlainLabel = (snapshot: LayoutSnapshot, box: LayoutNode, blocks: readonly TextBlock[]): boolean =>
  !(
    [box, ...ancestorsOf(snapshot, box)].some((node: LayoutNode): boolean => isOperable(node)) ||
    snapshot.nodes.some(
      (node: LayoutNode): boolean => (node.tag === 'br' || isOperable(node)) && isWithin(snapshot, box, node),
    )
  ) && blocks.filter(({ block }: TextBlock): boolean => isWithin(snapshot, box, block)).length === 1

/**
 * Every pill-shaped label whose text takes more than one line.
 * @param snapshot the measured page.
 * @returns one candidate per label, naming how many lines it takes.
 */
export const findWrappedPills = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => {
  const blocks: readonly TextBlock[] = textBlocksOf(snapshot)
  return blocks.flatMap(({ block, words }: TextBlock): readonly CandidateFinding[] => {
    const tops: readonly number[] = topsOf(words)
    if (tops.length < HALVES || KEPT_BREAKS.has(block.whiteSpace) || isPreformatted(snapshot, block)) {
      return []
    }
    const box: LayoutNode | undefined = paintedBoxOf(snapshot, block)
    return box === undefined || !isPill(box, words, tops) || !isPlainLabel(snapshot, box, blocks)
      ? []
      : [
          {
            rule: PILL_WRAPPED_RULE,
            subjects: [box],
            message:
              `a label with round ends broken over ${String(tops.length)} lines, which its shape is not drawn for; ` +
              `keep it on one line with white-space: nowrap, shorten it, or give the box smaller corners: ${box.label}`,
          },
        ]
  })
}
