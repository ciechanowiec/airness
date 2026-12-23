// Running text set in capitals (rule `uppercase-text`).
//
// Capitals give every word the same rectangular outline, so a sentence set in them is read letter by letter. A label
// of a few words carries them well, and running text does not. The two are told apart by length, not by a guess at
// what the text is for: a block whose capitals run past 80 characters, more than the longest line the `line-length`
// rule allows, always takes two lines or more, which no button, tab, badge or section label does. Capitals set by
// `text-transform` and capitals typed into the text count alike. Text of a script without case, such as Arabic or
// Chinese, has none. Text of 24 CSS pixels and more, which WCAG calls large, is a heading or a poster rather than
// running text, and preformatted text, code and form controls keep their own case, so none of these is judged.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import {
  isPreformatted,
  MAXIMUM_LINE_CHARACTERS,
  type PlacedWord,
  type TextBlock,
  textBlocksOf,
} from './layout-lines.js'
import type { LayoutSnapshot } from './layout-snapshot.js'

/** The rule running text in capitals is reported under. */
export const UPPERCASE_TEXT_RULE: string = 'uppercase-text'

/** The size, in CSS pixels, from which WCAG calls text large. */
const LARGE_TEXT_SIZE: number = 24

const capitalsIn = (words: readonly PlacedWord[]): number =>
  Math.round(
    words
      .filter((word: PlacedWord): boolean => word.isCapital && word.fontSize < LARGE_TEXT_SIZE)
      .reduce((sum: number, word: PlacedWord): number => sum + word.characters, 0),
  )

/**
 * Every block of running text set in capitals.
 * @param snapshot the measured page.
 * @returns one candidate per block, naming how many characters it sets in capitals.
 */
export const findUppercaseText = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  textBlocksOf(snapshot)
    .filter(({ block }: TextBlock): boolean => !isPreformatted(snapshot, block))
    .flatMap(({ block, words }: TextBlock): readonly CandidateFinding[] => {
      const capitals: number = capitalsIn(words)
      return capitals <= MAXIMUM_LINE_CHARACTERS
        ? []
        : [
            {
              rule: UPPERCASE_TEXT_RULE,
              subjects: [block],
              message:
                `running text of ${String(capitals)} characters set in capitals, which are read letter by letter; ` +
                `set it in sentence case: ${block.label}`,
            },
          ]
    })
