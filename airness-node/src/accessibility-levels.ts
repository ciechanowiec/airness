// The levels a project holds the two costly accessibility rules to: the size of a pointer target and the contrast
// of text, each at WCAG's AA unless the project raises it to AAA.
/** The level a project holds one of the two costly accessibility rules to: WCAG's AA, or its enhanced AAA. */
export type AccessibilityLevel = 'AA' | 'AAA'

/** The levels a project holds the size of a pointer target and the contrast of text to. */
export interface AccessibilityLevels {
  readonly targetSize: AccessibilityLevel
  readonly contrast: AccessibilityLevel
}

/** The setting a project raises the size of a pointer target to AAA's 44 CSS pixels with. */
export const TARGET_SIZE_SETTING: string = 'accessibilityTargetSize'

/** The setting a project raises the contrast of text to AAA's 7:1 with. */
export const CONTRAST_SETTING: string = 'accessibilityContrast'

/** The two settings, as the project settings hold them. */
interface DeclaredLevels {
  readonly accessibilityTargetSize: AccessibilityLevel
  readonly accessibilityContrast: AccessibilityLevel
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
 * The levels the project holds the two costly accessibility rules to.
 * @param settings the project's settings.
 * @returns the levels of the size of a pointer target and of the contrast of text.
 */
export const accessibilityLevels = (settings: DeclaredLevels): AccessibilityLevels => ({
  targetSize: settings.accessibilityTargetSize,
  contrast: settings.accessibilityContrast,
})
