// An ordinary word of a table cell drawn over several lines, or of any other text a letter or two to a line
// (rule `word-broken`).
//
// A table of fixed layout gives its columns the widths it was told, whatever they hold, and `overflow-wrap` or
// `word-break` lets a word break where a line runs out of room. A column too narrow for its words then draws a name
// two letters to a line: nothing overflows and nothing is cut off, so every rule that looks for lost text passes a
// column no one can read.
//
// The page reports each run of letters of a cell's text that it draws in more than one box, with the characters set
// beside it. The rule here decides which of them a reader sees as a broken word. A word that carries its own break,
// at a soft hyphen, a `<wbr>` or where the browser hyphenates, is set as its author asked. A part of an address, a
// path or an identifier has no better place to break. Chinese or Thai breaks between any two characters or where only
// a dictionary knows, and a word longer than any column can be asked to hold breaks in the best layout.
//
// Outside a table a long word of a heading may break once on a narrow phone, which a reader follows. Only a word drawn
// two letters to a line or fewer is judged there, the mark of a flex or grid item squeezed to nothing by its neighbours.

import { clipOf, intersectionOf, isInTransparent, visibleRectsOf } from '#src/browser/layout/layout-clip'
import { isPreformatted } from '#src/browser/layout/layout-lines'
import {
  hasArea,
  isInTurn,
  type LayoutNode,
  type LayoutRect,
  type LayoutSnapshot,
  type SplitWord,
} from '#src/browser/layout/layout-snapshot'
import { isReadableText } from '#src/browser/layout/layout-text'
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import { isInCell } from './layout-breaks.js'

/** The rule a broken word is reported under. */
export const WORD_BROKEN_RULE: string = 'word-broken'

/** The longest word, in letters, a column of a table is asked to hold on one line. */
const MAXIMUM_WORD_LETTERS: number = 20

/** The shortest word, in letters, judged outside a table, where one of three letters over two lines tells little. */
const MINIMUM_SQUEEZED_LETTERS: number = 4

/** How many letters to a line, on average, mark a word outside a table as squeezed. */
const SQUEEZED_LINE_LETTERS: number = 2

/** Two boxes lie on one line when they share at least half the height of the shorter one. */
const LINE_OVERLAP_SHARE: number = 0.5

const HORIZONTAL_WRITING: string = 'horizontal-tb'

/** A node of the page as the search for what stands beside a word walks it. */
export interface FlowNode {
  readonly nodeType: number
  readonly textContent: string | null
  readonly tagName?: string
  readonly parentElement: FlowNode | null
  readonly nextSibling: FlowNode | null
  readonly previousSibling: FlowNode | null
}

/** The place of a run of characters in the text of its node. */
export interface TextRun {
  readonly start: number
  readonly end: number
}

/** The steps that read outwards from a node, each handed the others. */
export interface BesideTools {
  readonly flowTextOf: (node: FlowNode) => string
  readonly textBeside: (node: FlowNode, isAfter: boolean, tools: BesideTools) => string
}

// The browser global the page functions below read, declared for the reason `settle.ts` records.
declare const getComputedStyle: (element: FlowNode) => { readonly getPropertyValue: (property: string) => string }

/**
 * What a node adds to the text of the line it lies in.
 * @param node the node.
 * @returns the text of a text node or of an inline element, a zero-width space for the `<wbr>` that stands for one, no
 * text for a comment or an element that draws nothing, and a space for a line break or a block, which ends the line.
 */
export const flowTextOf = (node: FlowNode): string => {
  const elementNode: number = 1
  const textNode: number = 3
  const text: string = node.textContent ?? ''
  if (node.nodeType !== elementNode) {
    return node.nodeType === textNode ? text : ''
  }
  const zeroWidthSpace: string = '\u{200B}'
  const byTag: Readonly<Record<string, string>> = { BR: ' ', WBR: zeroWidthSpace }
  const byDisplay: Readonly<Record<string, string>> = { inline: text, contents: text, none: '' }
  return byTag[node.tagName ?? ''] ?? byDisplay[getComputedStyle(node).getPropertyValue('display')] ?? ' '
}

