// One call out of a body, into the member's own source.
//
// A rule about what a body does reads the body, and a project rarely writes the defect where the rule
// looks: a boot hook hands its work to an imported seeder, and a route handler to a helper in `src/lib`.
// Both rules follow the call the same way - the name has to be imported, the module has to be one of the
// member's own files, and the function it names has to do the thing itself - so the reading lives here
// once. Each further hop multiplies both the resolution machinery and the false-positive surface with no
// evidence that it is needed, so the depth stops at one.

import type { SpecSource } from '@airness/node/axe-coverage'
import {
  balancedArguments,
  type Folded,
  NOT_FOUND,
  type ScanStep,
  scanDelimited,
  stripComments,
} from '@airness/node/source-text'
import { escapeForRegex } from '@airness/node/text-escapes'

// The names a body calls. The keywords are removed because `if (` and `while (` are indistinguishable
// from a call by this pattern, and a keyword can never name an import.
const CALLED_IDENTIFIER: RegExp = /\b([a-z_$][\w$]*)\s*\(/gi
const STATEMENT_KEYWORDS: ReadonlySet<string> = new Set([
  'await',
  'catch',
  'for',
  'function',
  'if',
  'return',
  'switch',
  'typeof',
  'while',
])

/**
 * The distinct names a body calls, in reading order.
 * @param body the text to read, with comments already stripped.
 * @returns each called name once, statement keywords excluded.
 */
const calledNamesIn = (body: string): readonly string[] => [
  ...new Set(
    [...body.matchAll(CALLED_IDENTIFIER)]
      .map((match: RegExpExecArray): string => match[1] ?? '')
      .filter((name: string): boolean => !STATEMENT_KEYWORDS.has(name)),
  ),
]

// The components a body renders, as JSX tags: an uppercase first letter is what tells a component from an
// HTML element, and a tag directly follows its `<`, which a comparison's `<` and a type argument's do not.
const RENDERED_COMPONENT: RegExp = /(?<![\w$.)\]])<([A-Z][\w$]*)(?=[\s/>])/g

/**
 * The distinct names a body calls or renders, in reading order.
 * @param body the text to read, with comments already stripped.
 * @returns each name once.
 */
const reachedNamesIn = (body: string): readonly string[] => [
  ...new Set([
    ...calledNamesIn(body),
    ...[...body.matchAll(RENDERED_COMPONENT)].map((match: RegExpExecArray): string => match[1] ?? ''),
  ]),
]

// Every quantifier here is bounded by a literal that cannot itself match, so the scan is linear: a
// binding clause runs to the one brace that closes it, and a specifier to the one quote that ends it. A default
// binding may precede the braced clause, as in `import Page, { metadata } from`.
const IMPORT_BINDING: RegExp = /\bimport\s+(?:[a-z_$][\w$]*\s*,\s*)?\{([^}]+)\}\s+from\s*['"]([^'"]+)['"]/gi
const DEFAULT_BINDING: RegExp = /\bimport\s+([a-z_$][\w$]*)\s*(?:,\s*\{[^}]*\}\s*)?from\s*['"]([^'"]+)['"]/gi

// The groups of IMPORT_BINDING and DEFAULT_BINDING: the bound names or name, and the module specifier.
const BOUND: number = 1
const SPECIFIER: number = 2

/** The name a module exports a binding under, `default` for its default export. */
const DEFAULT_EXPORT: string = 'default'

/** An imported binding: the module it comes from, and the name that module exports it under. */
interface ImportedBinding {
  readonly specifier: string
  readonly exported: string
}

// One entry of a braced clause, `name`, `type name` or `exported as local`, as the exported and the local name.
const bindingsOf = (clause: string): readonly (readonly [string, string])[] =>
  clause
    .split(',')
    .map((binding: string): readonly string[] =>
      binding
        .trim()
        .split(/\s+/)
        .filter((word: string) => word !== 'type'),
    )
    .filter((words: readonly string[]): boolean => words.length > 0)
    .map((words: readonly string[]): readonly [string, string] => [words[0] ?? '', words.at(-1) ?? ''])

/**
 * The module a name is imported from, and the name that module exports it under.
 * @param code the importing file's text.
 * @param name the local binding to find.
 * @returns the binding, or undefined when the file imports no such name.
 */
