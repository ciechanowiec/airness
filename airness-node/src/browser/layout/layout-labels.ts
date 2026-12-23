// What tells a reader what to type into a field: a label they can see (rule `field-label`) and a placeholder they can
// read (rule `placeholder-contrast`).
//
// A placeholder is no label. It vanishes with the first character, just when a reader checks what they have typed, and
// axe accepts it as a name all the same. A name only a screen reader hears, by `aria-label` or a visually hidden
// label, leaves everybody else to guess. A placeholder is text like any other, held to the 4.5:1 of WCAG 1.4.3, or 3:1
// where it is large, which axe does not measure and browsers miss by default once a theme lightens it.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import { contrastRatio, luminanceAt } from '#src/browser/scan/pixel-contrast'
import type { EntryFacts } from './layout-facts.js'
import type { LayoutNode, LayoutSnapshot } from './layout-snapshot.js'
import { isRendered } from './media-rules.js'

/** The rule a field no visible text names is reported under. */
export const FIELD_LABEL_RULE: string = 'field-label'

/** The rule a placeholder too faint to read is reported under. */
export const PLACEHOLDER_CONTRAST_RULE: string = 'placeholder-contrast'

const TEXT_CONTRAST: number = 4.5
const LARGE_TEXT_CONTRAST: number = 3
const LARGE_TEXT_SIZE: number = 24
const RATIO_DIGITS: number = 2

const judgedEntries = (
  snapshot: LayoutSnapshot,
  judge: (entry: EntryFacts, node: LayoutNode) => CandidateFinding | undefined,
): readonly CandidateFinding[] =>
  snapshot.design.entries.flatMap((entry: EntryFacts): readonly CandidateFinding[] => {
    const node: LayoutNode | undefined = snapshot.nodes[entry.node]
    const finding: CandidateFinding | undefined =
      node === undefined || !isRendered(snapshot, node) ? undefined : judge(entry, node)
    return finding === undefined ? [] : [finding]
  })

/**
 * Every rendered field a reader types into that no text they can see names.
 * @param snapshot the measured page.
 * @returns one candidate per field.
 */
export const findUnlabelledFields = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  judgedEntries(snapshot, (entry: EntryFacts, node: LayoutNode): CandidateFinding | undefined =>
    entry.isLabelled
      ? undefined
      : {
          rule: FIELD_LABEL_RULE,
          subjects: [node],
          message:
            (entry.placeholder === ''
              ? 'nothing a reader sees says what this field is for'
              : `only the placeholder "${entry.placeholder}" says what this field is for, and it goes as they type`) +
            `; give it a visible label: ${node.label}`,
        },
  )

/**
 * Every shown placeholder that stands out too little from what it is drawn on.
 * @param snapshot the measured page.
 * @returns one candidate per field, with the contrast measured and the one asked for.
 */
export const findFaintPlaceholders = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  judgedEntries(snapshot, (entry: EntryFacts, node: LayoutNode): CandidateFinding | undefined => {
    if (entry.colors === undefined) {
      return undefined
    }
    const [text, ground] = entry.colors
    const ratio: number = contrastRatio(luminanceAt(text, 0), luminanceAt(ground, 0))
    const required: number = node.fontSize >= LARGE_TEXT_SIZE ? LARGE_TEXT_CONTRAST : TEXT_CONTRAST
    return ratio >= required
      ? undefined
      : {
          rule: PLACEHOLDER_CONTRAST_RULE,
          subjects: [node],
          message:
            `the placeholder "${entry.placeholder}" contrasts ${ratio.toFixed(RATIO_DIGITS)}:1 with its field, below ` +
            `${String(required)}:1: ${node.label}`,
        }
  })
