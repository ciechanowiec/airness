import { describe, expect, it } from 'vitest'
import {
  type ArbitraryValueViolation,
  findArbitraryValues,
  findRefusedClasses,
  type RefusedClass,
} from '@/lint/tailwind-tokens.js'

const isReported = (line: string): boolean => findArbitraryValues(line).length > 0

const valuesIn = (content: string): readonly string[] =>
  findArbitraryValues(content).map((violation: ArbitraryValueViolation): string => violation.value)

describe('findArbitraryValues', () => {
  it('flags a colour written as a literal instead of a theme token', () => {
    expect(valuesIn('<div className="bg-[#0a7] p-4" />')).toEqual(['-[#0a7]'])
  })

  it('flags a size written as a literal, and says where it is', () => {
    const [violation]: readonly ArbitraryValueViolation[] = findArbitraryValues('\n  className="translate-y-[2px]"')
    expect(violation).toEqual({ line: 2, column: 25, value: '-[2px]' })
  })

  it('reports every literal on a line rather than stopping at the first', () => {
    expect(valuesIn('className="bg-[#0a7] p-[13px] m-[2rem]"')).toEqual(['-[#0a7]', '-[13px]', '-[2rem]'])
  })

  it('accepts markup whose every value comes from the theme', () => {
    expect(valuesIn('<div className="bg-primary p-4 rounded-lg" />')).toEqual([])
  })

  // The two cases the rule must not confuse with a value, and the reason the match is what it is.
  it('leaves an arbitrary variant alone, because a selector prefix is not a value', () => {
    expect(valuesIn('className="data-[state=open]:bg-primary [&>tr]:border-0"')).toEqual([])
  })

  it('leaves TypeScript index access alone, which carries no dash before the bracket', () => {
    expect(valuesIn('const chip: string = medalChip[result.medal]')).toEqual([])
  })

  it('finds nothing in an empty file', () => {
    expect(valuesIn('')).toEqual([])
  })
})

describe('utilities whose bracket takes a property rather than a value', () => {
  it('accepts a transition naming the properties that animate', () => {
    // Not a colour, size, spacing, radius or motion VALUE - there is no theme namespace it could come
    // from, so reporting it asked for a token that cannot exist.
    expect(findArbitraryValues('<div className="transition-[color,box-shadow]" />')).toEqual([])
  })

  it('accepts will-change naming the property about to change', () => {
    expect(findArbitraryValues('<div className="will-change-[margin-top]" />')).toEqual([])
  })

  it('still reports a value on a utility that has a theme namespace', () => {
    expect(findArbitraryValues('<div className="bg-[#0a7]" />')).toHaveLength(1)
  })

  it('still reports a duration, which motion tokens do cover', () => {
    expect(findArbitraryValues('<div className="duration-[400ms]" />')).toHaveLength(1)
  })
})

describe('a bracketed value that reads a custom property', () => {
  it('accepts a margin taken from a runtime custom property', () => {
    // The value is computed at render, so no static theme token could hold it.
    expect(findArbitraryValues('<div className="mb-[var(--section-gap)]" />')).toEqual([])
  })

  it('accepts a calculation over a custom property', () => {
    expect(findArbitraryValues('<div className="basis-[calc(var(--tile-basis)_-_2rem)]" />')).toEqual([])
  })

  it('still reports a calculation over lengths the theme could hold', () => {
    // Arithmetic on two absolute lengths: both belong in the theme, so the calculation does too.
    expect(findArbitraryValues('<div className="w-[calc(100px+2rem)]" />')).toHaveLength(1)
  })

  // This case USED to be the example of a calculation "over only literals" and reported. That reading
  // was wrong on the rule's own stated principle: a percentage is not a literal length, it resolves
  // against whatever contains the element, so the number it produces is not knowable where a token
  // would have to be written - which is exactly why `var(--x)` beside it is excused.
  it('accepts a calculation whose result depends on the container or the viewport', () => {
    expect(findArbitraryValues('<div className="w-[calc(100%-1px)]" />')).toEqual([])
    expect(findArbitraryValues('<div className="h-[calc(50vh-2rem)]" />')).toEqual([])
  })

  it('still reports a bare viewport unit, which is a value and not a calculation', () => {
    expect(findArbitraryValues('<div className="h-[50vh]" />')).toHaveLength(1)
  })
})

// The rule governs colour, size, spacing, radius and motion values, and Tailwind v4 has a theme
// namespace for each. Two shapes have none, so reporting them asked a project for a token that could
// not be written and left a suppression as the only way out - which spends a real allowance on a false
// finding. The line between them and a genuine finding is narrow and worth pinning on both sides.
describe('values no theme namespace could hold', () => {
  it('exempts the flex shorthand, which is a behaviour triple rather than a value', () => {
    expect(isReported('<div className="flex-[1_0_auto]" />')).toBe(false)
    expect(isReported('<div className="flex-[0_0_auto]" />')).toBe(false)
  })

  it('still reports flex-[1], because Tailwind ships flex-1 for it', () => {
    // Not the same defect as the shorthand: here a utility already exists and was written around.
    expect(isReported('<div className="flex-[1]" />')).toBe(true)
  })

  it('exempts a calc() value, which is relative to whatever contains the element', () => {
    expect(isReported('<div className="w-[calc(100%-1px)]" />')).toBe(false)
  })

  it('still reports a fixed size, an aspect ratio and a grid span', () => {
    // The neighbours of the exemptions, so widening one cannot quietly take these with it.
    expect(isReported('<div className="w-[345px]" />')).toBe(true)
    expect(isReported('<div className="aspect-[604/338]" />')).toBe(true)
    expect(isReported('<div className="col-[1/-1]" />')).toBe(true)
  })

  it('does not exempt a flex-shaped value on a utility that is not flex', () => {
    // The test reads the utility before the bracket, so `shadow-[0_0_6px_#000]` - which also carries
    // spaces - stays a finding, because --shadow-* is a namespace it could have come from.
    expect(isReported('<div className="shadow-[0_0_6px_#000]" />')).toBe(true)
  })
})

