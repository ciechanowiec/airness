import path from 'node:path'
import { pathToFileURL } from 'node:url'
import { describe, expect, it } from 'vitest'
import { oxlintArguments, oxlintEnvironment, oxlintReportProblems } from '@/lint/oxlint-report.js'

const report = (changes: Readonly<Record<string, unknown>> = {}): string =>
  JSON.stringify({ number_of_files: 2, number_of_rules: 31, diagnostics: [], ...changes })

describe('the native accessibility verdict', () => {
  it('accepts only the expected completed analysis without findings', () => {
    expect(oxlintReportProblems(report(), 2, 31)).toEqual([])
  })

  it.each(['', 'not JSON', 'null', '[]', '{}', '{"diagnostics":false}', '/* comment */ {}'])(
    'refuses a malformed or missing report: %s',
    (output) => {
      expect(oxlintReportProblems(output, 2, 31)).not.toEqual([])
    },
  )

  it.each([0, 1, 3, '2', undefined])('refuses an unexpected file count: %s', (count) => {
    expect(oxlintReportProblems(report({ number_of_files: count }), 2, 31)).toContain(
      'Oxlint did not analyze the expected 2 source file(s)',
    )
  })

  it.each([0, 30, 32, '31', undefined])('refuses an unexpected rule count: %s', (count) => {
    expect(oxlintReportProblems(report({ number_of_rules: count }), 2, 31)).toContain(
      'Oxlint did not enable the expected 31 rule(s)',
    )
  })

  it('reports warnings as findings even if an analyzer would exit zero', () => {
    const output: string = report({
      diagnostics: [
        {
          filename: 'src/Card.tsx',
          code: 'jsx-a11y(alt-text)',
          message: 'missing alt',
          severity: 'warning',
        },
      ],
    })
    expect(oxlintReportProblems(output, 2, 31)).toEqual(['src/Card.tsx jsx-a11y(alt-text): missing alt'])
  })

  it.each([null, {}, { message: 1 }])('refuses an unreadable diagnostic: %s', (diagnostic) => {
    expect(oxlintReportProblems(report({ diagnostics: [diagnostic] }), 2, 31).join(' ')).toContain(
      'malformed Oxlint diagnostic',
    )
  })

  it('retains a legitimate empty scope only when the expected scope is empty', () => {
    expect(oxlintReportProblems(report({ number_of_files: 0 }), 0, 31)).toEqual([])
  })
})

describe('the owned invocation', () => {
  it('keeps file arguments intact behind the end-of-options marker', () => {
    const files: readonly string[] = ['src/with spaces.tsx', 'src/--config=other.tsx']
    const arguments_: readonly string[] = oxlintArguments('/owned config/oxlint.json', files)
    expect(arguments_.slice(arguments_.indexOf('--') + 1)).toEqual(files)
    expect(arguments_).toContain('/owned config/oxlint.json')
    expect(arguments_).toContain('--disable-nested-config')
    expect(arguments_).toContain('--no-ignore')
    expect(arguments_).toContain('--deny-warnings')
    expect(arguments_).not.toContain('--fix')
  })

  it('removes the terminal variable under which Oxlint writes each path as a file:// URL', () => {
    expect(Object.keys(oxlintEnvironment)).toContain('TERMINAL_EMULATOR')
    expect(oxlintEnvironment['TERMINAL_EMULATOR']).toBeUndefined()
  })
})

const foreignDiagnostic = (changes: Readonly<Record<string, unknown>> = {}): Record<string, unknown> => ({
  message: 'Unused eslint-disable directive (no problems were reported).',
  severity: 'error',
  filename: 'src/Typed.tsx',
  labels: [{ span: { line: 7 } }],
  ...changes,
})

const legacy: readonly { readonly file: string; readonly line: number }[] = [{ file: 'src/Typed.tsx', line: 7 }]

/** Where Oxlint ran: absolute, and with a space a `file://` URL escapes. */
const ROOT: string = path.resolve('/work/the member')

const urlOf = (root: string, file: string): string => pathToFileURL(path.join(root, file)).href

