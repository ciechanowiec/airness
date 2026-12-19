// A Motion element whose `style` names a property on some renders and not on others.
//
// Motion writes the values of a motion component's `style` to the element itself, outside React's own diff of
// the style attribute. When a property drops out of `style` - the whole prop spread in only while a condition
// holds, or one key spread in only then - nothing writes it again, so the element keeps the last value Motion
// wrote. A panel faded to `opacity: 0` while it was covered stays invisible once it is uncovered, and a scene
// scaled down while it receded stays scaled. The page looks right going one way and breaks coming back, which
// no resting check sees. Naming every property on every render, with its resting value where the motion does
// not apply, as `opacity: isCovered ? fade : 1`, leaves nothing for Motion to forget.
//
// The rule reads syntax, not types, and claims only what syntax decides:
// - It judges JSX elements made by Motion: `motion.div` or `m.div` through `motion` or `m` imported from
//   `motion/react` or `framer-motion`, under any local name and through a namespace import of either; the
//   elements of a namespace import of `motion/react-client` or `motion/react-m`, and a named import of one;
//   and a component made at module level by `motion.create(Component)` or the older `motion(Component)`.
// - It reports a `style` attribute whose value is an object on some branch and nothing on another, as
//   `style={isOn ? fade : undefined}` or `style={isOn && { opacity }}`, or whose branches name different keys.
// - It reports a spread attribute that carries `style` on one branch and not on another, as
//   `{...(isOn ? { style: { opacity } } : {})}` or `{...(isOn && { style })}`.
// - Inside an object literal it reads a conditional spread, as `{ ...(isOn ? { y } : {}) }`, and a key whose
//   value may be `undefined` or `null`, as `opacity: isOn ? fade : undefined`, as a key named only sometimes.
// - A style held in a variable, returned by a call or spread in from one cannot be read here and is passed
//   over, and so is any element not made by Motion.
import type { AST, Rule } from 'eslint'
import { isList } from './eslint-spec-syntax.js'
import type { ESLintPlugin } from './eslint-test-rules.js'
import type { FlatConfigBlock } from './eslint-types.js'

/** The packages that export the `motion` and `m` component factories. */
const FACTORY_PACKAGES: ReadonlySet<string> = new Set<string>(['framer-motion', 'motion/react'])

/** The packages whose exports are the motion elements themselves, for the server and for the lazy `m`. */
const ELEMENT_PACKAGES: ReadonlySet<string> = new Set<string>(['motion/react-client', 'motion/react-m'])

/** The factories `FACTORY_PACKAGES` export, `motion.div` and `m.div` alike. */
const FACTORIES: ReadonlySet<string> = new Set<string>(['m', 'motion'])

/** The wrappers that change only the type of what they hold. */
const TYPE_WRAPPERS: ReadonlySet<string> = new Set<string>([
  'ChainExpression',
  'ParenthesizedExpression',
  'TSAsExpression',
  'TSNonNullExpression',
  'TSSatisfiesExpression',
  'TSTypeAssertion',
])

/** The values that, spread or given as a style, add nothing. */
const NOTHING_RAW: ReadonlySet<string> = new Set<string>(['""', "''", '0', 'false', 'null'])

// The most combinations of keys one object is followed through: past it, the object counts as unreadable.
const MAX_SHAPES: number = 64

const ADVICE: string =
  'Motion writes style values to the element itself, so a value that drops out of style keeps the last one ' +
  'written, such as opacity 0 after a fade. Name every property on every render and give it its resting value ' +
  'where the motion does not apply, for example opacity: isCovered ? fade : 1.'

/** A syntax node read part by part, each part unknown until a guard narrows it. */
interface AstNode {
  readonly type: string
  readonly [part: string]: unknown
}

/** The keys an object holds on one branch, or `undefined` where syntax cannot tell. */
type Shape = ReadonlySet<string> | undefined

/** The names through which a module reaches what Motion makes. */
interface MotionNames {
  /** The local names of `motion` and `m`, and of a namespace of motion elements. */
  readonly factories: ReadonlySet<string>
  /** The local names of a namespace import of a factory package, reached as `Motion.motion.div`. */
  readonly namespaces: ReadonlySet<string>
  /** The local names of components Motion made: a named motion element, or a `motion.create` result. */
  readonly components: ReadonlySet<string>
}

