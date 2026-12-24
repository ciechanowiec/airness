// How close a page sets its lines (rule `line-cramped`) and its headings (rule `heading-detached`).
//
// Lines set too close make a reader lose the next one on the way back from the end of the last. Design guides ask for
// about 1.5 times the font size and WCAG 1.4.12 only that a page survives it, so the floor here fails nothing but text
// that is plainly cramped, and only running text: a label of two lines reads well at any distance. A heading belongs to
// the text it opens, and the space around it says so before a word is read, so one that stands closer to the paragraph
// above reads as that paragraph's last line. Only a heading between two paragraphs is judged. A label above a title, a
// picture beside it or a card that starts with it sets other distances for good reasons.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import { isPreformatted, linesOf, type PlacedWord, type TextBlock, textBlocksOf } from './layout-lines.js'
import {
  hasArea,
  hasPaintedBox,
  isAncestorOf,
  type LayoutNode,
  type LayoutRect,
  type LayoutSnapshot,
} from './layout-snapshot.js'
import { ancestorsOf } from './layout-text.js'
import { isRendered } from './media-rules.js'

/** The rule running text with its lines too close together is reported under. */
export const LINE_CRAMPED_RULE: string = 'line-cramped'

/** The rule a heading closer to the text above it than to its own is reported under. */
export const HEADING_DETACHED_RULE: string = 'heading-detached'

const MINIMUM_LINE_DISTANCE: number = 1.25
const RUNNING_LINES: number = 3
const RUNNING_CHARACTERS: number = 120
const DISPLAY_SIZE: number = 24
const HALF: number = 0.5
const RATIO_DIGITS: number = 2

const HEADING: RegExp = /^h[1-6]$/u
const SECTION_HEADING: RegExp = /^h[2-6]$/u

// Where text is set to be scanned rather than read, or set by something else than the page.
const UNREAD: ReadonlySet<string> = new Set<string>(['nav', 'button', 'summary', 'td', 'th', 'dt', 'label'])

const isWithin = (snapshot: LayoutSnapshot, node: LayoutNode, isPlace: (tag: string) => boolean): boolean =>
  [node, ...ancestorsOf(snapshot, node)].some((place: LayoutNode): boolean => isPlace(place.tag))

const charactersOf = (words: readonly PlacedWord[]): number =>
  words.reduce((sum: number, word: PlacedWord): number => sum + word.characters, 0)

const middleOf = (line: readonly PlacedWord[]): number =>
  line.reduce((sum: number, { rect }: PlacedWord): number => sum + (rect.top + rect.bottom) * HALF, 0) / line.length

// How far apart the lines of a block stand, as a share of its font size: what its style asks for, or what was drawn
// where that is more, as a larger inline element makes it.
const lineDistanceOf = (block: LayoutNode, lines: readonly (readonly PlacedWord[])[]): number => {
  const first: number = middleOf(lines[0] ?? [])
  const last: number = middleOf(lines.at(-1) ?? [])
  return Math.max(block.lineHeight, (last - first) / (lines.length - 1)) / block.fontSize
}

const isRunningText = (snapshot: LayoutSnapshot, { block, words }: TextBlock): boolean =>
  charactersOf(words) >= RUNNING_CHARACTERS &&
  block.fontSize < DISPLAY_SIZE &&
  block.flow.writingMode === 'horizontal-tb' &&
  !isPreformatted(snapshot, block) &&
  !isWithin(snapshot, block, (tag: string): boolean => HEADING.test(tag) || UNREAD.has(tag))

/**
 * Every block of running text whose lines stand less than 1.25 times its font size apart.
 * @param snapshot the measured page.
 * @returns one candidate per block of three lines or more.
 */
export const findCrampedLines = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  textBlocksOf(snapshot)
    .filter((text: TextBlock): boolean => isRunningText(snapshot, text))
    .flatMap(({ block, words }: TextBlock): readonly CandidateFinding[] => {
      const lines: readonly (readonly PlacedWord[])[] = linesOf(words)
      const distance: number = lines.length < RUNNING_LINES ? MINIMUM_LINE_DISTANCE : lineDistanceOf(block, lines)
      return distance >= MINIMUM_LINE_DISTANCE
        ? []
        : [
            {
              rule: LINE_CRAMPED_RULE,
              subjects: [block],
              message:
                `lines of running text stand ${distance.toFixed(RATIO_DIGITS)} times the font size apart, below ` +
                `${String(MINIMUM_LINE_DISTANCE)}, over ${String(lines.length)} lines; set a line-height of about 1.5: ` +
                block.label,
            },
          ]
    })

// The characters a paragraph runs on for without a link or another element in between, which a line of links, names and
// dates beside a title does not.
const PARAGRAPH_CHARACTERS: number = 40
const CLOSER_SHARE: number = 0.75
const MINIMUM_SPACE: number = 8
const TOUCHING: number = 2

