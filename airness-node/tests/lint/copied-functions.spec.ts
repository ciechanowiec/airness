import { describe, expect, it } from 'vitest'
import {
  type CopiedFunction,
  type FunctionPlace,
  findCopiedFunctions,
  type SourceFileText,
} from '@/lint/copied-functions.js'

const HELPER: string = 'const twice = (value: number): number => value * 2\n'

// The same helper written into as many files as there are texts, each file with what its text adds before the helper.
const files = (texts: readonly string[], directory: string = 'src'): readonly SourceFileText[] =>
  texts.map((text: string, index: number): SourceFileText => ({ file: `${directory}/file-${String(index)}.ts`, text }))

const placeOf = ({ file, line }: FunctionPlace): string => `${file}:${String(line)}`

const found = (sources: readonly SourceFileText[]): readonly string[] =>
  findCopiedFunctions(sources).map(({ name, places }: CopiedFunction): string =>
    [`${name}:`, ...places.map((place: FunctionPlace): string => placeOf(place))].join(' '),
  )

const threeTimes = (text: string): readonly SourceFileText[] => files([text, text, text])

describe('a function written out in one file after another', () => {
  it('reports the third copy, with every place', () => {
    expect(found(threeTimes(HELPER))).toEqual(['twice: src/file-0.ts:1 src/file-1.ts:1 src/file-2.ts:1'])
  })

  it('leaves two copies alone', () => {
    expect(found(files([HELPER, HELPER]))).toEqual([])
  })

  it.each([
    ['a function declaration', 'function twice(value: number): number {\n  return value * 2\n}\n'],
    ['a function expression', 'const twice = function (value: number): number {\n  return value * 2\n}\n'],
  ])('reads %s', (_: string, text: string) => {
    expect(found(threeTimes(text))).toHaveLength(1)
  })

  it('looks past comments, white space and what stands around the function', () => {
    const others: readonly string[] = [
      `// The first.\n${HELPER}`,
      `import { a } from './a.js'\n\n/** Doubles. */\n${HELPER}console.log(a)\n`,
      'const twice = (value: number): number =>\n  // Doubled.\n  value * 2\n',
    ]
    expect(found(files(others))).toEqual(['twice: src/file-0.ts:2 src/file-1.ts:4 src/file-2.ts:1'])
  })

  it.each([
    ['another name', 'const double = (value: number): number => value * 2\n'],
    ['other code', 'const twice = (value: number): number => value * 3\n'],
    ['another type', 'const twice = (value: number): unknown => value * 2\n'],
  ])('does not count a function of %s', (_: string, text: string) => {
    expect(found(files([HELPER, HELPER, text]))).toEqual([])
  })
})

const READER: string = 'const marked = (): Element | null => document.querySelector(MARK)\n'

// A constant the reader asks for, whose own value comes from a second one.
const chained = (value: string): string => `const [ROOT] = ['${value}']\nconst MARK: string = ROOT + '.x'\n${READER}`

// A helper that reads a property named like a constant of its file.
const sized = (value: string): string =>
  `const length: number = ${value}\nconst sizeOf = (text: string): number => text.length\nconsole.log(length)\n`

describe('what a copied function reads of its own file', () => {
  const Reader: string = 'const marked = (): Element | null => document.querySelector(MARK)\n'

  it('counts a constant of the same value as part of the copy', () => {
    expect(found(threeTimes(`const MARK: string = '.a'\n${Reader}`))).toHaveLength(1)
  })

  it('tells constants of other values apart', () => {
    expect(
      found(files(['.a', '.b', '.c'].map((mark: string): string => `const MARK: string = '${mark}'\n${Reader}`))),
    ).toEqual([])
  })

  it('follows a declaration to the ones it reads', () => {
    expect(found(files([chained('.a'), chained('.a'), chained('.b')]))).toEqual([])
    expect(found(threeTimes(chained('.a')))).toHaveLength(1)
  })

  it('does not take the name of a property for a name of the file', () => {
    expect(found(files([sized('1'), sized('2'), sized('3')]))).toEqual([
      'sizeOf: src/file-0.ts:2 src/file-1.ts:2 src/file-2.ts:2',
    ])
  })

  it.each([
    ['a named import', "import { mark as MARK } from './marks.js'\n"],
    ['a default import', "import MARK from './marks.js'\n"],
    ['a namespace import', "import * as MARK from './marks.js'\n"],
  ])('compares the module behind %s', (_: string, line: string) => {
    expect(found(threeTimes(line + Reader))).toHaveLength(1)
    const elsewhere: readonly SourceFileText[] = [
      ...files([line + Reader], 'src/one'),
      ...files([line + Reader], 'src/two'),
      ...files([line + Reader], 'src/three'),
    ]
    expect(found(elsewhere)).toEqual([])
  })

  it('knows one module by a relative path, the alias and a subpath import', () => {
    const texts: readonly string[] = ['./marks.js', '@/marks', '#src/marks'].map(
      (specifier: string): string => `import { MARK } from '${specifier}'\n${Reader}`,
    )
    expect(found(files(texts))).toHaveLength(1)
  })

  it('reports two functions that call each other one by one', () => {
    const pair: string =
      'const isEven = (n: number): boolean => n === 0 || isOdd(n - 1)\n' +
      'const isOdd = (n: number): boolean => n !== 0 && isEven(n - 1)\n'
    expect(found([{ file: 'src/one.ts', text: pair }])).toEqual([])
    expect(found(threeTimes(pair))).toHaveLength(2)
  })
})

describe('a function a file exports', () => {
  it.each([
    ['at its declaration', `export ${HELPER}`],
    ['as a declared function', 'export function twice(value: number): number {\n  return value * 2\n}\n'],
    ['in a list', `${HELPER}export { twice }\n`],
    ['by default', `${HELPER}export default twice\n`],
  ])('is passed over %s', (_: string, text: string) => {
    expect(found(threeTimes(text))).toEqual([])
  })

  it('leaves the other functions of the file to the rule', () => {
    expect(found(threeTimes(`export * from './a.js'\nexport const other: number = 1\n${HELPER}`))).toHaveLength(1)
  })
})
