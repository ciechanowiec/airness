// The element rules on what a page tells a reader and a browser: labels, placeholders, where links lead, the picture
// the page is waited for, emoji used as icons, the space between lines and around headings, and labels with round ends.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import { EMOJI_ICON_RULE, findEmojiIcons } from './layout-emoji.js'
import {
  FIELD_LABEL_RULE,
  findFaintPlaceholders,
  findUnlabelledFields,
  PLACEHOLDER_CONTRAST_RULE,
} from './layout-labels.js'
import { findLazyLargest, LAZY_IMAGE_RULE } from './layout-lazy.js'
import { DEAD_LINK_RULE, findDeadLinks } from './layout-links.js'
import type { LayoutSnapshot } from './layout-snapshot.js'
import { findCrampedLines, findDetachedHeadings, HEADING_DETACHED_RULE, LINE_CRAMPED_RULE } from './layout-spacing.js'
import { findWrappedPills, PILL_WRAPPED_RULE } from './shapes/layout-pills.js'

/** The rules, by their names. */
export const DESIGN_RULES: readonly string[] = [
  FIELD_LABEL_RULE,
  PLACEHOLDER_CONTRAST_RULE,
  DEAD_LINK_RULE,
  LAZY_IMAGE_RULE,
  EMOJI_ICON_RULE,
  LINE_CRAMPED_RULE,
  HEADING_DETACHED_RULE,
  PILL_WRAPPED_RULE,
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
  ...findEmojiIcons(snapshot),
  ...findCrampedLines(snapshot),
  ...findDetachedHeadings(snapshot),
  ...findWrappedPills(snapshot),
]