const DRAWN_TAGS: ReadonlySet<string> = new Set<string>(['svg', 'canvas', 'hr', 'input', 'select', 'textarea'])

const NO_PARAGRAPH: ReadonlySet<string> = new Set<string>([...UNREAD, 'a', 'table', 'figcaption', 'pre', 'code'])

/** Something the page shows, and where. */
interface Shown {
  readonly node: LayoutNode
  readonly box: LayoutRect
  readonly isParagraph: boolean
}

const unionOf = (rects: readonly LayoutRect[]): LayoutRect => ({
  left: Math.min(...rects.map((rect: LayoutRect): number => rect.left)),
  top: Math.min(...rects.map((rect: LayoutRect): number => rect.top)),
  right: Math.max(...rects.map((rect: LayoutRect): number => rect.right)),
  bottom: Math.max(...rects.map((rect: LayoutRect): number => rect.bottom)),
})

const shownOn = (snapshot: LayoutSnapshot): readonly Shown[] => [
  ...textBlocksOf(snapshot).map(
    ({ block, words }: TextBlock): Shown => ({
      node: block,
      box: unionOf(words.map((word: PlacedWord): LayoutRect => word.rect)),
      isParagraph:
        block.ownTexts.some((text: string): boolean => text.length > PARAGRAPH_CHARACTERS) &&
        !isWithin(snapshot, block, (tag: string): boolean => HEADING.test(tag) || NO_PARAGRAPH.has(tag)),
    }),
  ),
  ...snapshot.nodes
    .filter(
      (node: LayoutNode): boolean =>
        (node.media !== undefined || DRAWN_TAGS.has(node.tag)) && isRendered(snapshot, node),
    )
    .map((node: LayoutNode): Shown => ({ node, box: unionOf(node.rects.filter(hasArea)), isParagraph: false })),
]

// Whether something drawn around either of two elements, and not around both, sets them apart: a card, a band, a rule.
const isSetApart = (snapshot: LayoutSnapshot, first: LayoutNode, second: LayoutNode): boolean =>
  (
    [
      [first, second],
      [second, first],
    ] as const
  ).some(([node, other]: readonly [LayoutNode, LayoutNode]): boolean =>
    [node, ...ancestorsOf(snapshot, node)]
      .filter((around: LayoutNode): boolean => around !== other && !isAncestorOf(snapshot, around, other))
      .some((around: LayoutNode): boolean => hasPaintedBox(snapshot, around)),
  )

/** What a heading stands between, and the space to each. */
interface Surroundings {
  readonly above: number
  readonly below: number
}

const surroundingsOf = (snapshot: LayoutSnapshot, heading: Shown, all: readonly Shown[]): Surroundings | undefined => {
  const beside: readonly Shown[] = all.filter(
    ({ node, box }: Shown): boolean =>
      node !== heading.node &&
      !isAncestorOf(snapshot, heading.node, node) &&
      box.right > heading.box.left &&
      box.left < heading.box.right,
  )
  const above: Shown | undefined = beside
    .filter(({ box }: Shown): boolean => box.bottom <= heading.box.top + TOUCHING)
    .toSorted((first: Shown, second: Shown): number => second.box.bottom - first.box.bottom)[0]
  const below: Shown | undefined = beside
    .filter(({ box }: Shown): boolean => box.top >= heading.box.bottom - TOUCHING)
    .toSorted((first: Shown, second: Shown): number => first.box.top - second.box.top)[0]
  return above?.isParagraph !== true || below?.isParagraph !== true || isSetApart(snapshot, above.node, heading.node)
    ? undefined
    : { above: heading.box.top - above.box.bottom, below: below.box.top - heading.box.bottom }
}

/**
 * Every heading between two paragraphs that stands clearly closer to the one above than to the one it opens.
 * @param snapshot the measured page.
 * @returns one candidate per heading, with both distances.
 */
export const findDetachedHeadings = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => {
  const all: readonly Shown[] = shownOn(snapshot)
  return all
    .filter(({ node }: Shown): boolean => SECTION_HEADING.test(node.tag))
    .flatMap((heading: Shown): readonly CandidateFinding[] => {
      const space: Surroundings | undefined = surroundingsOf(snapshot, heading, all)
      return space === undefined || space.below < MINIMUM_SPACE || space.above >= space.below * CLOSER_SHARE
        ? []
        : [
            {
              rule: HEADING_DETACHED_RULE,
              subjects: [heading.node],
              message:
                `a heading stands ${String(space.above)}px below the text above it and ${String(space.below)}px above its ` +
                `own; give it more space above than below: ${heading.node.label}`,
            },
          ]
    })
}
