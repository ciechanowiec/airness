// The levels a project holds the accessibility rules WCAG sets twice to: the size of a pointer target, the contrast of
// text and how much of a focused control may lie under pinned content, each at WCAG's AA unless the project raises it
// to AAA.
/** The level a project holds one of those rules to: WCAG's AA, or its enhanced AAA. */
export type AccessibilityLevel = 'AA' | 'AAA'

/** The levels a project holds the size of a pointer target, the contrast of text and focus under pinned content to. */
export interface AccessibilityLevels {
  readonly targetSize: AccessibilityLevel
  readonly contrast: AccessibilityLevel
  readonly focusObscured: AccessibilityLevel
}

/** The setting a project raises the size of a pointer target to AAA's 44 CSS pixels with. */
export const TARGET_SIZE_SETTING: string = 'accessibilityTargetSize'

/** The setting a project raises the contrast of text to AAA's 7:1 with. */
export const CONTRAST_SETTING: string = 'accessibilityContrast'

/**
 * The setting a project raises focus under pinned content to AAA with: no part of a focused control hidden (WCAG
 * 2.4.12), where AA fails only a control hidden whole (2.4.11).
 */
export const FOCUS_OBSCURED_SETTING: string = 'accessibilityFocusObscured'

/** The settings, as the project settings hold them. */
interface DeclaredLevels {
  readonly accessibilityTargetSize: AccessibilityLevel
  readonly accessibilityContrast: AccessibilityLevel
  readonly accessibilityFocusObscured: AccessibilityLevel
}

const RAISED_LEVEL: AccessibilityLevel = 'AAA'

/**
 * AA unless the project raised the rule. Any other value is reported by `accessibilityLevelFindings`, so it never
 * reads as the level the project meant.
 * @param value the declared level.
 * @returns the level the rule is held to.
 */
export const accessibilityLevelOf = (value: unknown): AccessibilityLevel =>
  value === RAISED_LEVEL ? RAISED_LEVEL : 'AA'

/**
 * The levels the project holds the rules WCAG sets twice to.
 * @param settings the project's settings.
 * @returns the levels of the size of a pointer target, of the contrast of text and of focus under pinned content.
 */
export const accessibilityLevels = (settings: DeclaredLevels): AccessibilityLevels => ({
  targetSize: settings.accessibilityTargetSize,
  contrast: settings.accessibilityContrast,
  focusObscured: settings.accessibilityFocusObscured,
})
