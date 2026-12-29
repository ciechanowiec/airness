// The syntax the rules of this package read: the parts of a node each needs, the expression a constant holds, and the
// names a call is made through, such as `test.describe.serial` or `it.each(rows)`, which decide whether a callback is
// a test, a group of tests or neither.
import type { Scope, SourceCode } from 'eslint'

/** The parts of a syntax node a rule reads, each as it arrives: unknown until a guard narrows it. */
export interface SyntaxNode {
  readonly type: string
  readonly name?: unknown
  readonly object?: unknown
  readonly property?: unknown
  readonly callee?: unknown
  readonly arguments?: unknown
}

/**
 * A guard rather than an assertion: the callee's parts arrive typed by ESTree without the parent link a rule's
 * own node carries, and the type coverage this package holds counts an assertion as uncovered.
 * @param value anything a node holds.
 * @returns whether it is a syntax node.
 */
export const isSyntaxNode = (value: unknown): value is SyntaxNode =>
  typeof value === 'object' && value !== null && 'type' in value && typeof value.type === 'string'

/** Whether a value is a list, such as the arguments of a call. */
export const isList = (value: unknown): value is readonly unknown[] => Array.isArray(value)

/** The name an identifier carries, as a list of none or one. */
const identifierName = (value: unknown): readonly string[] =>
  isSyntaxNode(value) && value.type === 'Identifier' && typeof value.name === 'string' ? [value.name] : []

/**
 * The names a call's callee is built from: its identifier, each property it reads and each call a table form
 * makes first, so `test.describe.serial` gives `test`, `describe` and `serial`.
 * @param callee the callee of a call, or any node it is built from.
 * @returns the names, outermost last.
 */
export const calleeNames = (callee: unknown): readonly string[] => {
  if (!isSyntaxNode(callee)) {
    return []
  }
  switch (callee.type) {
    case 'MemberExpression': {
      return [...calleeNames(callee.object), ...identifierName(callee.property)]
    }
    case 'CallExpression': {
      return calleeNames(callee.callee)
    }
    default: {
      return identifierName(callee)
    }
  }
}

/** The expression a `const` named by an identifier holds, if the identifier names such a constant. */
export type Resolve = (identifier: SyntaxNode) => unknown

/**
 * One part of a node.
 * @param node anything a node holds.
 * @param key the name of the part.
 * @returns the part, undefined when the value is no node or has none.
 */
export const field = (node: unknown, key: string): unknown => (isSyntaxNode(node) ? Reflect.get(node, key) : undefined)

/**
 * A list of parts of a node.
 * @param node anything a node holds.
 * @param key the name of the list.
 * @returns the parts, none when the value is no node or has no such list.
 */
export const partsOf = (node: unknown, key: string): readonly unknown[] => {
  const parts: unknown = field(node, key)
  return isList(parts) ? parts : []
}

/**
 * The arguments of a call.
 * @param node anything a node holds.
 * @returns the arguments, none when it is no call.
 */
export const argumentsOf = (node: unknown): readonly unknown[] => partsOf(node, 'arguments')

/**
 * The name of the property a member expression reads, dotted or written as a string.
 * @param member the member expression.
 * @returns the name, undefined when it is computed.
 */
export const propertyName = (member: SyntaxNode): string | undefined => {
  const property: unknown = member.property
  if (field(member, 'computed') !== true) {
    return isSyntaxNode(property) && typeof property.name === 'string' ? property.name : undefined
  }
  const value: unknown = field(property, 'value')
  return typeof value === 'string' ? value : undefined
}

/** The expressions that hand on the value of the one inside them. */
export const TRANSPARENT: ReadonlySet<string> = new Set<string>([
  'AwaitExpression',
  'ChainExpression',
  'TSAsExpression',
  'TSNonNullExpression',
  'TSSatisfiesExpression',
])
/**
 * The type of a node.
 * @param node anything a node holds.
 * @returns the type, empty when the value is no node.
 */
export const typeOf = (node: unknown): string => (isSyntaxNode(node) ? node.type : '')

/**
 * The name of an identifier.
 * @param node anything a node holds.
 * @returns the name, empty when the value is no identifier.
 */
export const nameOf = (node: unknown): string => {
  const name: unknown = field(node, 'name')
  return typeof name === 'string' && typeOf(node) === 'Identifier' ? name : ''
}

/**
 * The expression inside `await`, an optional chain and the expressions that only state a type.
 * @param node anything a node holds.
 * @returns the expression, the value itself when nothing wraps it.
 */
export const unwrapped = (node: unknown): unknown =>
  TRANSPARENT.has(typeOf(node)) ? unwrapped(field(node, 'expression') ?? field(node, 'argument')) : node

/**
 * The name of what a call calls: a function, or a method whatever it is called on.
 * @param call anything a node holds.
 * @returns the name, empty when the value is no call or names none.
 */
export const calledName = (call: unknown): string => {
  const callee: unknown = unwrapped(field(call, 'callee'))
  if (!isSyntaxNode(callee) || callee.type !== 'MemberExpression') {
    return nameOf(callee)
  }
  return propertyName(callee) ?? ''
}

/** A node of the tree the parser built, as the scope manager takes it. */
type ScopedNode = Parameters<SourceCode['getScope']>[0]

/**
 * A guard for the scope manager, which takes any node of the tree.
 * @param value a syntax node.
 * @returns true, since every node a rule meets belongs to the tree.
 */
export const isScopedNode = (value: SyntaxNode): value is SyntaxNode & ScopedNode => isSyntaxNode(value)

// What a variable holds when it is a constant declared once with a value, which no later write can change.
const constantInit = (variable: Scope.Variable | undefined): unknown => {
  const [definition, ...others]: readonly Scope.Definition[] = variable?.defs ?? []
  if (definition?.type !== 'Variable' || others.length > 0) {
    return undefined
  }
  return definition.parent.kind === 'const' ? (definition.node.init ?? undefined) : undefined
}

/**
 * The variable a name stands for in a scope.
 * @param scope the innermost scope.
 * @param name the name.
 * @returns the variable, undefined when no scope around declares it.
 */
export const variableIn = (scope: Scope.Scope | null, name: string): Scope.Variable | undefined =>
  scope === null ? undefined : (scope.set.get(name) ?? variableIn(scope.upper, name))

/**
 * Reads constants through the scope a rule sees, so a value stored in a `const` is judged as the value.
 * @param sourceCode the source code of the file the rule reads.
 * @returns the expression each identifier's constant holds, or undefined where it names no constant.
 */
export const constantsOf =
  (sourceCode: SourceCode): Resolve =>
  (identifier: SyntaxNode): unknown =>
    isScopedNode(identifier) && typeof identifier.name === 'string'
      ? constantInit(variableIn(sourceCode.getScope(identifier), identifier.name))
      : undefined

/**
 * The name of an object's property, written as a name or a string key.
 * @param property the property.
 * @returns the name.
 */
export const keyName = (property: unknown): string => {
  const key: unknown = field(property, 'key')
  return String(field(key, 'name') ?? field(key, 'value'))
}
