// Text a missing value leaked into (rule `placeholder-text`).
//
// Code that turns a missing value into text shows it to the reader: `undefined`, `null`, `NaN`, `Invalid Date`,
// `[object Object]`. A template that kept an unfilled slot shows `{{count}} items`, and Thymeleaf shows a message
// key it could not resolve as `??checkout.title_en??`. The page still renders and logs no error, so nothing else
// fails. The rule reads the text nodes an element sets itself, as the reader sees them at rest:
// - a text node that is only `undefined`, `null` or `NaN`, which a framework renders from a value interpolated on
//   its own, as React renders `{String(total)}`;
// - a text node that holds `[object Object]`, `Invalid Date`, the word `NaN`, an unfilled `{{...}}` slot or a
//   `??...??` missing message key anywhere, as a template literal writes `Total: NaN EUR` into one node;
// - a text node that holds `lorem ipsum`, the filler a design is sketched with, which nobody replaced.
// The words `undefined` and `null` inside a sentence are prose, as in "a null result", and are left alone. Text in
// `code`, `pre`, `kbd`, `samp` and `var` shows code on purpose, and is left alone too, as is text no reader sees.
// A missing translation key looks like any dotted name, so it is not guessed at: a project makes its translation
// library show a missing key inside `{{...}}` or `??...??` markers, and the rule then reports it as a slot.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import type { LayoutNode, LayoutSnapshot } from './layout-snapshot.js'
import { ancestorsOf, isReadableText } from './layout-text.js'

/** The rule placeholder text is reported under. */
export const PLACEHOLDER_RULE: string = 'placeholder-text'

const WHOLE_PLACEHOLDERS: ReadonlySet<string> = new Set<string>(['undefined', 'null', 'NaN'])

const LEAKED_PLACEHOLDERS: readonly RegExp[] = [
  /\[object Object\]/u,
  /\bInvalid Date\b/u,
  /\bNaN\b/u,
  /\{\{[^{}]*\}\}/u,
  /\?\?[^?\s]+\?\?/u,
]

const FILLER: RegExp = /\blorem\s+ipsum\b/iu

const CODE_TAGS: ReadonlySet<string> = new Set<string>(['code', 'pre', 'kbd', 'samp', 'var'])

// The placeholder one text node shows, if it shows one.
const placeholderIn = (text: string): string | undefined =>
  WHOLE_PLACEHOLDERS.has(text)
    ? text
    : LEAKED_PLACEHOLDERS.map((pattern: RegExp): string | undefined => pattern.exec(text)?.[0]).find(
        (match: string | undefined): boolean => match !== undefined,
      )

// What is wrong with the text one text node shows, if anything is.
const defectIn = (text: string): string | undefined => {
  const placeholder: string | undefined = placeholderIn(text)
  if (placeholder !== undefined) {
    return `text shows "${placeholder}", a value that never reached it`
  }
  const filler: string | undefined = FILLER.exec(text)?.[0]
  return filler === undefined ? undefined : `text shows "${filler}", filler nobody replaced with the page's own words`
}

const isShowingCode = (snapshot: LayoutSnapshot, node: LayoutNode): boolean =>
  [node, ...ancestorsOf(snapshot, node)].some((element: LayoutNode): boolean => CODE_TAGS.has(element.tag))

/**
 * Every element whose own readable text shows a value that never reached it, or filler nobody replaced.
 * @param snapshot the measured page.
 * @returns one candidate per element, naming the first placeholder it shows.
 */
export const findPlaceholderText = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  snapshot.nodes.flatMap((node: LayoutNode): readonly CandidateFinding[] => {
    const defect: string | undefined = node.ownTexts
      .map((text: string): string | undefined => defectIn(text))
      .find((found: string | undefined): boolean => found !== undefined)
    return defect === undefined || !isReadableText(snapshot, node) || isShowingCode(snapshot, node)
      ? []
      : [
          {
            rule: PLACEHOLDER_RULE,
            subjects: [node],
            message: `${defect}: ${node.label}`,
          },
        ]
  })