const importOf = (code: string, name: string): ImportedBinding | undefined => {
  const braced: ImportedBinding | undefined = [...code.matchAll(IMPORT_BINDING)]
    .flatMap((match: RegExpExecArray): readonly ImportedBinding[] =>
      bindingsOf(match[BOUND] ?? '')
        .filter(([, local]: readonly [string, string]): boolean => local === name)
        .map(
          ([exported]: readonly [string, string]): ImportedBinding => ({ specifier: match[SPECIFIER] ?? '', exported }),
        ),
    )
    .at(0)
  return (
    braced ??
    [...code.matchAll(DEFAULT_BINDING)]
      .filter((match: RegExpExecArray): boolean => match[BOUND] === name && name !== 'type')
      .map(
        (match: RegExpExecArray): ImportedBinding => ({ specifier: match[SPECIFIER] ?? '', exported: DEFAULT_EXPORT }),
      )
      .at(0)
  )
}

const SOURCE_EXTENSIONS: readonly string[] = ['.ts', '.tsx']
const ALIAS: string = '@/'
const ALIAS_ROOT: string = 'src/'

const directoryOf = (filePath: string): string => {
  const slash: number = filePath.lastIndexOf('/')
  return slash === NOT_FOUND ? '' : filePath.slice(0, slash)
}

// `.` and `..` resolved without node:path, which keeps this layer free of every runtime module.
const flattened = (segments: readonly string[]): readonly string[] =>
  segments.reduce<readonly string[]>((kept: readonly string[], segment: string): readonly string[] => {
    if (segment === '' || segment === '.') {
      return kept
    }
    return segment === '..' ? kept.slice(0, -1) : [...kept, segment]
  }, [])

// The path a specifier names before an extension is tried. A package specifier resolves to nothing,
// which is what keeps the rules inside the member's own source.
const resolvedBase = (specifier: string, fromPath: string): string | undefined => {
  if (specifier.startsWith(ALIAS)) {
    return `${ALIAS_ROOT}${specifier.slice(ALIAS.length)}`
  }
  return specifier.startsWith('.')
    ? flattened([...directoryOf(fromPath).split('/'), ...specifier.split('/')]).join('/')
    : undefined
}

/**
 * The repository-relative paths a specifier could name, in the order a resolver would try them.
 * @param specifier the module specifier as written.
 * @param fromPath the member-relative path of the importing file.
 * @returns the candidate paths, empty when the specifier names a package rather than project source.
 */
const candidatePathsFor = (specifier: string, fromPath: string): readonly string[] => {
  const base: string | undefined = resolvedBase(specifier, fromPath)
  return base === undefined
    ? []
    : [...SOURCE_EXTENSIONS.map((extension: string): string => `${base}${extension}`), `${base}/index.ts`]
}

