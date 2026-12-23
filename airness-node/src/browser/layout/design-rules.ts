// The element rules on what a page tells a reader and a browser: labels, placeholders, where links lead, and the
// picture the page is waited for.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import {
  FIELD_LABEL_RULE,
  findFaintPlaceholders,
  findUnlabelledFields,
  PLACEHOLDER_CONTRAST_RULE,
} from './layout-labels.js'
import { findLazyLargest, LAZY_IMAGE_RULE } from './layout-lazy.js'
import { DEAD_LINK_RULE, findDeadLinks } from './layout-links.js'
import type { LayoutSnapshot } from './layout-snapshot.js'

/** The rules, by their names. */
export const DESIGN_RULES: readonly string[] = [
  FIELD_LABEL_RULE,
  PLACEHOLDER_CONTRAST_RULE,
  DEAD_LINK_RULE,
  LAZY_IMAGE_RULE,
]

/**
 * Everything these rules find on one page.
 * @param snapshot the measured page.
 * @returns the candidates, before exemptions.
 */
export const designCandidates = (snapshot: LayoutSnapshot): readonly CandidateFinding[] => [
  ...findUnlabelledFields(snapshot),
  ...findFaintPlaceholders(snapshot),
  ...findDeadLinks(snapshot),
  ...findLazyLargest(snapshot),
]
