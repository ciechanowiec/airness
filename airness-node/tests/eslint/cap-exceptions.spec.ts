import { readFileSync } from 'node:fs'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import nodeConfig from '@/eslint/eslint.js'
import { componentTestBlocks, endToEndBlocks, nextBlocks } from '@/eslint/eslint-next.js'

// Every setting the shipped ESLint blocks give a rule that measures a cap of the guideline, or its ban on bare
// numbers, beside the guideline clause that allows it, quoted verbatim. The harness once relaxed caps the guideline
// never allowed and nothing compared the two: a new setting without a row fails here, so does a row no block sets,
// and so does a clause the guideline no longer holds. The Java analyzers answer to the same guideline in
// CapExceptionsTest of airness-governance.
//
// A block is named by the files it reads, and a file matcher that is a function by `<matcher>`. Line length is
// measured by the EditorConfig check on every file, so the ESLint rules the formatter compatibility block turns off
// leave no gap.

const GUIDELINE: string = readFileSync(
  path.join(import.meta.dirname, '..', '..', '..', 'README-guideline-software-project.adoc'),
  'utf8',
)

const CAP_RULES: ReadonlySet<string> = new Set<string>([
  'complexity',
  'sonarjs/cognitive-complexity',
  'max-params',
  'max-depth',
  'max-lines',
  'max-lines-per-function',
  'airness-specs/function-length',
  '@typescript-eslint/no-magic-numbers',
  'no-magic-numbers',
  'max-len',
  '@stylistic/max-len',
])

const EVERY_FILE: string = '"every file"'
const JAVASCRIPT: string = '["<matcher>"]'
const TESTS: string = '["tests/**"]'
const END_TO_END: string = '["tests/e2e/**/*.ts","tests/e2e/**/*.tsx"]'

const COMPLEXITY: string = '|[[cyclomatic-complexity-cap]]Cyclomatic complexity per xref:#callable[callable] |8'
const DEPTH: string = '|Control-structure nesting depth |3 levels'
const FILE_LENGTH: string = 'A line is a physical line of a file, blank and comment lines included.'
const CALLABLE_LENGTH: string = '|[[callable-length-cap]]xref:#callable[Callable] length |50 lines'
const PARAMETERS: string = '|[[parameter-cap]]Parameters per xref:#callable[callable] |4'
const STRICTER: string = 'may set caps stricter than the table'
const LINE_LENGTH: string = '|Line length |120 characters'
const NAMED_NUMBER: string = 'a number in code has a name that says what the number means'
const TEST_NUMBERS: string = 'the inputs and expected values of tests'
const TEST_GROUP_LENGTH: string = "doesn't apply to a xref:#callable[callable] that only groups tests"

const LENGTHS: string = '{"max":500,"skipBlankLines":false,"skipComments":false}'
const FUNCTION_LENGTHS: string = '{"max":50,"skipBlankLines":false,"skipComments":false}'
const TYPED_NUMBERS: string =
  '["error",{"ignore":[-1,0,1],"ignoreDefaultValues":true,"ignoreClassFieldInitialValues":true,"ignoreEnums":true,' +
  '"ignoreNumericLiteralTypes":true,"ignoreReadonlyClassProperties":true,"enforceConst":true,"detectObjects":false}]'
const PLAIN_NUMBERS: string =
  '["error",{"ignore":[-1,0,1],"ignoreDefaultValues":true,"ignoreClassFieldInitialValues":true,' +
  '"enforceConst":true,"detectObjects":false}]'

type Row = readonly [string, string, string, string]

// The column of a row that holds the clause.
const CLAUSE: 3 = 3