const EMPTY: ReadonlySet<string> = new Set<string>()

const isAstNode = (value: unknown): value is AstNode =>
  typeof value === 'object' && value !== null && 'type' in value && typeof value.type === 'string'

const isLocation = (value: unknown): value is AST.SourceLocation =>
  typeof value === 'object' && value !== null && 'start' in value && 'end' in value

const partOf = (node: AstNode, part: string): AstNode | undefined => {
  const value: unknown = node[part]
  return isAstNode(value) ? value : undefined
}

const partsOf = (node: AstNode, part: string): readonly AstNode[] => {
  const value: unknown = node[part]
  return isList(value) ? value.filter(isAstNode) : []
}

const nameOf = (node: AstNode | undefined): string | undefined => {
  const name: unknown = node?.['name']
  return typeof name === 'string' ? name : undefined
}

const unwrapped = (node: AstNode): AstNode => {
  const inner: AstNode | undefined = TYPE_WRAPPERS.has(node.type) ? partOf(node, 'expression') : undefined
  return inner === undefined ? node : unwrapped(inner)
}

const isUndefined = (node: AstNode): boolean =>
  (node.type === 'Identifier' && node['name'] === 'undefined') ||
  (node.type === 'UnaryExpression' && node['operator'] === 'void') ||
  (node.type === 'Literal' && node['raw'] === 'null')

// What a spread or a style given as nothing adds: no key at all.
const isNothing = (node: AstNode): boolean =>
  isUndefined(node) || (node.type === 'Literal' && NOTHING_RAW.has(String(node['raw'])))

const keyOf = (property: AstNode): string | undefined => {
  const key: AstNode | undefined = partOf(property, 'key')
  if (key === undefined || property['computed'] === true) {
    return undefined
  }
  return key.type === 'Literal' ? String(key['value']) : nameOf(key)
}

const added = (shape: ReadonlySet<string>, key: string): ReadonlySet<string> => new Set<string>([...shape, key])

const removed = (shape: ReadonlySet<string>, key: string): ReadonlySet<string> =>
  new Set<string>([...shape].filter((name: string): boolean => name !== key))

const merged = (left: Shape, right: Shape): Shape =>
  left === undefined || right === undefined ? undefined : new Set<string>([...left, ...right])

const capped = (shapes: readonly Shape[]): readonly Shape[] => (shapes.length > MAX_SHAPES ? [undefined] : shapes)

// What stands for nothing on the branch where the left of `&&` is falsy, which a spread or a style ignores.
const NOTHING: AstNode = { type: 'Identifier', name: 'undefined' }

// The branches of a conditional or logical expression, or `undefined` for any other expression. The falsy left of
// `&&` adds nothing, so it stands as `NOTHING`; either side of `||` and `??` may be the value.
const branchesOf = (node: AstNode): readonly AstNode[] | undefined => {
  const consequent: AstNode | undefined = partOf(node, 'consequent')
  const alternate: AstNode | undefined = partOf(node, 'alternate')
  const left: AstNode | undefined = partOf(node, 'left')
  const right: AstNode | undefined = partOf(node, 'right')
  if (consequent !== undefined && alternate !== undefined && node.type === 'ConditionalExpression') {
    return [consequent, alternate]
  }
  if (left !== undefined && right !== undefined && node.type === 'LogicalExpression') {
    return [node['operator'] === '&&' ? NOTHING : left, right]
  }
  return undefined
}

// Whether a key's value is there on each branch: false where it is `undefined` or `null`, which Motion skips.
const presence = (value: AstNode): readonly boolean[] => {
  const node: AstNode = unwrapped(value)
  const branches: readonly AstNode[] | undefined = isUndefined(node) ? [] : branchesOf(node)
  if (branches === undefined) {
    return [true]
  }
  return branches.length === 0 ? [false] : branches.flatMap((branch: AstNode): readonly boolean[] => presence(branch))
}

