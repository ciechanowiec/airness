import { describe, expect, it } from 'vitest'
import { developmentStylesheetImports, type StylesheetMember } from '@/lint/stylesheet-dependencies.js'

const STYLESHEET: string = 'src/styles/app.css'

const MANIFEST: Readonly<Record<string, unknown>> = {
  dependencies: { daisyui: '5.8.3', '@fontsource/inter': '5.3.0' },
  devDependencies: { tailwindcss: '4.3.5', '@fontsource/geist-mono': '5.3.0', 'open-props': '1.7.0' },
}

const memberWith = (
  texts: Readonly<Record<string, string>>,
  overrides: Partial<StylesheetMember> = {},
): StylesheetMember => ({
  files: Object.keys(texts),
  read: (file: string): string => texts[file] ?? '',
  manifest: MANIFEST,
  sourceRoots: ['src', 'tests', 'scripts'],
  generatedArtefacts: [],
  ...overrides,
})

const findingsOf = (text: string, file: string = STYLESHEET): readonly string[] =>
  developmentStylesheetImports(memberWith({ [file]: text }))

describe('the development-only dependencies a production stylesheet loads', () => {
  it('names the stylesheet, the rule, the specifier and the package to move', () => {
    expect(findingsOf('@import "tailwindcss" source(none);\n')).toEqual([
      'src/styles/app.css: @import "tailwindcss" ships tailwindcss, a development-only dependency; ' +
        'move it to dependencies, so the third-party notices name it',
    ])
  })

  it.each([
    ['a double-quoted import', '@import "open-props";'],
    ['a single-quoted import', "@import 'open-props';"],
    ['an import through a quoted url()', '@import url("open-props/style.css");'],
    ['an import through a bare url()', '@import url(open-props/style.css);'],
    ['an import with a layer', '@import "open-props" layer(base);'],
    ["Tailwind's @plugin", '@plugin "open-props";'],
    ["Tailwind's @reference", '@reference "open-props";'],
    ["Sass's @use", '@use "open-props";'],
    ["Sass's @use through the pkg: scheme", '@use "pkg:open-props";'],
    ["Sass's @forward", "@forward 'open-props/theme';"],
    ["webpack's ~ prefix", '@import "~open-props/style.css";'],
  ])('reads %s', (_: string, text: string) => {
    expect(findingsOf(text)).toHaveLength(1)
    expect(findingsOf(text)[0]).toContain('ships open-props,')
  })

  it('reads a scoped package with a subpath as the package itself', () => {
    expect(findingsOf('@import "@fontsource/geist-mono/400.css";')).toEqual([
      expect.stringContaining('ships @fontsource/geist-mono,'),
    ])
  })

  it('reports every loading rule of a stylesheet, and an SCSS file as a CSS one', () => {
    expect(findingsOf('@import "tailwindcss";\n@plugin "open-props";\n', 'src/theme.scss')).toHaveLength(2)
  })

  it('passes a production dependency, and one the member declares in both blocks', () => {
    expect(findingsOf('@plugin "daisyui";\n@import "@fontsource/inter";')).toEqual([])
    const both: StylesheetMember = memberWith(
      { [STYLESHEET]: '@import "tailwindcss";' },
      { manifest: { dependencies: { tailwindcss: '4.3.5' }, devDependencies: { tailwindcss: '4.3.5' } } },
    )
    expect(developmentStylesheetImports(both)).toEqual([])
  })

  it('passes a package the member does not declare, which the resolution gates judge', () => {
    expect(findingsOf('@import "undeclared-package";')).toEqual([])
  })

  it.each([
    ['a relative path', '@import "./tokens.css";'],
    ['a parent path', '@import "../tokens.css";'],
    ['an absolute path', '@import "/tokens.css";'],
    ['a remote stylesheet', '@import url("https://example.invalid/open-props.css");'],
    ['a Sass built-in module', '@use "sass:math";'],
    ['a fragment', '@import "#tokens";'],
  ])('passes %s', (_: string, text: string) => {
    expect(findingsOf(text)).toEqual([])
  })

  it('passes a loading rule inside a comment', () => {
    expect(findingsOf('/* @import "tailwindcss"; */\n.card { color: red; }')).toEqual([])
  })

  it('judges no stylesheet outside the production roots, no generated one and no file that is no stylesheet', () => {
    const text: string = '@import "tailwindcss";'
    expect(findingsOf(text, 'tests/fixture.css')).toEqual([])
    expect(findingsOf(text, 'scripts/print.css')).toEqual([])
    expect(findingsOf(text, 'vendor/theme.css')).toEqual([])
    expect(findingsOf(text, 'src/styles/app.ts')).toEqual([])
    const generated: StylesheetMember = memberWith({ [STYLESHEET]: text }, { generatedArtefacts: ['src/styles/**'] })
    expect(developmentStylesheetImports(generated)).toEqual([])
  })
})
