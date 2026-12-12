import { Linter } from 'eslint'
import tseslint from 'typescript-eslint'
import { describe, expect, it } from 'vitest'
import { NO_RECORDED_EXPECTATIONS, NO_TEST_RETRY } from '@/eslint/eslint-test-rules.js'

// The recorded-expectation and retry tables linted on their own: every spelling Vitest and Playwright accept is
// reported once, and the neighbouring spellings that record or retry nothing are passed over.

const linter: Linter = new Linter({ configType: 'flat' })

const reportsOf = (code: string): number =>
  linter.verify(
    code,
    [
      {
        files: ['**/*.ts'],
        languageOptions: { parser: tseslint.parser },
        rules: { 'no-restricted-syntax': ['error', ...NO_RECORDED_EXPECTATIONS, ...NO_TEST_RETRY] },
      },
    ],
    'example.spec.ts',
  ).length

describe('recorded expectations', () => {
  it.each([
    'expect(describe(basket)).toMatchSnapshot()',
    'expect(describe(basket)).toMatchInlineSnapshot(\'"5 EUR"\')',
    "await expect(render(page)).toMatchFileSnapshot('./page.html')",
    'expect(() => parse(input)).toThrowErrorMatchingSnapshot()',
    'expect(() => parse(input)).toThrowErrorMatchingInlineSnapshot()',
    'expect(value).not.toMatchSnapshot()',
    'await expect(load()).resolves.toMatchInlineSnapshot()',
    'expect.soft(value).toMatchSnapshot()',
    "expect(value)['toMatchSnapshot']()",
    'await expect(page).toHaveScreenshot()',
    "await expect(page.getByRole('main')).toHaveScreenshot('main.png')",
    'expect(await page.screenshot()).toMatchSnapshot()',
    "await expect(page.getByRole('navigation')).toMatchAriaSnapshot('- link')",
    'await expect.soft(page).toHaveScreenshot()',
  ])('reports %s', (code: string) => {
    expect(reportsOf(code)).toBe(1)
  })

  it.each([
    "expect(describe(basket)).toBe('5 EUR')",
    "await expect(page.getByRole('main')).toHaveText('Total: 5 EUR')",
    "expect(() => parse(input)).toThrow('unexpected token')",
    'const shot = await page.screenshot()',
    'expect(snapshot).toEqual(expected)',
  ])('passes %s', (code: string) => {
    expect(reportsOf(code)).toBe(0)
  })
})

describe('retried tests', () => {
  it.each([
    "it('totals', { retry: 3 }, () => {})",
    "it('totals', () => {}, { retry: 3 })",
    "test('totals', { retry: 1 }, () => {})",
    "describe('basket', { retry: 2 }, () => {})",
    "suite('basket', { 'retry': 2 }, () => {})",
    "it.each([1, 2])('totals %i', { retry: 3 }, () => {})",
    "it.skipIf(slow)('totals', { retry: 3 }, () => {})",
    "describe.each([1])('basket %i', { retry: 2 }, () => {})",
    'test.describe.configure({ retries: 2 })',
    "test.describe.configure({ mode: 'serial', retries: 1 })",
  ])('reports %s', (code: string) => {
    expect(reportsOf(code)).toBe(1)
  })

  it.each([
    "it('totals', { timeout: 1000 }, () => {})",
    "test.describe.configure({ mode: 'parallel' })",
    "it('retries a request', () => { send({ retry: 3 }) })",
    'const options = { retries: 2 }',
  ])('passes %s', (code: string) => {
    expect(reportsOf(code)).toBe(0)
  })
})