// The shapes an object literal takes, one per combination of its sometimes-named keys and conditional spreads.
const objectShapes = (object: AstNode): readonly Shape[] =>
  partsOf(object, 'properties').reduce(
    (shapes: readonly Shape[], property: AstNode): readonly Shape[] => {
      const argument: AstNode | undefined = partOf(property, 'argument')
      if (argument !== undefined && property.type === 'SpreadElement') {
        const spread: readonly Shape[] = shapesOf(argument)
        return capped(
          shapes.flatMap((shape: Shape): readonly Shape[] => spread.map((inner: Shape) => merged(shape, inner))),
        )
      }
      const key: string | undefined = keyOf(property)
      const value: AstNode | undefined = partOf(property, 'value')
      if (key === undefined || value === undefined) {
        return [undefined]
      }
      const options: readonly boolean[] = [...new Set<boolean>(presence(value))]
      return capped(
        shapes.flatMap((shape: Shape): readonly Shape[] =>
          options.map((isPresent: boolean): Shape => {
            if (shape === undefined) {
              return undefined
            }
            return isPresent ? added(shape, key) : removed(shape, key)
          }),
        ),
      )
    },
    [EMPTY],
  )

/**
 * The shapes an expression that stands for an object takes on its branches, each object literal read by the
 * given reader.
 * @param expression the expression.
 * @param readObject what an object literal on a branch contributes.
 * @returns one shape per branch, `undefined` for a branch syntax cannot read.
 */
const alternativesOf = (expression: AstNode, readObject: (object: AstNode) => readonly Shape[]): readonly Shape[] => {
  const node: AstNode = unwrapped(expression)
  if (isNothing(node)) {
    return [EMPTY]
  }
  if (node.type === 'ObjectExpression') {
    return readObject(node)
  }
  const branches: readonly AstNode[] | undefined = branchesOf(node)
  return branches === undefined
    ? [undefined]
    : branches.flatMap((branch: AstNode): readonly Shape[] => alternativesOf(branch, readObject))
}

/**
 * The shapes an expression that stands for an object takes: a spread's argument or a style.
 * @param expression the expression.
 * @returns one shape per branch, `undefined` for a branch syntax cannot read.
 */
const shapesOf = (expression: AstNode): readonly Shape[] => alternativesOf(expression, objectShapes)

// The style a spread object literal carries on each branch: its own last `style` key, unless a spread follows
// it, or else whatever the spreads inside it carry.
const objectStyleShapes = (object: AstNode): readonly Shape[] => {
  const properties: readonly AstNode[] = partsOf(object, 'properties')
  const styleAt: number = properties.findLastIndex(
    (property: AstNode): boolean => property.type === 'Property' && keyOf(property) === 'style',
  )
  const spreads: readonly AstNode[] = properties
    .slice(styleAt + 1)
    .filter((property: AstNode): boolean => property.type === 'SpreadElement')
  const style: AstNode | undefined = styleAt === -1 ? undefined : partOf(properties[styleAt] ?? object, 'value')
  if (style !== undefined && spreads.length === 0) {
    return shapesOf(style)
  }
  if (style !== undefined) {
    return [undefined]
  }
  const inner: readonly AstNode[] = spreads.flatMap((spread: AstNode): readonly AstNode[] => {
    const argument: AstNode | undefined = partOf(spread, 'argument')
    return argument === undefined ? [] : [argument]
  })
  return inner.length === 0 ? [EMPTY] : inner.flatMap((argument: AstNode): readonly Shape[] => styleShapes(argument))
}

/**
 * The style a spread attribute carries on each of its branches, `EMPTY` where it carries none.
 * @param expression the argument of the spread.
 * @returns one shape of the style per branch, `undefined` for a branch syntax cannot read.
 */
const styleShapes = (expression: AstNode): readonly Shape[] => alternativesOf(expression, objectStyleShapes)

/** The keys a style names on some of its branches only. */
interface KeysVariation {
  readonly keys: readonly string[]
}

/** What varies between the branches of a style: the keys named on some only, or the style itself. */
type Variation = KeysVariation | 'style' | undefined

/**
 * What varies between the shapes a style takes, judged on what syntax can read.
 * @param shapes the shapes of the style, one per branch.
 * @returns the keys named on some branches only, `style` where one branch has a style syntax cannot read and
 * another has none, or `undefined` where nothing is known to vary.
 */
