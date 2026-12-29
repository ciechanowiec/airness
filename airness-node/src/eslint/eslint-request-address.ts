// An address of the answer that the request chose.
//
// `NextResponse.redirect(new URL(params.get('next'), request.url))` sends the visitor wherever the link that carried
// `next` says, because a URL written whole ignores the base it is resolved against, and the page they land on looks
// like the next step of the application. Copying the request's `Origin` into `Access-Control-Allow-Origin` lets
// every site there is read what the application answers its visitor. Neither fails anything: both work for each
// honest request, and the one that abuses them never comes from the application's own pages.
//
// The rule reads syntax, not types, and claims only what syntax decides:
// - A redirect is `redirect` and `permanentRedirect` of Next.js, `Response.redirect`, `NextResponse.redirect` and a
//   `Location` header. It is reported when its whole address, or the start of it, is a query parameter or a field of
//   a form: a value a link or a foreign form carries. One after a lone `/`, or after an origin without a slash, still is
//   the start, because `//` and `@` lead to another host. A header is passed over there, since no link sets one.
// - An `Access-Control-Allow-Origin` header is reported when its value is a header of the request.
// - The value is followed through constants, `new URL`, templates, conditions, defaults and the calls that change
//   nothing about it, such as `trim` and `decodeURIComponent`.
// - A value the code judges is passed over: one compared with something, handed to another call, or asked a question
//   of its own, such as `startsWith`. Whether the judgement is right is not something syntax decides. A check that is
//   handed the whole request is not recognized, so hand it the value.
import type { ESLint, Rule, Scope, SourceCode } from 'eslint'
import type { FlatConfigBlock } from './eslint-core.js'
import {
  argumentsOf,
  calledName,
  constantsOf,
  field,
  isScopedNode,
  isSyntaxNode,
  keyName,
  nameOf,
  partsOf,
  propertyName,
  type Resolve,
  type SyntaxNode,
  TRANSPARENT,
  typeOf,
  unwrapped,
  variableIn,
} from './eslint-syntax.js'

/** What the address decides: where a visitor is sent, or which site may read an answer. */
type Address = 'redirect' | 'origin'

const HEADERS: ReadonlyMap<string, Address> = new Map<string, Address>([
  ['location', 'redirect'],
  ['access-control-allow-origin', 'origin'],
])
const HEADER_SETTERS: ReadonlySet<string> = new Set<string>(['append', 'set', 'setHeader'])
const REDIRECTS: ReadonlySet<string> = new Set<string>(['permanentRedirect', 'redirect'])
const RESPONSES: ReadonlySet<string> = new Set<string>(['NextResponse', 'Response'])
const READS: ReadonlySet<string> = new Set<string>(['get', 'getAll'])

// The calls through which a value comes out as it went in, on the value itself and with the value as the argument.
const UNCHANGED_METHODS: ReadonlySet<string> = new Set<string>(['at', 'toLowerCase', 'toString', 'trim'])
const UNCHANGED_FUNCTIONS: ReadonlySet<string> = new Set<string>(['String', 'decodeURI', 'decodeURIComponent'])
// The parts of a URL that still name its host.
const WHOLE_PARTS: ReadonlySet<string> = new Set<string>(['href', 'origin'])
// The calls that say nothing about whether a value is allowed.
const NO_JUDGEMENT: ReadonlySet<string> = new Set<string>([
  'Boolean',
  'canParse',
  'debug',
  'error',
  'info',
  'isArray',
  'log',
  'warn',
])

