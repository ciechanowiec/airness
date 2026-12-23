import { describe, expect, it } from 'vitest'
import { findHoverMotion, type HoverMotion } from '@/lint/hover-motion.js'

const motionsIn = (stylesheet: string): readonly string[] =>
  findHoverMotion(stylesheet).map((found: HoverMotion): string => found.motion)

describe('findHoverMotion', () => {
  it.each([
    ['.card:hover { transform: translateY(-4px); }', 'transform: translateY(-4px)'],
    ['.card:hover { translate: 0 -4px; }', 'translate: 0 -4px'],
    ['.card:hover .icon { scale: 1.1; }', 'scale: 1.1'],
    ['.card { &:hover { rotate: 2deg; } }', 'rotate: 2deg'],
    ['.card:hover { animation: lift 1s; }', 'animation: lift 1s'],
    ['.card:hover { animation-name: lift; }', 'animation-name: lift'],
    ['@media (width >= 40rem) { .card:hover { scale: 1.1; } }', 'scale: 1.1'],
    ['.card { @media (hover: none) { &:hover { scale: 1.1; } } }', 'scale: 1.1'],
    ['.card:hover { @apply rounded -translate-y-1; }', '-translate-y-1'],
    ['.card:hover:not(:focus) { scale: 1.1; }', 'scale: 1.1'],
  ])('reports movement a touch screen would leave behind in %s', (stylesheet: string, motion: string) => {
    expect(motionsIn(stylesheet)).toEqual([motion])
  })

  it.each([
    '@media (hover: hover) { .card:hover { transform: translateY(-4px); } }',
    '@media (any-hover:hover) and (pointer: fine) { .card:hover { scale: 1.1; } }',
    '.card:hover { @media (hover: hover) { scale: 1.1; } }',
    '.card { @variant hover { scale: 1.1; } }',
    '.card { @include on-hover { &:hover { scale: 1.1; } } }',
    '.card:hover { color: red; opacity: 0.8; animation-play-state: paused; }',
    '.card:hover { transform: none; translate: 0; scale: 1; }',
    '.card:hover, .card:focus-visible { scale: 1.1; }',
    '.skip:not(:hover) { transform: translateY(-4em); }',
    '.card:hover { @apply underline translate-none; }',
    '.card { transform: rotate(2deg); }',
  ])('leaves alone what stays put, or moves only where a device hovers: %s', (stylesheet: string) => {
    expect(motionsIn(stylesheet)).toEqual([])
  })

  it('says which line moves', () => {
    expect(findHoverMotion('$rise: -4px; // up\n.card {\n  &:hover {\n    translate: 0 $rise;\n  }\n}\n')).toEqual([
      { line: 4, motion: 'translate: 0 $rise' },
    ])
  })
})
