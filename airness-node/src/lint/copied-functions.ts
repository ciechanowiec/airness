// A function written out again in one file after another (rule `copied-function`).
//
// A second copy of a small helper is a choice, and the third shows that the helper is shared and lives nowhere. From
// then on a correction reaches one copy and leaves the others wrong. Two functions count as copies when the name, the
// code and everything the code reads of its own file agree: the constants, types and functions declared there and the
// modules imported there, followed as far as they lead. A function that looks the same and reads another constant or
// another module therefore never counts. White space and comments do not matter.
//
// An exported function is passed over, because a framework can ask every file of a kind to export one by the same name.
import path from 'node:path'
import ts from 'typescript'
import { byText } from '#src/install/lockfile'

/** One source file, by its path within the member. */
export interface SourceFileText {
  readonly file: string
  readonly text: string
}

/** One place a function is written at. */
export interface FunctionPlace {
  readonly file: string
  readonly line: number
}

/** A function and every file that writes it out. */
export interface CopiedFunction {
  readonly name: string
  readonly places: readonly FunctionPlace[]
}

/** How many files may write out one function before it counts as shared. */
const ALLOWED_COPIES: number = 2

/** What a name of a file stands for: a declaration of its own, or a name another module exports. */
type Meaning = ts.Node | string

interface WrittenFunction {
  readonly name: string
  readonly key: string
  readonly place: FunctionPlace
}

const SCRIPT_EXTENSION: RegExp = /\.[cm]?[jt]sx?$/u