// An arbitrary property is the same hardcoded value spelled as a whole class: `[padding:13px]` states the
// number `p-[13px]` does. It opens where a class opens, and only a number or a colour is a finding.
describe('arbitrary properties', () => {
  it.each([
    ['<div className="[padding:13px]" />', '[padding:13px]'],
    ['<div className="hover:[color:#0a7]" />', '[color:#0a7]'],
    ["<div className='[margin-top:-2px] p-4' />", '[margin-top:-2px]'],
    ['<div className={`flex [gap:.5rem]`} />', '[gap:.5rem]'],
    ['<div className="![color:rgb(0,0,0)]" />', '[color:rgb(0,0,0)]'],
    ['<div className="[background-color:oklch(70%_0.1_200)]" />', '[background-color:oklch(70%_0.1_200)]'],
    ['<div className="[--gap:13px]" />', '[--gap:13px]'],
    ['<div className="[transition-duration:400ms]" />', '[transition-duration:400ms]'],
    ['[padding:13px]', '[padding:13px]'],
  ])('reports the arbitrary property in %s', (line: string, value: string) => {
    expect(valuesIn(line)).toEqual([value])
  })

  it('says where an arbitrary property is', () => {
    expect(findArbitraryValues('\n  className="md:[padding:13px]"')).toEqual([
      { line: 2, column: 17, value: '[padding:13px]' },
    ])
  })

  it('reports values and properties on one line in the order they are written', () => {
    expect(valuesIn('className="[padding:13px] bg-[#0a7] [color:#fff]"')).toEqual([
      '[padding:13px]',
      '-[#0a7]',
      '[color:#fff]',
    ])
  })

  it.each([
    '<div className="[mask-type:luminance]" />',
    '<div className="[content-visibility:auto]" />',
    '<div className="[font-family:Inter2]" />',
    '<div className="[padding:var(--gap)]" />',
    '<div className="[width:calc(100%-1px)]" />',
    '<div className="[&>tr]:border-0 data-[state=open]:bg-primary" />',
    '<div className="[@media(min-width:900px)]:flex" />',
    'type Scores = { [key: string]: number }',
    'type Scores = { [key:string]: number }',
    'const chip: string = medalChip[result.medal]',
    'const picked = items[index]',
  ])('leaves alone what states no themeable value: %s', (line: string) => {
    expect(valuesIn(line)).toEqual([])
  })
})

const refusedIn = (markup: string): readonly string[] =>
  findRefusedClasses(markup, false).map((violation: RefusedClass): string => violation.value)

describe('findRefusedClasses', () => {
  it.each([
    ['<div className="rounded transition-all" />', 'transition-all'],
    ['<div class="transition-all duration-200">', 'transition-all'],
    ["cva('hover:transition-all')", 'transition-all'],
    ['<div className="!transition-all" />', 'transition-all'],
    ['<div className="transition-all!" />', 'transition-all'],
    ['<div className="transition-[all]" />', 'transition-[all]'],
    ['<div className="[transition:all_200ms]" />', '[transition:all_200ms]'],
    ['<div className="md:[transition-property:all]" />', '[transition-property:all]'],
    ['<div className="lg:h-screen" />', 'h-screen'],
    ['<div class="w-screen">', 'w-screen'],
    ['<div className="min-w-dvw" />', 'min-w-dvw'],
  ])(
    'flags a class that animates every property, or sizes to a window no reader sees, in %s',
    (markup: string, value: string) => {
      expect(refusedIn(markup)).toEqual([value])
    },
  )

  it('says where the class is', () => {
    expect(findRefusedClasses('\n  className="p-4 transition-all"', false)).toMatchObject([
      { line: 2, column: 18, value: 'transition-all' },
    ])
  })

  it.each([
    '<div className="transition-colors transition-[opacity,scale] transition" />',
    '<div className="transition-none" />',
    '<div className="my-transition-all-card" />',
    '<div className="[transition-property:opacity]" />',
    '<div className="min-h-screen h-dvh max-w-screen w-full" />',
  ])('leaves alone what names its properties, or is another class: %s', (markup: string) => {
    expect(refusedIn(markup)).toEqual([])
  })

  it('reads a stylesheet only where it applies utilities', () => {
    const stylesheet: string =
      '/* never transition-all */\n.card {\n  @apply rounded hover:transition-all;\n}\n.transition-all { top: 0; }\n'
    expect(findRefusedClasses(stylesheet, true)).toMatchObject([{ line: 3, column: 24, value: 'transition-all' }])
  })
})