const ARROW: string = '=>'
// The two brackets around a parameter list, which balancedArguments leaves out of the list it returns.
const PARENTHESES: number = 2
const FUNCTION_EXPRESSION: RegExp = /^(?:async\s+)?function\b/
const ASYNC_PREFIX: RegExp = /^async\s*(?=[(a-z_$])/i
const IDENTIFIER: RegExp = /^[a-z_$][\w$]*/i
// A line that opens with a member access continues the expression above it rather than ending it.
const CONTINUATION: RegExp = /^\s*\??\./

const endsExpression = (text: string, step: ScanStep, endsAtLineBreak: boolean): boolean => {
  if (step.depth < 0) {
    return true
  }
  if (step.depth > 0) {
    return false
  }
  return (
    step.character === ',' ||
    step.character === ';' ||
    (endsAtLineBreak && step.character === '\n' && !CONTINUATION.test(text.slice(step.index + 1)))
  )
}

/**
 * Where a value written at the start of a text ends: the first comma or semicolon outside every bracket,
 * or the bracket that closes the construct holding it.
 * @param text the text the value opens.
 * @param endsAtLineBreak true when a statement may end at a line break, as a declaration's value does.
 * @returns the offset just past the value.
 */
export const valueEnd = (text: string, endsAtLineBreak: boolean = false): number =>
  scanDelimited<number>(
    text,
    0,
    (end: number, step: ScanStep): Folded<number> =>
      endsExpression(text, step, endsAtLineBreak) ? { state: step.index, stop: true } : { state: end, stop: false },
    text.length,
  )

/**
 * The body a function opens after its parameters: skipping them first is what keeps a destructured
 * parameter's brace from being read as the body.
 * @param source the text holding the function, with comments already stripped.
 * @param at an offset before the function's parameter list, such as its name's.
 * @returns the body, or undefined when no body follows.
 */
export const bodyAfterParameters = (source: string, at: number): string | undefined => {
  const open: number = source.indexOf('(', at)
  const parameters: string | undefined = open === NOT_FOUND ? undefined : balancedArguments(source, open)
  const from: number = parameters === undefined ? at : open + parameters.length + 1
  const brace: number = source.indexOf('{', from)
  return brace === NOT_FOUND ? undefined : balancedArguments(source, brace)
}

// Where an arrow's parameters end: after the balanced list, or after the one bare parameter.
const parametersEnd = (text: string): number | undefined => {
  if (text.startsWith('(')) {
    const parameters: string | undefined = balancedArguments(text, 0)
    return parameters === undefined ? undefined : parameters.length + PARENTHESES
  }
  return IDENTIFIER.exec(text)?.[0].length
}

const arrowBody = (text: string): string | undefined => {
  const unprefixed: string = text.replace(ASYNC_PREFIX, '')
  const from: number | undefined = parametersEnd(unprefixed)
  const arrow: number = from === undefined ? NOT_FOUND : unprefixed.indexOf(ARROW, from)
  if (arrow === NOT_FOUND) {
    return undefined
  }
  const rest: string = unprefixed.slice(arrow + ARROW.length).trimStart()
  return rest.startsWith('{') ? balancedArguments(rest, 0) : rest.slice(0, valueEnd(rest, true))
}

/**
 * The body of a function written as a value: a function expression, an arrow that opens a block, or an
 * arrow whose body is the one expression it returns, which is read as that expression.
 * @param value the text the value opens, with comments already stripped.
 * @returns the body, or undefined when the value is no function written in place.
 */
export const functionValueBody = (value: string): string | undefined => {
  const text: string = value.trimStart()
  return FUNCTION_EXPRESSION.test(text) ? bodyAfterParameters(text, 0) : arrowBody(text)
}

// A declaration of the name, exported or not: a module may declare the function and export it in a
// clause of its own, and a binding a file imports by this name is exported whichever way it was spelled.
const DECLARATION_PREFIX: string =
  String.raw`(?:^|[^\w$.])(?:export\s+)?(?:async\s+)?` + String.raw`(function\s*\*?\s*|(?:const|let|var)\s+)`

const declarationOf = (name: string): RegExp =>
  new RegExp(String.raw`${DECLARATION_PREFIX}${escapeForRegex(name)}(?![\w$])`)

// A declared binding's value starts after its `=`; the `=` of an arrow in its type annotation is not it.
const ASSIGNMENT: RegExp = /=(?!>)/

/**
 * The body of a function a module declares under a name.
 * @param source the module's text, with comments already stripped.
 * @param name the binding to read.
 * @returns the body, or undefined when the module declares no such function.
 */
export const functionBodyIn = (source: string, name: string): string | undefined => {
  const found: RegExpExecArray | null = declarationOf(name).exec(source)
  if (found === null) {
    return undefined
  }
  const end: number = found.index + found[0].length
  if (found[1]?.startsWith('function') === true) {
    return bodyAfterParameters(source, end)
  }
  const assignment: RegExpExecArray | null = ASSIGNMENT.exec(source.slice(end))
  return assignment === null ? undefined : functionValueBody(source.slice(end + assignment.index + 1))
}

// A default export written in place, `export default async function Page(`, whose body follows its parameters.
const DEFAULT_FUNCTION: RegExp = /(?:^|[^\w$.])export\s+default\s+(?:async\s+)?function\b\s*\*?\s*(?:[a-z_$][\w$]*)?/i
// A default export of a value: a name declared elsewhere in the module, or an arrow written in place.
const DEFAULT_VALUE: RegExp = /(?:^|[^\w$.])export\s+default\s+(?!function\b|async\s+function\b)/

/**
 * The local name a module exports under another name in a clause, `export { seedContent as seed }`.
 * @param source the module's text, with comments already stripped.
 * @param exported the name the module exports.
 * @returns the local name, or undefined when no clause renames a binding to it.
 */
const renamedExportOf = (source: string, exported: string): string | undefined =>
  new RegExp(
    String.raw`\bexport\s*\{[^}]*?(?<![\w$])([A-Za-z_$][\w$]*)\s+as\s+${escapeForRegex(exported)}(?![\w$])`,
  ).exec(source)?.[1]

/**
 * The body of the function a module exports as its default.
 * @param source the module's text, with comments already stripped.
 * @returns the body, or undefined when the module's default export is no function this reading can see.
 */
const defaultBodyIn = (source: string): string | undefined => {
  const declared: RegExpExecArray | null = DEFAULT_FUNCTION.exec(source)
  if (declared !== null) {
    return bodyAfterParameters(source, declared.index + declared[0].length)
  }
  const named: string | undefined = renamedExportOf(source, DEFAULT_EXPORT)
  if (named !== undefined) {
    return functionBodyIn(source, named)
  }
  const value: RegExpExecArray | null = DEFAULT_VALUE.exec(source)
  if (value === null) {
    return undefined
  }
  const rest: string = source.slice(value.index + value[0].length)
  const identifier: string | undefined = IDENTIFIER.exec(rest)?.[0]
  return identifier === undefined ||
    identifier === 'async' ||
    rest.slice(identifier.length).trimStart().startsWith(ARROW)
    ? functionValueBody(rest)
    : functionBodyIn(source, identifier)
}

/**
 * The body of the function a module exports under a name: declared under it, renamed to it in an export clause,
 * or exported as the default.
 * @param source the module's text, with comments already stripped.
 * @param exported the name the module exports, `default` for its default export.
 * @returns the body, or undefined when the module exports no such function.
 */
const exportedBodyIn = (source: string, exported: string): string | undefined => {
  if (exported === DEFAULT_EXPORT) {
    return defaultBodyIn(source)
  }
  const renamed: string | undefined = renamedExportOf(source, exported)
  return functionBodyIn(source, exported) ?? (renamed === undefined ? undefined : functionBodyIn(source, renamed))
}

/** A function one call reaches in another of the member's own modules. */
export interface ReachedFunction {
  /** The name the calling file imports it by. */
  readonly name: string
  /** The specifier the calling file imports it from, as written. */
  readonly specifier: string
  /** The member-relative path of the module that declares it. */
  readonly path: string
  /** That module's text, with comments stripped. */
  readonly module: string
  /** The function's own body. */
  readonly body: string
}

/**
 * The function an imported name reaches in the member's own source, whether the file imports it by name, under
 * another name, or as the module's default export.
 * @param code the importing file's text, with comments already stripped.
 * @param name the imported binding.
 * @param fromPath the member-relative path of the importing file.
 * @param files every source file of the member, as read.
 * @returns the function, or undefined when the name is not imported from one of the member's own modules
 *   that declares it with a body.
 */
export const reachedFunction = (
  code: string,
  name: string,
  fromPath: string,
  files: readonly SpecSource[],
): ReachedFunction | undefined => {
  const binding: ImportedBinding | undefined = importOf(code, name)
  const paths: readonly string[] = binding === undefined ? [] : candidatePathsFor(binding.specifier, fromPath)
  const target: SpecSource | undefined = files.find((file: SpecSource): boolean => paths.includes(file.path))
  if (binding === undefined || target === undefined) {
    return undefined
  }
  const module: string = stripComments(target.source)
  const body: string | undefined = exportedBodyIn(module, binding.exported)
  return body === undefined ? undefined : { name, specifier: binding.specifier, path: target.path, module, body }
}

/**
 * Every function a body reaches in one call into the member's own source: each name it calls, and each
 * component it renders as a JSX tag, since rendering a server component runs it.
 * @param code the file's text, with comments already stripped, whose imports resolve the names.
 * @param body the part of that file whose calls are followed.
 * @param fromPath the member-relative path of the file.
 * @param files every source file of the member, as read.
 * @returns one entry per distinct name the body calls or renders that resolves to such a function.
 */
export const reachedFunctions = (
  code: string,
  body: string,
  fromPath: string,
  files: readonly SpecSource[],
): readonly ReachedFunction[] =>
  reachedNamesIn(body).flatMap((name: string): readonly ReachedFunction[] => {
    const reached: ReachedFunction | undefined = reachedFunction(code, name, fromPath, files)
    return reached === undefined ? [] : [reached]
  })