const variationOf = (shapes: readonly Shape[]): Variation => {
  const known: readonly ReadonlySet<string>[] = shapes.filter(
    (shape: Shape): shape is ReadonlySet<string> => shape !== undefined,
  )
  const every: ReadonlySet<string> = new Set<string>(known.flatMap((shape: ReadonlySet<string>) => [...shape]))
  const sometimes: readonly string[] = [...every]
    .filter((key: string): boolean => known.some((shape: ReadonlySet<string>): boolean => !shape.has(key)))
    .toSorted((left: string, right: string): number => Number(left > right) - Number(left < right))
  if (sometimes.length > 0) {
    return { keys: sometimes }
  }
  const hasNone: boolean = known.some((shape: ReadonlySet<string>): boolean => shape.size === 0)
  return hasNone && known.length < shapes.length ? 'style' : undefined
}

// The specifiers of the top-level imports from the given packages.
const specifiersFrom = (program: AstNode, packages: ReadonlySet<string>): readonly AstNode[] =>
  partsOf(program, 'body')
    .filter((statement: AstNode): boolean => {
      const source: AstNode | undefined = partOf(statement, 'source')
      return statement.type === 'ImportDeclaration' && packages.has(String(source?.['value']))
    })
    .flatMap((statement: AstNode): readonly AstNode[] => partsOf(statement, 'specifiers'))

const localNames = (specifiers: readonly AstNode[], isKept: (specifier: AstNode) => boolean): ReadonlySet<string> =>
  new Set<string>(
    specifiers
      .filter((specifier: AstNode): boolean => isKept(specifier))
      .map((specifier: AstNode): string | undefined => nameOf(partOf(specifier, 'local')))
      .filter((name: string | undefined): name is string => name !== undefined),
  )

const isNamespace = (specifier: AstNode): boolean => specifier.type === 'ImportNamespaceSpecifier'

const isFactory = (specifier: AstNode): boolean => {
  const imported: AstNode | undefined = partOf(specifier, 'imported')
  const name: string | undefined = imported?.type === 'Literal' ? String(imported['value']) : nameOf(imported)
  return specifier.type === 'ImportSpecifier' && name !== undefined && FACTORIES.has(name)
}

// The names a member expression or a JSX member name is built from, outermost last.
const pathOf = (node: AstNode | undefined): readonly string[] => {
  if (node === undefined) {
    return []
  }
  if (node.type === 'MemberExpression' || node.type === 'JSXMemberExpression') {
    return [...pathOf(partOf(node, 'object')), ...pathOf(partOf(node, 'property'))]
  }
  const name: string | undefined = nameOf(node)
  return name === undefined ? [] : [name]
}

// Whether a path reaches a factory: `motion`, or `motion` through a namespace import of a factory package.
const isFactoryPath = (path: readonly string[], names: Omit<MotionNames, 'components'>): boolean => {
  const [first = '', second, ...rest] = path
  if (second === undefined) {
    return names.factories.has(first)
  }
  return rest.length === 0 && names.namespaces.has(first) && FACTORIES.has(second)
}

// Whether a call makes a motion component: `motion.create(Component)` or the older `motion(Component)`.
const isMotionCreate = (call: AstNode, names: Omit<MotionNames, 'components'>): boolean => {
  const path: readonly string[] = pathOf(partOf(call, 'callee'))
  return (
    call.type === 'CallExpression' &&
    (isFactoryPath(path, names) || (path.at(-1) === 'create' && isFactoryPath(path.slice(0, -1), names)))
  )
}

// The module-level constants a motion factory made, exported or not.
const createdComponents = (program: AstNode, names: Omit<MotionNames, 'components'>): ReadonlySet<string> =>
  new Set<string>(
    partsOf(program, 'body')
      .map((statement: AstNode): AstNode => partOf(statement, 'declaration') ?? statement)
      .filter((statement: AstNode): boolean => statement.type === 'VariableDeclaration')
      .flatMap((statement: AstNode): readonly AstNode[] => partsOf(statement, 'declarations'))
      .filter((declarator: AstNode): boolean => {
        const init: AstNode | undefined = partOf(declarator, 'init')
        return init !== undefined && isMotionCreate(unwrapped(init), names)
      })
      .map((declarator: AstNode): string | undefined => nameOf(partOf(declarator, 'id')))
      .filter((name: string | undefined): name is string => name !== undefined),
  )

