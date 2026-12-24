// An emoji standing in for an icon in a button, a link or a heading (rule `emoji-icon`).
//
// Every system draws its own emoji, in its own colours and at its own size, so a control that carries one looks
// different on each, ignores the colour of the text beside it and a dark theme, and is read out by a screen reader
// under a name nobody chose, such as "wastebasket". An icon is a drawing the project ships. Only an emoji at an edge of
// a short label stands for an icon; one inside a sentence is part of what somebody wrote. A group of many different
// emoji is a picker, whose emoji are what it offers, and a flag names a country no icon would name better.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import { isAncestorOf, type LayoutNode, type LayoutSnapshot } from './layout-snapshot.js'
import { ancestorsOf } from './layout-text.js'

/** The rule an emoji used as an icon is reported under. */
export const EMOJI_ICON_RULE: string = 'emoji-icon'

const LONGEST_LABEL: number = 40
const PICKER_SIZE: number = 6
const PICKER_LEVELS: number = 2

const LABELLED: ReadonlySet<string> = new Set<string>(['a', 'button', 'summary', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6'])

const ONE: string =
  String.raw`(?:(?!\p{Regional_Indicator})\p{Emoji_Presentation}|\p{Extended_Pictographic}\uFE0F)` +
  String.raw`[\uFE0F\p{Emoji_Modifier}]*`
const EMOJI: string = String.raw`${ONE}(?:\u200D\p{Extended_Pictographic}[\uFE0F\p{Emoji_Modifier}]*)*`

// A symbol its author asked to be drawn as text, in the colour and the face of what stands around it.
const AS_TEXT: RegExp = /.\u{FE0E}/gu

const AT_EDGE: RegExp = new RegExp(`^${EMOJI}|${EMOJI}$`, 'u')
const ALONE: RegExp = new RegExp(`^${EMOJI}$`, 'u')

/** A control or heading, and the text it shows. */
interface Labelled {
  readonly node: LayoutNode
  readonly text: string
}

const isDrawn = (node: LayoutNode): boolean => node.visibility === 'visible' && node.textRects.length > 0

const labelledOn = (snapshot: LayoutSnapshot): readonly Labelled[] =>
  snapshot.nodes
    .filter((node: LayoutNode): boolean => LABELLED.has(node.tag) || node.control === 'button')
    .map(
      (node: LayoutNode): Labelled => ({
        node,
        text: snapshot.nodes
          .filter(
            (inner: LayoutNode): boolean => isDrawn(inner) && (inner === node || isAncestorOf(snapshot, node, inner)),
          )
          .flatMap((inner: LayoutNode): readonly string[] => inner.ownTexts)
          .join(' ')
          .replaceAll(AS_TEXT, '-')
          .trim(),
      }),
    )

// Whether a control that shows one emoji and nothing else is one of many different ones around it.
const isInPicker = (snapshot: LayoutSnapshot, { node, text }: Labelled, all: readonly Labelled[]): boolean => {
  const group: LayoutNode | undefined = ancestorsOf(snapshot, node).slice(0, PICKER_LEVELS).at(-1)
  return (
    ALONE.test(text) &&
    group !== undefined &&
    new Set<string>(
      all
        .filter((other: Labelled): boolean => ALONE.test(other.text) && isAncestorOf(snapshot, group, other.node))
        .map((other: Labelled): string => other.text),
    ).size >= PICKER_SIZE
  )
}

/**
 * Every button, link and heading whose short label starts or ends with an emoji.
 * @param snapshot the measured page.
 * @returns one candidate per control or heading, the outermost where one holds another.
 */
export const findEmojiIcons = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => {
  const all: readonly Labelled[] = labelledOn(snapshot)
  const found: readonly Labelled[] = all.filter(
    (labelled: Labelled): boolean =>
      labelled.text.length <= LONGEST_LABEL && AT_EDGE.test(labelled.text) && !isInPicker(snapshot, labelled, all),
  )
  return found
    .filter(
      ({ node }: Labelled): boolean =>
        !found.some((other: Labelled): boolean => isAncestorOf(snapshot, other.node, node)),
    )
    .map(
      ({ node, text }: Labelled): CandidateFinding => ({
        rule: EMOJI_ICON_RULE,
        subjects: [node],
        message:
          `"${text}" uses an emoji as an icon, which every system draws its own way; draw it as an SVG in the colour of ` +
          `the text: ${node.label}`,
      }),
    )
}
