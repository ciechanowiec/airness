// Promote only mechanically decidable axe incomplete results to failures; retain cases requiring visual judgment.
import { asRecord, asText, isArray } from '#src/json-shapes'

// The axe `incomplete` message keys that describe a defect rather than a question.
const DEFINITE_INCOMPLETE_KEYS: ReadonlySet<string> = new Set<string>(['equalRatio'])

// The rules whose every `incomplete` entry is a defect, whatever its message key. axe files
// `identical-links-same-purpose` nowhere else: it never reports a violation, only links that share one
// accessible name and lead to different addresses, leaving a human to judge whether the purposes match.
// 2.4.9 asks that the link text alone tell them apart, and a different name for each destination is the
// repair whatever a human would have judged, so the question has one answer an automated verdict can give.
const DEFINITE_INCOMPLETE_RULES: ReadonlySet<string> = new Set<string>(['identical-links-same-purpose'])

// A node's checks live under three keys, and which one carries the result depends on how the rule was
// composed rather than on anything the reader chose. Reading only `any` would miss a rule expressed as
// `all`, which is a silence of exactly the kind this module exists to remove.
const CHECK_KEYS: readonly string[] = ['any', 'all', 'none']

// A node names itself by CSS selector, and axe nests the selector when the node is inside an iframe.
// Joining rather than taking the first keeps a finding pointing at the element a reader has to open.
const TARGET_SEPARATOR: string = ' >>> '

const targetOf = (node: unknown): string => {
  const target: unknown = asRecord(node)['target']
  if (!isArray(target)) {
    return '(unknown element)'
  }
  const parts: readonly string[] = target.map((part: unknown): string => asText(part))
  return parts.length === 0 ? '(unknown element)' : parts.join(TARGET_SEPARATOR)
}

const checksOf = (node: unknown): readonly unknown[] =>
  CHECK_KEYS.flatMap((key: string): readonly unknown[] => {
    const checks: unknown = asRecord(node)[key]
    return isArray(checks) ? checks : []
  })

// The message axe itself wrote, rather than one restated here. A locale-aware runner returns the
// translated sentence, and a finding that quoted an English copy would disagree with the report the
// same run printed.
const describeCheck = (ruleId: string, node: unknown, check: unknown): string => {
  const message: string = asText(asRecord(check)['message'])
  const stated: string = message.length > 0 ? message : 'axe reported no message'
  return `${ruleId} on ${targetOf(node)}: ${stated}`
}

// axe names the reason it could not decide under `data.messageKey`, which is the only field here that
// is a stable identifier rather than prose: the message beside it is localised.
const messageKeyOf = (check: unknown): string => {
  const data: Record<string, unknown> = asRecord(asRecord(check)['data'])
  return asText(data['messageKey'])
}

const isDefinite = (ruleId: string, check: unknown): boolean =>
  DEFINITE_INCOMPLETE_RULES.has(ruleId) || DEFINITE_INCOMPLETE_KEYS.has(messageKeyOf(check))

const definiteChecks = (ruleId: string, node: unknown): readonly string[] =>
  checksOf(node)
    .filter((check: unknown): boolean => isDefinite(ruleId, check))
    .map((check: unknown): string => describeCheck(ruleId, node, check))

const definiteNodes = (result: unknown): readonly string[] => {
  const nodes: unknown = asRecord(result)['nodes']
  const ruleId: string = asText(asRecord(result)['id'])
  return isArray(nodes) ? nodes.flatMap((node: unknown): readonly string[] => definiteChecks(ruleId, node)) : []
}

// The contrast rules, and the reasons axe gives for leaving a text's contrast open that the pixels beneath it answer:
// a ground it cannot read as one colour - a gradient, an image, another box or a pseudo-element painted beneath the
// text, a text outside the viewport - and a single character it will not judge alone. Every other reason stays open:
// an icon glyph (`nonBmp`), which WCAG 1.4.11 judges as a graphic; a shadow (`complexTextShadows`,
// `fgOnShadowColor`, `shadowOnBgColor`), which changes the colour around every glyph; a colour axe could not parse;
// an empty field; and text another box covers (`elmPartiallyObscured`), which `text-overlap` judges.
const CONTRAST_RULES: ReadonlySet<string> = new Set<string>(['color-contrast', 'color-contrast-enhanced'])
const PIXEL_DECIDED_KEYS: ReadonlySet<string> = new Set<string>([
  'bgImage',
  'bgGradient',
  'imgNode',
  'bgOverlap',
  'elmPartiallyObscuring',
  'outsideViewport',
  'pseudoContent',
  'shortTextContent',
])

/** A text whose contrast axe left open for a reason the pixels beneath it can decide. */
export interface UndecidedContrast {
  /** The selector of its element in the page's own document. */
  readonly target: string
  /** axe's reason, its `messageKey`. */
  readonly reason: string
}

const undecidedOf = (node: unknown): readonly UndecidedContrast[] => {
  const target: unknown = asRecord(node)['target']
  // A target of several selectors lies in a frame or a shadow root the page's document cannot address.
  if (!isArray(target) || target.length !== 1 || typeof target[0] !== 'string') {
    return []
  }
  const selector: string = target[0]
  return checksOf(node)
    .map((check: unknown): string => messageKeyOf(check))
    .filter((key: string): boolean => PIXEL_DECIDED_KEYS.has(key))
    .slice(0, 1)
    .map((reason: string): UndecidedContrast => ({ target: selector, reason }))
}

/**
 * Pick the texts of an axe `incomplete` bucket whose contrast the pixels beneath them can decide. A text both contrast
 * rules left open, as they both run at AAA, is named once.
 * @param incomplete the `incomplete` array of an axe result.
 * @returns each text once, in the order axe reported them.
 */
export const undecidedContrastNodes = (incomplete: unknown): readonly UndecidedContrast[] => {
  const found: readonly UndecidedContrast[] = isArray(incomplete)
    ? incomplete
        .filter((result: unknown): boolean => CONTRAST_RULES.has(asText(asRecord(result)['id'])))
        .flatMap((result: unknown): readonly UndecidedContrast[] => {
          const nodes: unknown = asRecord(result)['nodes']
          return isArray(nodes) ? nodes.flatMap((node: unknown): readonly UndecidedContrast[] => undecidedOf(node)) : []
        })
    : []
  return found.filter(
    (entry: UndecidedContrast, index: number): boolean =>
      found.findIndex((other: UndecidedContrast): boolean => other.target === entry.target) === index,
  )
}

/**
 * Pick the entries of an axe `incomplete` bucket that are defects rather than open questions.
 *
 * Takes `unknown` rather than axe's own result type because this package declares no dependencies and
 * must not acquire one to read a shape it only ever inspects. The caller passes `scan.incomplete`
 * straight through.
 * @param incomplete the `incomplete` array of an axe result.
 * @returns one human-readable finding per definite defect, in the order axe reported them.
 */
export const findDefiniteIncomplete = (incomplete: unknown): readonly string[] =>
  isArray(incomplete) ? incomplete.flatMap((result: unknown): readonly string[] => definiteNodes(result)) : []