/**
 * The text set beside a node on its line with nothing between them, read outwards through the inline elements
 * around it, as `ann` in `ann<b>@example.com</b>` stands beside `@example.com`.
 * @param node the node to look beside.
 * @param isAfter whether to read what follows it rather than what precedes it.
 * @param tools the steps that read one node, and this step for the next node outwards.
 * @returns the text, at least up to its first space, or nothing where the block ends there.
 */
export const textBeside = (node: FlowNode, isAfter: boolean, tools: BesideTools): string => {
  const beside: FlowNode | null = isAfter ? node.nextSibling : node.previousSibling
  if (beside === null) {
    const parent: FlowNode | null = node.parentElement
    const isInline: boolean = parent !== null && getComputedStyle(parent).getPropertyValue('display') === 'inline'
    return isInline && parent !== null ? tools.textBeside(parent, isAfter, tools) : ''
  }
  const text: string = tools.flowTextOf(beside)
  const further: string = /\s/u.test(text) ? '' : tools.textBeside(beside, isAfter, tools)
  return isAfter ? `${text}${further}` : `${further}${text}`
}

/**
 * A word with every character set against it. A token ends at a space, and runs on into the elements beside its text
 * node where the node ends without one.
 * @param node the text node that holds the word.
 * @param run where the word lies in it.
 * @param tools the steps that read what stands beside the node.
 * @returns the characters up to the spaces around the word.
 */
export const tokenAround = (node: FlowNode, run: TextRun, tools: BesideTools): string => {
  const text: string = node.textContent ?? ''
  const before: string = `${tools.textBeside(node, false, tools)}${text.slice(0, run.start)}`
  const after: string = `${text.slice(run.end)}${tools.textBeside(node, true, tools)}`
  return `${before.split(/\s/u).at(-1) ?? ''}${text.slice(run.start, run.end)}${after.split(/\s/u, 1)[0] ?? ''}`
}

// The scripts that part words with spaces and break a line inside one only for want of room. Every other script is
// left alone, those that break between any two characters, such as Chinese, Japanese, Korean, Thai, Lao, Khmer and
// Myanmar, among them.
const SPACED_SCRIPTS: RegExp =
  /^[\p{Script=Latin}\p{Script=Greek}\p{Script=Cyrillic}\p{Script=Armenian}\p{Script=Georgian}\p{Script=Hebrew}\p{Script=Arabic}\p{M}]+$/u