// The module a specifier names, spelt alike by a relative path, the `@/` alias and a `#` subpath import.
const moduleOf = (specifier: string, file: string): string => {
  const resolved: string = specifier.startsWith('.') ? path.posix.join(path.posix.dirname(file), specifier) : specifier
  return resolved.replace(/^@\//u, 'src/').replace(/^#/u, '').replace(SCRIPT_EXTENSION, '')
}

const importedNames = (
  statement: ts.ImportDeclaration,
  source: ts.SourceFile,
): readonly (readonly [string, Meaning])[] => {
  const clause: ts.ImportClause | undefined = statement.importClause
  const specifier: string = statement.moduleSpecifier.getText(source).slice(1, -1)
  const from: string = moduleOf(specifier, source.fileName)
  const bindings: ts.NamedImportBindings | undefined = clause?.namedBindings
  const whole: readonly (readonly [string, Meaning])[] =
    clause?.name === undefined ? [] : [[clause.name.text, `${from} default`]]
  if (bindings === undefined) {
    return whole
  }
  return ts.isNamespaceImport(bindings)
    ? [...whole, [bindings.name.text, `${from} *`]]
    : [
        ...whole,
        ...bindings.elements.map((element: ts.ImportSpecifier): readonly [string, Meaning] => [
          element.name.text,
          `${from} ${(element.propertyName ?? element.name).text}`,
        ]),
      ]
}

const boundNames = (name: ts.BindingName): readonly string[] =>
  ts.isIdentifier(name)
    ? [name.text]
    : name.elements.flatMap((element: ts.ArrayBindingElement): readonly string[] =>
        ts.isBindingElement(element) ? boundNames(element.name) : [],
      )

const declaredNames = (statement: ts.Statement, source: ts.SourceFile): readonly (readonly [string, Meaning])[] => {
  if (ts.isImportDeclaration(statement)) {
    return importedNames(statement, source)
  }
  if (ts.isVariableStatement(statement)) {
    return statement.declarationList.declarations.flatMap(
      (declaration: ts.VariableDeclaration): readonly (readonly [string, Meaning])[] =>
        boundNames(declaration.name).map((name: string): readonly [string, Meaning] => [name, declaration]),
    )
  }
  return ts.isDeclarationStatement(statement) && statement.name !== undefined ? [[statement.name.text, statement]] : []
}

const childrenOf = (node: ts.Node, source: ts.SourceFile): readonly ts.Node[] =>
  node.getChildren(source).filter((child: ts.Node): boolean => !ts.isJSDoc(child))

// The code without its comments and white space: the text of every token the parser read.
const codeOf = (node: ts.Node, source: ts.SourceFile): string => {
  const children: readonly ts.Node[] = childrenOf(node, source)
  return children.length === 0
    ? node.getText(source)
    : children.map((child: ts.Node): string => codeOf(child, source)).join(' ')
}

const isPropertyName = (node: ts.Node): boolean =>
  ts.isPropertyAccessExpression(node.parent) && node.parent.name === node

const namesIn = (node: ts.Node, source: ts.SourceFile): readonly string[] => [
  ...(ts.isIdentifier(node) && !isPropertyName(node) ? [node.text] : []),
  ...childrenOf(node, source).flatMap((child: ts.Node): readonly string[] => namesIn(child, source)),
]

// Every name of the file the code leads to, the names those declarations read included.
const readBy = (
  node: ts.Node,
  source: ts.SourceFile,
  meanings: ReadonlyMap<string, Meaning>,
  known: ReadonlySet<string>,
): ReadonlySet<string> =>
  namesIn(node, source).reduce((found: ReadonlySet<string>, name: string): ReadonlySet<string> => {
    const meaning: Meaning | undefined = meanings.get(name)
    if (meaning === undefined || found.has(name)) {
      return found
    }
    const wider: ReadonlySet<string> = new Set<string>([...found, name])
    return typeof meaning === 'string' ? wider : readBy(meaning, source, meanings, wider)
  }, known)

// What makes two functions copies. The name leads, since two functions that call each other read the same names.
const keyOf = (name: string, node: ts.Node, source: ts.SourceFile, meanings: ReadonlyMap<string, Meaning>): string =>
  [
    name,
    ...[...readBy(node, source, meanings, new Set<string>([name]))].toSorted(byText).map((each: string): string => {
      const meaning: Meaning = meanings.get(each) ?? ''
      return `${each}: ${typeof meaning === 'string' ? meaning : codeOf(meaning, source)}`
    }),
  ].join('\n')

const isFunction = (meaning: Meaning): boolean =>
  typeof meaning !== 'string' &&
  (ts.isFunctionDeclaration(meaning) ||
    (ts.isVariableDeclaration(meaning) &&
      meaning.initializer !== undefined &&
      (ts.isArrowFunction(meaning.initializer) || ts.isFunctionExpression(meaning.initializer))))

const exportedNames = (statement: ts.Statement, source: ts.SourceFile): readonly string[] => {
  if (ts.isExportDeclaration(statement)) {
    return statement.exportClause === undefined ? [] : namesIn(statement.exportClause, source)
  }
  if (ts.isExportAssignment(statement)) {
    return namesIn(statement.expression, source)
  }
  const isExported: boolean =
    ts.canHaveModifiers(statement) &&
    (ts.getModifiers(statement) ?? []).some(
      (modifier: ts.Modifier): boolean => modifier.kind === ts.SyntaxKind.ExportKeyword,
    )
  return isExported ? declaredNames(statement, source).map(([name]: readonly [string, Meaning]): string => name) : []
}

const functionsOf = ({ file, text }: SourceFileText): readonly WrittenFunction[] => {
  const source: ts.SourceFile = ts.createSourceFile(file, text, ts.ScriptTarget.Latest, true)
  const meanings: ReadonlyMap<string, Meaning> = new Map<string, Meaning>(
    source.statements.flatMap((statement: ts.Statement): readonly (readonly [string, Meaning])[] =>
      declaredNames(statement, source),
    ),
  )
  const exported: ReadonlySet<string> = new Set<string>(
    source.statements.flatMap((statement: ts.Statement): readonly string[] => exportedNames(statement, source)),
  )
  return [...meanings].flatMap(([name, meaning]: readonly [string, Meaning]): readonly WrittenFunction[] =>
    typeof meaning === 'string' || !isFunction(meaning) || exported.has(name)
      ? []
      : [
          {
            name,
            key: keyOf(name, meaning, source, meanings),
            place: { file, line: source.getLineAndCharacterOfPosition(meaning.getStart(source)).line + 1 },
          },
        ],
  )
}

/**
 * Every function more than two files write out alike.
 * @param sources the files to compare with each other.
 * @returns one entry per function, with each place it stands at, in the order of the files.
 */
export const findCopiedFunctions = (sources: readonly SourceFileText[]): readonly CopiedFunction[] => {
  const written: readonly WrittenFunction[] = sources.flatMap((source: SourceFileText): readonly WrittenFunction[] =>
    functionsOf(source),
  )
  return [...new Set<string>(written.map(({ key }: WrittenFunction): string => key))]
    .map((key: string): readonly WrittenFunction[] =>
      written.filter((each: WrittenFunction): boolean => each.key === key),
    )
    .filter((copies: readonly WrittenFunction[]): boolean => copies.length > ALLOWED_COPIES)
    .map(
      (copies: readonly WrittenFunction[]): CopiedFunction => ({
        name: copies[0]?.name ?? '',
        places: copies.map(({ place }: WrittenFunction): FunctionPlace => place),
      }),
    )
}