const motionNames = (program: AstNode): MotionNames => {
  const factoryImports: readonly AstNode[] = specifiersFrom(program, FACTORY_PACKAGES)
  const elementImports: readonly AstNode[] = specifiersFrom(program, ELEMENT_PACKAGES)
  const factories: ReadonlySet<string> = new Set<string>([
    ...localNames(factoryImports, isFactory),
    ...localNames(elementImports, isNamespace),
  ])
  const namespaces: ReadonlySet<string> = localNames(factoryImports, isNamespace)
  const elements: ReadonlySet<string> = localNames(elementImports, (specifier: AstNode) => !isNamespace(specifier))
  return {
    factories,
    namespaces,
    components: new Set<string>([...elements, ...createdComponents(program, { factories, namespaces })]),
  }
}

// Whether a JSX element is made by Motion: a component it made, or an element reached through a factory.
const isMotionElement = (opening: AstNode, names: MotionNames): boolean => {
  const path: readonly string[] = pathOf(partOf(opening, 'name'))
  const [only = ''] = path
  return (path.length === 1 && names.components.has(only)) || isFactoryPath(path.slice(0, -1), names)
}

// The variation of one attribute: a `style` attribute's value, or the style a spread attribute carries.
const attributeVariation = (attribute: AstNode): Variation => {
  if (attribute.type === 'JSXSpreadAttribute') {
    const argument: AstNode | undefined = partOf(attribute, 'argument')
    return argument === undefined ? undefined : variationOf(styleShapes(argument))
  }
  const value: AstNode | undefined = partOf(attribute, 'value')
  const expression: AstNode | undefined = value === undefined ? undefined : partOf(value, 'expression')
  const isStyle: boolean = nameOf(partOf(attribute, 'name')) === 'style'
  return expression !== undefined && isStyle && value?.type === 'JSXExpressionContainer'
    ? variationOf(shapesOf(expression))
    : undefined
}

// Reports one attribute of a Motion element where its style varies, at that attribute.
const reportVariation = (context: Rule.RuleContext, attribute: AstNode): void => {
  const variation: Variation = attributeVariation(attribute)
  const loc: unknown = attribute['loc']
  if (variation === undefined || !isLocation(loc)) {
    return
  }
  context.report(
    variation === 'style'
      ? { loc, messageId: 'styleVaries' }
      : { loc, messageId: 'keysVary', data: { keys: variation.keys.join(', ') } },
  )
}

const motionStyleKeys: Rule.RuleModule = {
  meta: {
    type: 'problem',
    schema: [],
    messages: {
      keysVary: `This Motion element names {{keys}} in its style on some renders and not on others. ${ADVICE}`,
      styleVaries: `This Motion element has a style on some renders and none on others. ${ADVICE}`,
    },
  },
  create(context: Rule.RuleContext): Rule.RuleListener {
    const program: unknown = context.sourceCode.ast
    const names: MotionNames | undefined = isAstNode(program) ? motionNames(program) : undefined
    const check = (opening: unknown): void => {
      if (names !== undefined && isAstNode(opening) && isMotionElement(opening, names)) {
        for (const attribute of partsOf(opening, 'attributes')) {
          reportVariation(context, attribute)
        }
      }
    }
    return { JSXOpeningElement: check }
  },
}

const motionPlugin: ESLintPlugin = {
  rules: { 'motion-style-keys': motionStyleKeys },
}

/**
 * The block that holds every JSX file to a Motion style whose keys do not change between renders. It mounts the
 * plugin it names, so the two cannot be separated by an edit.
 */
export const motionStyleBlock: FlatConfigBlock = {
  files: ['**/*.tsx', '**/*.jsx'],
  plugins: { 'airness-ui': motionPlugin },
  rules: { 'airness-ui/motion-style-keys': 'error' },
}