const COMPARISONS: ReadonlySet<string> = new Set<string>(['!=', '!==', '==', '===', 'in'])
const EMPTY_TEXT: ReadonlySet<string> = new Set<string>(['0', "''", '""', '``', 'null', 'undefined'])
const REQUEST_NAME: RegExp = /^(?:c|ctx|context|nextRequest|_?req|_?request)$/u
const FORM_NAME: RegExp = /(?:^f|F)orm(?:Data)?$/u
const PARAMETERS: ReadonlySet<string> = new Set<string>(['query', 'searchParams'])
// The text before a value that settles no host, so the value still decides where the address leads: `/`, which another
// slash turns into the start of a host, or an origin, which `@` or a dot continues.
const OPEN_START: RegExp = /^(?:\/|(?:https?:)?(?:\/\/[^/?#\\]*)?)$/iu

// How many steps a value is followed, so a chain of constants ends.
const DEPTH: number = 12

const receiverOf = (call: unknown): unknown => {
  const callee: unknown = unwrapped(field(call, 'callee'))
  return unwrapped(field(callee, 'object'))
}

// A path a name was read from, empty where what it starts from is not known.
const continued = (path: readonly string[], name: string): readonly string[] =>
  path.length === 0 ? [] : [...path, name]

// The names a node reads from, by the kind of node. What a call makes of its arguments is its own, such as a schema's
// answer, while a call without any, such as `headers()`, hands the request on.
const partsOfPath = (node: SyntaxNode, resolve: Resolve, depth: number): readonly string[] => {
  switch (node.type) {
    case 'MemberExpression': {
      return continued(pathOf(node.object, resolve, depth), propertyName(node) ?? '')
    }
    case 'CallExpression': {
      return argumentsOf(node).length === 0 ? pathOf(node.callee, resolve, depth) : []
    }
    default: {
      const held: unknown = resolve(node)
      return held === undefined ? [nameOf(node)] : continued(pathOf(held, resolve, depth), nameOf(node))
    }
  }
}

// The names an expression reads from, outermost last, through calls and constants: `request`, `nextUrl` and
// `searchParams` for `params` where `const params = request.nextUrl.searchParams`.
const pathOf = (expression: unknown, resolve: Resolve, depth: number = DEPTH): readonly string[] => {
  const node: unknown = unwrapped(expression)
  return depth === 0 || !isSyntaxNode(node) ? [] : partsOfPath(node, resolve, depth - 1)
}

const isRequestPath = (path: readonly string[]): boolean =>
  path.some((name: string): boolean => REQUEST_NAME.test(name))

// Whether what a value is read from holds what a link or a form carries, or, for an origin, the request's headers.
const isRequestPart = (path: readonly string[], address: Address): boolean =>
  address === 'origin'
    ? path.includes('headers') && (isRequestPath(path) || path[0] === 'headers')
    : path.includes('searchParams') ||
      (path.includes('query') && isRequestPath(path)) ||
      path.some((name: string): boolean => FORM_NAME.test(name))

// Whether an expression is what the values are read from as its properties: `req.query`, `req.headers`, `searchParams`.
const isHolder = (owner: unknown, address: Address, resolve: Resolve): boolean => {
  const path: readonly string[] = pathOf(owner, resolve)
  const last: string = path.findLast((name: string): boolean => name !== '') ?? ''
  return (address === 'origin' ? last === 'headers' : PARAMETERS.has(last)) && isRequestPart(path, address)
}

// A value read out of the request: `params.get('next')`, `req.query.next`, `(await searchParams).next`.
const isRequestValue = (node: SyntaxNode, address: Address, resolve: Resolve): boolean =>
  node.type === 'CallExpression'
    ? READS.has(calledName(node)) && isRequestPart(pathOf(receiverOf(node), resolve), address)
    : node.type === 'MemberExpression' && isHolder(node.object, address, resolve)

const cookedText = (quasi: unknown): string | undefined => {
  const value: unknown = field(quasi, 'value')
  const cooked: unknown = typeof value === 'object' && value !== null && 'cooked' in value ? value.cooked : undefined
  return typeof cooked === 'string' ? cooked : undefined
}

// The texts and expressions put together, in the order they stand.
const piecesOf = (expression: unknown): readonly unknown[] => {
  const node: unknown = unwrapped(expression)
  if (typeOf(node) === 'TemplateLiteral') {
    const values: readonly unknown[] = partsOf(node, 'expressions')
    return partsOf(node, 'quasis').flatMap((quasi: unknown, at: number): readonly unknown[] => [
      cookedText(quasi) ?? '',
      ...values.slice(at, at + 1).flatMap((part: unknown): readonly unknown[] => piecesOf(part)),
    ])
  }
  if (typeOf(node) === 'BinaryExpression' && field(node, 'operator') === '+') {
    return [field(node, 'left'), field(node, 'right')].flatMap((part: unknown): readonly unknown[] => piecesOf(part))
  }
  const text: unknown = field(node, 'value')
  return [typeof text === 'string' ? text : node]
}

// The text a piece stands for: an origin ends without a slash, and what any other expression holds is not known.
const textOf = (piece: unknown, resolve: Resolve): string => {
  if (typeof piece === 'string') {
    return piece
  }
  return pathOf(piece, resolve).includes('origin') ? 'https://origin' : '?'
}

// The expressions put together with others where the text before them has not settled the host.
const startOf = (node: SyntaxNode, resolve: Resolve): readonly unknown[] => {
  const pieces: readonly unknown[] = piecesOf(node)
  const texts: readonly string[] = pieces.map((piece: unknown): string => textOf(piece, resolve))
  return pieces.filter(
    (piece: unknown, at: number): boolean => typeof piece !== 'string' && OPEN_START.test(texts.slice(0, at).join('')),
  )
}

// One of the values of a repeated parameter: `next[0]`.
const isIndex = (node: SyntaxNode): boolean => typeof field(node.property, 'value') === 'number'

const callSources = (node: SyntaxNode): readonly unknown[] => {
  if (UNCHANGED_FUNCTIONS.has(nameOf(field(node, 'callee')))) {
    return argumentsOf(node).slice(0, 1)
  }
  return UNCHANGED_METHODS.has(calledName(node)) ? [receiverOf(node)] : []
}

// The expressions a value may come from unchanged, by the kind of expression that hands them on.
const HANDED_ON: Readonly<Record<string, (node: SyntaxNode, resolve: Resolve) => readonly unknown[]>> = {
  BinaryExpression: startOf,
  CallExpression: callSources,
  ConditionalExpression: (node) => [field(node, 'consequent'), field(node, 'alternate')],
  LogicalExpression: (node) => [field(node, 'left'), field(node, 'right')],
  MemberExpression: (node) => (WHOLE_PARTS.has(propertyName(node) ?? '') || isIndex(node) ? [node.object] : []),
  NewExpression: (node) => (nameOf(node.callee) === 'URL' ? argumentsOf(node).slice(0, 1) : []),
  TemplateLiteral: startOf,
}

const parentOf = (node: unknown): unknown => field(node, 'parent')

// Whether a comparison weighs a value, rather than asking whether there is one.
const isWeighing = (comparison: unknown, side: unknown, sourceCode: SourceCode): boolean => {
  const other: unknown = field(comparison, field(comparison, 'left') === side ? 'right' : 'left')
  const text: string = isSyntaxNode(other) && isScopedNode(other) ? sourceCode.getText(other) : ''
  return COMPARISONS.has(String(field(comparison, 'operator'))) && !EMPTY_TEXT.has(text)
}

const isJudgingCall = (call: unknown, value: unknown): boolean => {
  const name: string = calledName(call)
  const isArgument: boolean = argumentsOf(call).includes(value)
  const isPassing: boolean = isArgument
    ? UNCHANGED_FUNCTIONS.has(name) || NO_JUDGEMENT.has(name) || addressesOf(call).length > 0
    : UNCHANGED_METHODS.has(name)
  return !isPassing
}

const variableOf = (identifier: unknown, sourceCode: SourceCode): Scope.Variable | undefined =>
  isSyntaxNode(identifier) && isScopedNode(identifier)
    ? variableIn(sourceCode.getScope(identifier), nameOf(identifier))
    : undefined

// Whether an expression judges the value that stands directly in it.
const isJudgement = (expression: SyntaxNode, value: unknown, sourceCode: SourceCode): boolean => {
  switch (expression.type) {
    case 'BinaryExpression': {
      return isWeighing(expression, value, sourceCode)
    }
    case 'CallExpression': {
      return isJudgingCall(expression, value)
    }
    default: {
      return expression.type === 'SwitchStatement'
    }
  }
}

// The expressions through which a value goes on to be judged further out.
const PASSING: ReadonlySet<string> = new Set<string>([
  ...TRANSPARENT,
  'ArrayExpression',
  'BinaryExpression',
  'CallExpression',
  'LogicalExpression',
  'MemberExpression',
  'NewExpression',
  'ObjectExpression',
  'Property',
  'TemplateLiteral',
])

// What a declaration makes of a value: a constant, or the constants it is taken apart into.
const declaredBy = (declarator: SyntaxNode, sourceCode: SourceCode): readonly Scope.Variable[] =>
  isScopedNode(declarator) ? sourceCode.getDeclaredVariables(declarator) : []

// Whether the value standing at a node is judged there, or further out, or in the constant it is stored in.
const isJudgedAt = (node: unknown, sourceCode: SourceCode, depth: number = DEPTH): boolean => {
  const parent: unknown = parentOf(node)
  if (depth === 0 || !isSyntaxNode(parent)) {
    return false
  }
  if (parent.type === 'VariableDeclarator') {
    return declaredBy(parent, sourceCode).some((variable: Scope.Variable): boolean =>
      isJudgedVariable(variable, sourceCode, depth - 1),
    )
  }
  return (
    isJudgement(parent, node, sourceCode) ||
    (PASSING.has(parent.type) &&
      headerNamed(keyName(parent)) === undefined &&
      isJudgedAt(parent, sourceCode, depth - 1))
  )
}

const isJudgedVariable = (
  variable: Scope.Variable | undefined,
  sourceCode: SourceCode,
  depth: number = DEPTH,
): boolean =>
  (variable?.references ?? []).some(
    (reference: Scope.Reference): boolean => reference.isRead() && isJudgedAt(reference.identifier, sourceCode, depth),
  )

// What a constant taken out of an object was taken from, as `searchParams` in `const { next } = await searchParams`.
const takenFrom = (identifier: SyntaxNode, sourceCode: SourceCode): unknown => {
  const definition: unknown = variableOf(identifier, sourceCode)?.defs[0]?.node
  return typeOf(field(definition, 'id')) === 'ObjectPattern' ? constantsOf(sourceCode)(identifier) : undefined
}

// The value of the request a constant holds unjudged, undefined when it holds none.
const chosenInConstant = (identifier: SyntaxNode, address: Address, sourceCode: SourceCode, depth: number): unknown => {
  if (isJudgedVariable(variableOf(identifier, sourceCode), sourceCode)) {
    return undefined
  }
  const owner: unknown = takenFrom(identifier, sourceCode)
  if (owner === undefined) {
    return chosenIn(constantsOf(sourceCode)(identifier), address, sourceCode, depth - 1)
  }
  return isHolder(owner, address, constantsOf(sourceCode)) ? identifier : undefined
}

/** The value of the request an expression hands on unjudged, undefined when there is none. */
const chosenIn = (expression: unknown, address: Address, sourceCode: SourceCode, depth: number = DEPTH): unknown => {
  const node: unknown = unwrapped(expression)
  if (depth === 0 || !isSyntaxNode(node)) {
    return undefined
  }
  if (isRequestValue(node, address, constantsOf(sourceCode))) {
    return node
  }
  if (node.type === 'Identifier') {
    return chosenInConstant(node, address, sourceCode, depth)
  }
  return (HANDED_ON[node.type]?.(node, constantsOf(sourceCode)) ?? [])
    .map((part: unknown): unknown => chosenIn(part, address, sourceCode, depth - 1))
    .find((chosen: unknown): boolean => chosen !== undefined)
}

/** An expression that names an address of the answer. */
interface Named {
  readonly address: Address
  readonly value: unknown
}

const headerNamed = (name: unknown): Address | undefined =>
  typeof name === 'string' ? HEADERS.get(name.toLowerCase()) : undefined

const isRedirect = (call: unknown): boolean => {
  const receiver: unknown = receiverOf(call)
  return REDIRECTS.has(calledName(call)) && (receiver === undefined || RESPONSES.has(nameOf(receiver)))
}

// The addresses a call names: the target of a redirect, or the value of a header.
const addressesOf = (call: unknown): readonly Named[] => {
  const [first, second]: readonly unknown[] = argumentsOf(call)
  if (isRedirect(call)) {
    return [{ address: 'redirect', value: first }]
  }
  const address: Address | undefined = HEADER_SETTERS.has(calledName(call))
    ? headerNamed(field(first, 'value'))
    : undefined
  return address === undefined ? [] : [{ address, value: second }]
}

// Whether an object holds headers: the value of a `headers` property, or an argument of `new Headers` or `writeHead`,
// directly or through the constant that stores it.
const isHeaders = (object: unknown, sourceCode: SourceCode): boolean => {
  const parent: unknown = parentOf(object)
  if (isSyntaxNode(parent) && parent.type === 'VariableDeclarator') {
    return declaredBy(parent, sourceCode)
      .flatMap((variable: Scope.Variable): readonly Scope.Reference[] => variable.references)
      .some((reference: Scope.Reference): boolean => reference.isRead() && isHeaders(reference.identifier, sourceCode))
  }
  if (TRANSPARENT.has(typeOf(parent))) {
    return isHeaders(parent, sourceCode)
  }
  return typeOf(parent) === 'Property'
    ? keyName(parent) === 'headers'
    : ['Headers', 'writeHead'].includes(calledName(parent)) && argumentsOf(parent).includes(object)
}

const MESSAGES: Readonly<Record<Address, string>> = {
  redirect:
    'The request chooses where this redirect leads, so a crafted link sends a visitor from this application to any ' +
    'site. Redirect to an address this code chose, or check that the value stays on this origin first: resolve it ' +
    'with new URL and compare its origin. Encode a value that is one segment of a path with encodeURIComponent.',
  origin:
    'This answers every site that it may read the response, because the allowed origin is copied from the request. ' +
    'Name the origins that may, and compare the request with them first.',
}

const placesOf = (text: string, part: string, from: number = 0): readonly number[] => {
  const at: number = text.indexOf(part, from)
  return at === -1 ? [] : [at, ...placesOf(text, part, at + part.length)]
}

// The outermost expression that starts where a node does and is written as the given text.
const writtenAs = (node: unknown, text: string, sourceCode: SourceCode): unknown => {
  if (!(isSyntaxNode(node) && isScopedNode(node))) {
    return undefined
  }
  return sourceCode.getText(node) === text ? node : writtenAs(parentOf(node), text, sourceCode)
}

// Whether the code reads the same value a second time and judges it there, as in
// `if (ORIGINS.has(request.headers.get('origin'))) { ... request.headers.get('origin') ... }`.
const isJudgedElsewhere = (chosen: SyntaxNode, sourceCode: SourceCode): boolean => {
  const text: string = isScopedNode(chosen) ? sourceCode.getText(chosen) : ''
  return placesOf(sourceCode.text, text).some((at: number): boolean =>
    isJudgedAt(writtenAs(sourceCode.getNodeByRangeIndex(at), text, sourceCode), sourceCode),
  )
}

const requestAddress: Rule.RuleModule = {
  meta: { type: 'problem', schema: [], messages: { ...MESSAGES } },
  create(context: Rule.RuleContext): Rule.RuleListener {
    const { sourceCode } = context
    const check = (node: Rule.Node, named: readonly Named[]): void => {
      for (const { address, value } of named) {
        const chosen: unknown = chosenIn(value, address, sourceCode)
        if (isSyntaxNode(chosen) && !isJudgedElsewhere(chosen, sourceCode)) {
          context.report({ node, messageId: address })
        }
      }
    }
    const checkCall = (node: Rule.Node): void => {
      check(node, addressesOf(node))
    }
    const checkProperty = (node: Rule.Node): void => {
      const address: Address | undefined = headerNamed(keyName(node))
      // The name of the allowed origin means a header in any object, and `location` only in one that holds headers.
      if (address === 'origin' || (address === 'redirect' && isHeaders(parentOf(node), sourceCode))) {
        check(node, [{ address, value: field(node, 'value') }])
      }
    }
    return { CallExpression: checkCall, Property: checkProperty }
  },
}

const requestPlugin: ESLint.Plugin = { rules: { 'no-request-chosen-address': requestAddress } }

/**
 * The block that holds the sources of every project to addresses the application chose. It mounts the plugin it
 * names, so the two cannot be separated by an edit.
 */
export const requestAddressBlock: FlatConfigBlock = {
  files: ['src/**/*.{ts,tsx,mts,cts,js,jsx,mjs,cjs}'],
  plugins: { 'airness-request': requestPlugin },
  rules: { 'airness-request/no-request-chosen-address': 'error' },
}