describe('one owner for unused directives', () => {
  it('leaves only a parser-confirmed foreign directive to ESLint', () => {
    expect(
      oxlintReportProblems(report({ diagnostics: [foreignDiagnostic()] }), 2, 31, {
        exitCode: 1,
        root: ROOT,
        legacy,
      }),
    ).toEqual([])
  })

  it.each([
    { filename: 'src/Other.tsx' },
    { labels: [{ span: { line: 8 } }] },
    { labels: undefined },
    { code: 'jsx-a11y(alt-text)' },
    { severity: 'warning' },
    { message: 'Unused oxlint-disable directive (no problems were reported).' },
  ])('refuses a diagnostic without the exact foreign owner and location: %s', (changes) => {
    expect(
      oxlintReportProblems(report({ diagnostics: [foreignDiagnostic(changes)] }), 2, 31, {
        exitCode: 1,
        root: ROOT,
        legacy,
      }),
    ).not.toEqual([])
  })

  it('keeps a native finding beside a foreign directive', () => {
    const output: string = report({
      diagnostics: [
        foreignDiagnostic(),
        {
          message: 'missing alt',
          filename: 'src/Typed.tsx',
          code: 'jsx-a11y(alt-text)',
          severity: 'error',
        },
      ],
    })
    expect(oxlintReportProblems(output, 2, 31, { exitCode: 1, root: ROOT, legacy }).join(' ')).toContain('missing alt')
  })

  it.each([1, 2, 124, 127])('refuses an unexplained nonzero process status: %s', (exitCode) => {
    expect(oxlintReportProblems(report(), 2, 31, { exitCode, root: ROOT, legacy }).join(' ')).toContain(
      'exited with status',
    )
  })

  it('refuses a process failure even when a foreign diagnostic is present', () => {
    expect(
      oxlintReportProblems(report({ diagnostics: [foreignDiagnostic()] }), 2, 31, {
        exitCode: 2,
        root: ROOT,
        legacy,
      }).join(' '),
    ).toContain('exited with status')
  })
})

describe('process evidence outside the native report', () => {
  it.each(['native startup failure', 'the process was killed by SIGKILL', 'unexpected stderr'])(
    'rejects %s even beside a delegated foreign directive',
    (extra) => {
      const output: string = report({ diagnostics: [foreignDiagnostic()] })
      expect(
        oxlintReportProblems(output, 2, 31, {
          exitCode: 1,
          root: ROOT,
          legacy,
          output: `${output}\n${extra}`,
        }),
      ).toContain('Oxlint produced output outside its diagnostic report')
    },
  )

  it('accepts the complete report with insignificant surrounding whitespace', () => {
    const output: string = report({ diagnostics: [foreignDiagnostic()] })
    expect(
      oxlintReportProblems(output, 2, 31, {
        exitCode: 1,
        root: ROOT,
        legacy,
        output: `\n${output}\n`,
      }),
    ).toEqual([])
  })
})

// A JetBrains terminal makes Oxlint write each path as an absolute file:// URL rather than relative to the member.
describe('the spellings of a report path', () => {
  it.each(['src/Typed.tsx', './src/Typed.tsx', urlOf(ROOT, 'src/Typed.tsx')])(
    'leaves a foreign directive to ESLint whichever way its file is spelled: %s',
    (filename) => {
      expect(
        oxlintReportProblems(report({ diagnostics: [foreignDiagnostic({ filename })] }), 2, 31, {
          exitCode: 1,
          root: ROOT,
          legacy,
        }),
      ).toEqual([])
    },
  )

  it.each([
    urlOf(ROOT, 'src/Other.tsx'),
    urlOf(path.resolve('/work/another member'), 'src/Typed.tsx'),
    'file://host/work/the%20member/src/Typed.tsx',
    'file:not a path',
  ])('refuses a file:// path that names no directive ESLint owns: %s', (filename) => {
    expect(
      oxlintReportProblems(report({ diagnostics: [foreignDiagnostic({ filename })] }), 2, 31, {
        exitCode: 1,
        root: ROOT,
        legacy,
      }),
    ).not.toEqual([])
  })

  it('names a native finding by its member path when Oxlint wrote a file:// URL', () => {
    const output: string = report({
      diagnostics: [
        {
          filename: urlOf(ROOT, 'src/Card.tsx'),
          code: 'jsx-a11y(alt-text)',
          message: 'missing alt',
          severity: 'error',
        },
      ],
    })
    expect(oxlintReportProblems(output, 2, 31, { exitCode: 1, root: ROOT, legacy: [] })).toEqual([
      'Oxlint exited with status 1 without establishing conformance',
      'src/Card.tsx jsx-a11y(alt-text): missing alt',
    ])
  })
})
