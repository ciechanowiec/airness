import { Linter } from 'eslint'
import tseslint from 'typescript-eslint'
import { describe, expect, it } from 'vitest'
import { LOCALE_RESTRICTIONS } from '@/eslint/eslint-locale.js'

// Collation and formatting linted on their own: every spelling that leaves the locale to the runtime is reported
// once, and every spelling that names it, or whose locale syntax cannot read, is passed over.

const linter: Linter = new Linter({ configType: 'flat' })

const tagsOf = (code: string): readonly string[] =>
  linter
    .verify(
      code,
      [
        {
          files: ['**/*.ts'],
          languageOptions: { parser: tseslint.parser },
          rules: { 'no-restricted-syntax': ['error', ...LOCALE_RESTRICTIONS] },
        },
      ],
      'format.ts',
    )
    .map((message: Linter.LintMessage): string => /^\[([a-z-]+)\]/u.exec(message.message)?.[1] ?? message.message)

describe('implicit-locale', () => {
  it.each([
    'names.sort((a, b) => a.localeCompare(b))',
    'a?.localeCompare(b)',
    "a['localeCompare'](b)",
    'a.localeCompare(b, undefined, { numeric: true })',
    'new Intl.Collator()',
    'Intl.Collator()',
    'new Intl.Collator(undefined, { sensitivity: "base" })',
    'new Intl.NumberFormat()',
    "new Intl['NumberFormat']()",
    'new globalThis.Intl.PluralRules()',
    "new window['Intl'].RelativeTimeFormat()",
    'new Intl.ListFormat()',
    'new Intl.DisplayNames(undefined, { type: "region" })',
    'new Intl.DurationFormat()',
    'new Intl.DateTimeFormat()',
    'new Intl.DateTimeFormat().format(date)',
    'amount.toLocaleString()',
    'amount.toLocaleString(undefined, { maximumFractionDigits: 2 })',
    'date.toLocaleDateString()',
    "date['toLocaleTimeString']()",
    'name.toLocaleUpperCase()',
    'name?.toLocaleLowerCase()',
  ])('reports %s', (code: string) => {
    expect(tagsOf(code)).toEqual(['implicit-locale'])
  })

  it.each([
    "names.sort((a, b) => a.localeCompare(b, 'en'))",
    "a.localeCompare(b, 'pl', { numeric: true })",
    'a.localeCompare(b, locale)',
    'a.localeCompare(...pair)',
    "new Intl.Collator('en')",
    'new Intl.Collator(locale, { sensitivity: "base" })',
    "Intl.NumberFormat('en', { style: 'percent' })",
    "new Intl.PluralRules(['en', 'pl'])",
    'new Intl.ListFormat(...formatArguments)',
    'new Intl.Segmenter()',
    'new Intl.DateTimeFormat().resolvedOptions().locale',
    'Intl.NumberFormat().resolvedOptions().numberingSystem',
    'Intl.Collator.supportedLocalesOf(locales)',
    "amount.toLocaleString('en')",
    'date.toLocaleDateString(locale, options)',
    "name.toLocaleUpperCase('tr')",
    'value.toString()',
    'name.toUpperCase()',
  ])('passes %s', (code: string) => {
    expect(tagsOf(code)).toEqual([])
  })
})