// What a sentence sets against a word without making it part of an address or an identifier: quotation marks,
// brackets, the marks that end a clause, a dash, a footnote star and a pictograph such as the arrow of a sorted
// column. A leading full stop is no such mark, since it starts a file name.
const OPENING: RegExp = /[\p{Ps}\p{Pi}\p{Pf}\p{So}"'\u{A1}\u{BF}\u{2013}\u{2014}*]/u
const CLOSING: RegExp = /[\p{Pe}\p{Pi}\p{Pf}\p{So}"'.,;:!?\u{2026}\u{2013}\u{2014}*]/u

// Letters, with the apostrophe that joins two parts of one name.
const JOINED_LETTERS: RegExp = /^[\p{L}\p{M}]+(?:['\p{Pf}][\p{L}\p{M}]+)*$/u

// A capital after a small letter marks an identifier or a brand, such as `orderStatus`.
const INNER_CAPITAL: RegExp = /\p{Ll}\p{M}*\p{Lu}/u

const MARKS: RegExp = /\p{M}/gu

const lettersOf = (word: string): number => Array.from(word.normalize('NFC').replaceAll(MARKS, '')).length

const coreOf = (token: string): string => {
  const characters: readonly string[] = Array.from(token)
  const start: number = characters.findIndex((character: string): boolean => !OPENING.test(character))
  const end: number = characters.findLastIndex((character: string): boolean => !CLOSING.test(character))
  return characters.slice(Math.max(start, 0), end + 1).join('')
}

const isOrdinaryWord = (split: SplitWord): boolean => {
  const core: string = coreOf(split.token)
  return (
    SPACED_SCRIPTS.test(split.word) &&
    JOINED_LETTERS.test(core) &&
    !INNER_CAPITAL.test(core) &&
    split.hyphens !== 'auto' &&
    lettersOf(split.word) <= MAXIMUM_WORD_LETTERS
  )
}

const isBesideOnLine = (first: LayoutRect, second: LayoutRect): boolean =>
  Math.min(first.bottom, second.bottom) - Math.max(first.top, second.top) >=
  Math.min(first.bottom - first.top, second.bottom - second.top) * LINE_OVERLAP_SHARE

// The lines a word's boxes lie on. A first letter set larger, a fallback font and a run read from right to left each
// draw one line in several boxes, whose tops may differ, so boxes are told apart by how much of their height they share.
const linesOf = (rects: readonly LayoutRect[]): number =>
  rects.filter(
    (rect: LayoutRect, index: number): boolean =>
      !rects.slice(0, index).some((earlier: LayoutRect): boolean => isBesideOnLine(earlier, rect)),
  ).length

// What of the word shows once its own element and every ancestor that clips has cut it.
const shownRectsOf = (snapshot: LayoutSnapshot, node: LayoutNode, split: SplitWord): readonly LayoutRect[] => {
  const own: LayoutRect | undefined = clipOf(node)
  const rects: readonly LayoutRect[] =
    own === undefined ? split.rects : split.rects.map((rect: LayoutRect): LayoutRect => intersectionOf(rect, own))
  return visibleRectsOf(
    snapshot,
    node,
    rects.filter((rect: LayoutRect): boolean => hasArea(rect)),
  )
}

const isJudged = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  node.splitWords.length > 0 &&
  isReadableText(snapshot, node) &&
  node.flow.writingMode === HORIZONTAL_WRITING &&
  !isPreformatted(snapshot, node) &&
  !isInTransparent(snapshot, node) &&
  !isInTurn(snapshot, node)

const IN_CELL: string = 'in a table cell; widen the column, or let the table scroll sideways'
const OUTSIDE_CELL: string = 'of two letters or fewer; give the text room, such as a line of its own'

interface BrokenWord {
  readonly word: string
  readonly lines: number
}

const isSqueezed = (broken: BrokenWord): boolean => {
  const letters: number = lettersOf(broken.word)
  return letters >= MINIMUM_SQUEEZED_LETTERS && letters <= broken.lines * SQUEEZED_LINE_LETTERS
}

const furtherText = (count: number): string => (count === 0 ? '' : ` and ${String(count)} more`)

/**
 * Ordinary words of a table cell drawn over two lines or more, and of any other text drawn two letters to a line or
 * fewer (rule `word-broken`).
 * @param snapshot the measured page.
 * @returns one candidate per element that sets such a word, naming its first and how many lines it takes.
 */
export const findBrokenWords = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  snapshot.nodes
    .filter((node: LayoutNode): boolean => isJudged(snapshot, node))
    .flatMap((node: LayoutNode): readonly CandidateFinding[] => {
      const isOfCell: boolean = isInCell(snapshot, node)
      const broken: readonly BrokenWord[] = node.splitWords
        .filter((split: SplitWord): boolean => isOrdinaryWord(split))
        .map(
          (split: SplitWord): BrokenWord => ({
            word: split.word,
            lines: linesOf(shownRectsOf(snapshot, node, split)),
          }),
        )
        .filter((each: BrokenWord): boolean => (isOfCell ? each.lines > 1 : isSqueezed(each)))
      const [first] = broken
      return first === undefined
        ? []
        : [
            {
              rule: WORD_BROKEN_RULE,
              subjects: [node],
              message:
                `"${first.word}"${furtherText(broken.length - 1)} broken over ${String(first.lines)} lines ` +
                `${isOfCell ? IN_CELL : OUTSIDE_CELL}: ${node.label}`,
            },
          ]
    })