// The rows: the files a block reads, the rule, its setting as JSON, and the clause that allows it.
const INVENTORY: readonly Row[] = [
  [EVERY_FILE, '@stylistic/max-len', '0', LINE_LENGTH],
  [EVERY_FILE, 'max-len', '0', LINE_LENGTH],
  [EVERY_FILE, '@typescript-eslint/no-magic-numbers', TYPED_NUMBERS, NAMED_NUMBER],
  [EVERY_FILE, 'complexity', '["error",8]', COMPLEXITY],
  [EVERY_FILE, 'max-depth', '["error",3]', DEPTH],
  [EVERY_FILE, 'max-lines', `["error",${LENGTHS}]`, FILE_LENGTH],
  [EVERY_FILE, 'max-lines-per-function', `["error",${FUNCTION_LENGTHS}]`, CALLABLE_LENGTH],
  [EVERY_FILE, 'max-params', '["error",4]', PARAMETERS],
  [EVERY_FILE, 'sonarjs/cognitive-complexity', '"error"', STRICTER],
  [EVERY_FILE, 'sonarjs/cognitive-complexity', '["error",8]', STRICTER],
  [JAVASCRIPT, '@typescript-eslint/no-magic-numbers', '"off"', NAMED_NUMBER],
  [JAVASCRIPT, 'no-magic-numbers', PLAIN_NUMBERS, NAMED_NUMBER],
  [JAVASCRIPT, 'complexity', '["error",8]', COMPLEXITY],
  [JAVASCRIPT, 'max-depth', '["error",3]', DEPTH],
  [JAVASCRIPT, 'max-lines', `["error",${LENGTHS}]`, FILE_LENGTH],
  [JAVASCRIPT, 'max-lines-per-function', `["error",${FUNCTION_LENGTHS}]`, CALLABLE_LENGTH],
  [JAVASCRIPT, 'max-params', '["error",4]', PARAMETERS],
  [JAVASCRIPT, 'sonarjs/cognitive-complexity', '["error",8]', STRICTER],
  [TESTS, '@typescript-eslint/no-magic-numbers', '"off"', TEST_NUMBERS],
  [TESTS, 'airness-specs/function-length', '"error"', TEST_GROUP_LENGTH],
  [TESTS, 'max-lines-per-function', '"off"', TEST_GROUP_LENGTH],
  [END_TO_END, '@typescript-eslint/no-magic-numbers', '"off"', TEST_NUMBERS],
  [END_TO_END, 'airness-specs/function-length', '"error"', TEST_GROUP_LENGTH],
  [END_TO_END, 'max-lines-per-function', '"off"', TEST_GROUP_LENGTH],
]

interface Block {
  readonly files?: readonly unknown[]
  readonly rules?: Readonly<Record<string, unknown>>
}

const isBlock = (value: unknown): value is Block => typeof value === 'object' && value !== null

const alphabetical = (first: string, second: string): number => first.localeCompare(second, 'en')

const matcherName = (matcher: unknown): unknown => (typeof matcher === 'function' ? '<matcher>' : matcher)

const filesOf = (block: Block): string =>
  block.files === undefined
    ? EVERY_FILE
    : JSON.stringify(block.files.map((matcher: unknown): unknown => matcherName(matcher)))

const settingsOf = (block: Block): readonly string[] =>
  Object.entries(block.rules ?? {})
    .filter(([rule]: readonly [string, unknown]): boolean => CAP_RULES.has(rule))
    .map(([rule, setting]: readonly [string, unknown]): string =>
      [filesOf(block), rule, JSON.stringify(setting)].join(' | '),
    )

const rowKey = ([files, rule, setting]: Row): string => [files, rule, setting].join(' | ')

// Every block an application of any kind is linted with: the core configuration, and the blocks a Next.js or a
// browser application adds to it.
const configured = (): readonly string[] => {
  const blocks: readonly unknown[] = [...nodeConfig, ...nextBlocks, ...componentTestBlocks, ...endToEndBlocks]
  const settings: readonly string[] = blocks
    .filter(isBlock)
    .flatMap((block: Block): readonly string[] => settingsOf(block))
  return [...new Set(settings)].toSorted(alphabetical)
}

describe('the cap settings of the shipped lint configuration', () => {
  it('lists every setting of a cap rule and nothing else', () => {
    expect(configured()).toEqual(INVENTORY.map((row: Row): string => rowKey(row)).toSorted(alphabetical))
  })

  it('allows every setting by a clause the guideline holds', () => {
    const unheld: readonly string[] = INVENTORY.filter((row: Row): boolean => !GUIDELINE.includes(row[CLAUSE])).map(
      (row: Row): string => rowKey(row),
    )
    expect(unheld).toEqual([])
  })
})
