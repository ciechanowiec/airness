// The rule on movement a pointer sets off by hovering, in an authored stylesheet.
//
// A touch screen has no hover: a tap sets it on what was tapped, and leaves it there until the next tap elsewhere, so
// a card that rises under a mouse stays risen under a finger. Movement on hover therefore belongs inside
// `@media (hover: hover)`, which only a device that can hover matches. Tailwind's own `hover:` variant does that
// already. What a hover changes without moving, such as a colour or an underline, does no harm when it stays and is
// not judged, nor is a rule a focused element shares, which a keyboard needs on every device.
import { parse } from 'postcss-scss'

/** A node of a parsed stylesheet, as far as this rule reads one. */
interface StyleNode {
  readonly type: string
  readonly parent?: StyleNode | undefined
  readonly source?: { readonly start?: { readonly line: number } | undefined } | undefined
  readonly selector?: string
  readonly name?: string
  readonly params?: string
  readonly prop?: string
  readonly value?: string
}

/** One declaration that moves an element on hover where a device may not hover. */
export interface HoverMotion {
  /** 1-based line. */
  readonly line: number
  /** What moves, as written. */
  readonly motion: string
}

const MOVING_PROPERTY: RegExp = /^(?:-webkit-)?(?:transform|translate|scale|rotate|animation|animation-name)$/iu

// A value that leaves the element where it is.
const STILL_VALUE: RegExp = /^(?:none|initial|unset|revert|revert-layer|inherit|[01](?:\.0+)?(?:px|deg|%)?)$/iu

// The Tailwind utilities that move an element, applied under a hover selector the stylesheet writes itself.
const MOVING_UTILITY: RegExp = /(?:^|\s)!?-?(?:translate|scale|rotate|skew|animate)-(?!none\b)[^\s;]+/u

const HOVER_CONDITION: RegExp = /\bhover\s*:\s*hover\b/iu

const NEGATION: RegExp = /:not\((?:[^()]|\([^()]*\))*\)/giu

const enclosing = (node: StyleNode): readonly StyleNode[] =>
  node.parent === undefined ? [] : [node.parent, ...enclosing(node.parent)]

const isHoverRule = (selector: string): boolean => /:hover\b/iu.test(selector.replaceAll(NEGATION, ''))

const isFocusRule = (selector: string): boolean => /:focus\b/iu.test(selector.replaceAll(NEGATION, ''))

const hasHoverCondition = (params: string): boolean => HOVER_CONDITION.test(params)

// The at-rules that limit what they hold to a device that hovers, or may do so out of sight: a mixin the stylesheet
// includes decides the condition its content stands under where this rule cannot read it.
const GUARDS: ReadonlyMap<string, (params: string) => boolean> = new Map<string, (params: string) => boolean>([
  ['media', hasHoverCondition],
  ['custom-variant', hasHoverCondition],
  ['variant', (params: string): boolean => params.trim() === 'hover'],
  ['include', (): boolean => true],
  ['mixin', (): boolean => true],
])

const isGuarded = ({ name = '', params = '' }: StyleNode): boolean => GUARDS.get(name)?.(params) === true

const movingDeclaration = ({ prop: property = '', value = '' }: StyleNode): string | undefined =>
  MOVING_PROPERTY.test(property) && !STILL_VALUE.test(value.trim())
    ? `${property}: ${value.trim().replaceAll(/\s+/gu, ' ')}`
    : undefined

const movingUtility = ({ name, params = '' }: StyleNode): string | undefined =>
  name === 'apply' ? MOVING_UTILITY.exec(params)?.[0].trim() : undefined

const motionOf = (node: StyleNode): string | undefined =>
  node.type === 'decl' ? movingDeclaration(node) : movingUtility(node)

const isHoverOnly = (node: StyleNode): boolean => {
  const around: readonly StyleNode[] = enclosing(node)
  const selectors: readonly string[] = around.flatMap((outer: StyleNode): readonly string[] =>
    outer.type === 'rule' ? [outer.selector ?? ''] : [],
  )
  return (
    selectors.some((selector: string): boolean => isHoverRule(selector)) &&
    !selectors.some((selector: string): boolean => isFocusRule(selector)) &&
    !around.some((outer: StyleNode): boolean => isGuarded(outer))
  )
}

const nodesOf = (stylesheet: string): readonly StyleNode[] => {
  const nodes: StyleNode[] = []
  parse(stylesheet).walk((node: StyleNode): void => {
    // eslint-disable-next-line functional/immutable-data -- PostCSS hands its nodes over one at a time
    nodes.push(node)
  })
  return nodes
}

/**
 * Find every declaration of a stylesheet that moves an element on hover outside `@media (hover: hover)`.
 * @param stylesheet the text of a CSS or SCSS file that parses.
 * @returns the declarations, in the order they are written.
 */
export const findHoverMotion = (stylesheet: string): readonly HoverMotion[] =>
  nodesOf(stylesheet).flatMap((node: StyleNode): readonly HoverMotion[] => {
    const motion: string | undefined = motionOf(node)
    return motion === undefined || !isHoverOnly(node) ? [] : [{ line: node.source?.start?.line ?? 1, motion }]
  })
