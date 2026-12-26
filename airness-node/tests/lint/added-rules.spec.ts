// The rules the harness adds to the analyzers' own presets, each through its shipped gate: one member plants every
// defect, and another holds the nearest legal spelling of each, so a rule that went silent or overreached fails here.
import { describe, expect, it } from 'vitest'
import { biome } from '@/lint/gate-biome.js'
import { css } from '@/lint/gate-css.js'
import { eslint } from '@/lint/gate-eslint.js'
import { findingsOf, withPlanted } from '../helpers/gate-project.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt } from '../helpers/temporary-project.js'

// The type-aware lint starts a process that reads the whole project.
const TOOL_TIMEOUT_MS: number = 60_000

const DEFECTS: string = `declare const loose: any
declare const listen: (callback: () => void) => void
declare const source: { readonly label: string } | string
export const sum: number = loose * 2
listen((): number => 1)
listen(async (): Promise<void> => {
  await Promise.resolve()
})
export const narrowed: 'a' = source as 'a'
export const first = (items: readonly string[]): string => {
  for (const item of items) {
    return item
  }
  return ''
}
export const spin = (isReady: boolean): void => {
  while (!isReady) {
    listen((): void => undefined)
  }
}
export const hidden = (sum: number): number => sum
export const rethrow = (action: () => void): void => {
  try {
    action()
  } catch (error: unknown) {
    if (error instanceof Error) {
      error.message = 'failed'
    }
    throw error
  }
}
`

const RULES: readonly string[] = [
  '@typescript-eslint/no-unsafe-operand',
  '@typescript-eslint/strict-void-return',
  '@typescript-eslint/no-unsafe-type-assertion',
  '@typescript-eslint/no-shadow',
  'no-unreachable-loop',
  'no-unmodified-loop-condition',
  'unicorn/no-caught-error-message-rewrite',
]

const LEGAL: string = String.raw`declare const listen: (callback: () => void) => void

/** The count a report starts from. */
export const base: number = 1

/**
 * Add a count to the base, under a name of its own.
 * @param added the count to add.
 * @returns the sum of both.
 */
export const raised = (added: number): number => base + added

/**
 * Run an action on each event, and discard what the action answers.
 * @param action the action.
 */
export const onEvent = (action: () => number): void => {
  listen((): void => {
    action()
  })
}

/**
 * Run an action until a source is ready.
 * @param isReady asks the source.
 * @param action the action.
 */
export const spinUntil = (isReady: () => boolean, action: () => void): void => {
  while (!isReady()) {
    action()
  }
}

/**
 * Read a label a source may hold as plain text.
 * @param source the source.
 * @returns the label.
 */
export const labelOf = (source: string | { readonly label: string }): string =>
  typeof source === 'string' ? source : source.label

/** Authored text, whose apostrophe and range the typography check lets a source file hold only as escapes. */
export const caption: string = 'The museum\u{2019}s hours: 9\u{2013}17'

/** A row of a grouped list. */
export interface Row {
  readonly group: string
}

/**
 * Tell whether a row that may be missing belongs to the selected group.
 * @param row the row.
 * @param selected the selected group.
 * @returns whether both name the same group.
 */
export const isSelected = (row: Row | null, selected: string | null): boolean => row?.group === selected

/**
 * Find the first item that is not empty.
 * @param items the items to read.
 * @returns the item, or an empty text.
 */
export const firstFilled = (items: readonly string[]): string => {
  for (const item of items) {
    if (item !== '') {
      return item
    }
  }
  return ''
}

/**
 * Run an action and name the step it failed in.
 * @param action the step.
 */
export const attempt = (action: () => void): void => {
  try {
    action()
  } catch (error: unknown) {
    throw new Error('the step failed', { cause: error })
  }
}
`

const SPEC: string = `import { expect, it } from 'vitest'

interface Order {
  readonly id: string
  readonly total: number
}

it('reads the id of an order', () => {
  const order: Order = JSON.parse('{"id":"a"}') as Order
  expect(order.id).toBe('a')
})
`

describe('the rules added to the presets', PROCESS_TIME, () => {
  it(
    'reports each planted defect through the eslint gate',
    () => {
      withPlanted({ 'src/defects.ts': DEFECTS }, (root: string): void => {
        const findings: string = findingsOf(eslint(memberAt(root)))
        expect(RULES.filter((rule: string): boolean => !findings.includes(rule))).toEqual([])
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'reports nothing on the legal spelling of each',
    () => {
      withPlanted({ 'src/legal.ts': LEGAL }, (root: string): void => {
        expect(eslint(memberAt(root)).findings).toEqual([])
      })
    },
    TOOL_TIMEOUT_MS,
  )

  it(
    'admits in a spec the assertion a fixture is about',
    () => {
      withPlanted({ 'tests/order.spec.ts': SPEC }, (root: string): void => {
        const findings: string = findingsOf(eslint(memberAt(root)))
        expect(RULES.filter((rule: string): boolean => findings.includes(rule))).toEqual([])
      })
    },
    TOOL_TIMEOUT_MS,
  )

  // ESLint leaves a chain discarded with void to its author, so only the biome gate sees one inside another.
  it('reports a promise nested in a discarded chain through the biome gate', () => {
    const planted: string = `declare const load: (key: string) => Promise<string>
void load('a').then((key: string): void => {
  void load(key).then((value: string): string => value)
})
`
    withPlanted({ 'src/promises.ts': planted }, (root: string): void => {
      expect(findingsOf(biome(memberAt(root)))).toContain('noNestedPromises')
    })
  })

  it('reports an unknown unit and a direction without "to" in SCSS, and admits both spelled right', () => {
    const wrong: string = '.box {\n    width: 4pixels;\n    background: linear-gradient(top, #fff, #000);\n}\n'
    const right: string =
      '$gap: 4px;\n\n.box {\n    width: $gap * 2;\n    background: linear-gradient(to top, #fff, #000);\n}\n'
    withPlanted({ 'src/site.scss': wrong }, (root: string): void => {
      const findings: string = findingsOf(css(memberAt(root)))
      expect(findings).toContain('unit-no-unknown')
      expect(findings).toContain('function-linear-gradient-no-nonstandard-direction')
    })
    withPlanted({ 'src/site.scss': right }, (root: string): void => {
      expect(css(memberAt(root)).findings).toEqual([])
    })
  })
})
