import { describe, expect, it } from 'vitest'
import { findSpeltColours, type SpeltColour } from '@/lint/colour-tokens.js'

const NAMED: string = ':root { --brand: #C2132B; --ink: #18181b; --line: #cccccc; --glow: oklch(0.7 0.2 40 / 50%); }'

const speltIn = (stylesheet: string, named: string = NAMED): readonly string[] =>
  findSpeltColours([
    { file: 'src/tokens.css', text: named },
    { file: 'src/page.scss', text: stylesheet },
  ]).map(({ colour, holder }: SpeltColour): string => `${colour} ${holder}`)

describe('findSpeltColours', () => {
  it.each([
    ['a { color: #c2132b; }', '#c2132b var(--brand)'],
    ['a { color: #C2132BFF; }', '#C2132BFF var(--brand)'],
    ['a { color: rgb(194, 19, 43); }', 'rgb(194, 19, 43) var(--brand)'],
    ['a { color: rgb(194 19 43); }', 'rgb(194 19 43) var(--brand)'],
    ['a { border: 1px solid #c2132b; }', '#c2132b var(--brand)'],
    ['a { background: linear-gradient(90deg, #c2132b 0 24%, white); }', '#c2132b var(--brand)'],
    ['a { background: color-mix(in srgb, #c2132b 40%, white); }', '#c2132b var(--brand)'],
    ['a { box-shadow: 0 0 4px oklch(0.7  0.2 40/50%); }', 'oklch(0.7  0.2 40/50%) var(--glow)'],
    ['@media print { a { &:hover { color: #c2132b; } } }', '#c2132b var(--brand)'],
  ])('reports a colour a token holds in %s', (stylesheet: string, found: string) => {
    expect(speltIn(stylesheet)).toEqual([found])
  })

  it.each([
    'a { color: var(--brand); }',
    'a { color: var(--accent, #c2132b); }',
    'a { color: #c2132c; }',
    'a { color: rgb(194 19 43 / 50%); }',
    'a { border-color: #ccc; outline-color: #cccccc; }',
    'a { color: darken(#c2132b, 10%); }',
    'a { color: color.adjust(#c2132b, $lightness: 10%); }',
    'a { background: url("data:image/svg+xml,#c2132b"); }',
    'a { --badge: #c2132b; }',
    'a::before { content: "#c2132bx"; }',
  ])('passes %s', (stylesheet: string) => {
    expect(speltIn(stylesheet)).toEqual([])
  })

  it('names a Sass variable as it is written, and the first of two tokens that hold one colour', () => {
    expect(speltIn('a { color: #abc123; }', '$brand: #abc123 !default;')).toEqual(['#abc123 $brand'])
    expect(speltIn('a { color: #abc123; }', ':root { --first: #abc123; --second: #abc123; }')).toEqual([
      '#abc123 var(--first)',
    ])
  })

  it('leaves out every spelling of a grey, and a token that holds more than one colour', () => {
    const greys: string =
      ':root { --a: hsl(0 0% 40%); --b: oklch(0.5 0 0); --c: rgb(9 9 9 / 20%); --d: oklab(0.5 0 0); }'
    expect(speltIn('a { color: hsl(0 0% 40%); fill: oklch(0.5 0 0); }', greys)).toEqual([])
    expect(speltIn('a { color: rgb(9 9 9 / 20%); fill: oklab(0.5 0 0); }', greys)).toEqual([])
    expect(speltIn('a { color: #abc123; }', ':root { --edge: 1px solid #abc123; }')).toEqual([])
  })

  it('names the file and the line', () => {
    expect(
      findSpeltColours([{ file: 'src/site.css', text: ':root { --brand: #c2132b; }\na {\n  color: #c2132b;\n}\n' }]),
    ).toEqual([{ file: 'src/site.css', line: 3, colour: '#c2132b', holder: 'var(--brand)' }])
  })
})
