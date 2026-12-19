import { Linter } from 'eslint'
import tseslint from 'typescript-eslint'
import { describe, expect, it } from 'vitest'
import nodeConfig from '@/eslint/eslint.js'
import { motionStyleBlock } from '@/eslint/eslint-motion-style.js'

// A Motion element is reported where its style names a property on some renders and not on others, by every
// spelling syntax can read, and passed where its keys hold, where syntax cannot read them, or where Motion did
// not make the element.

const RULE: string = 'airness-ui/motion-style-keys'

const MOTION_IMPORT: string = "import { motion } from 'motion/react'\n"

const linter: Linter = new Linter({ configType: 'flat' })

const messagesOf = (code: string, file: string = 'panel.tsx'): readonly Linter.LintMessage[] =>
  linter.verify(
    code,
    [
      {
        files: ['**/*.tsx', '**/*.jsx'],
        languageOptions: {
          parser: tseslint.parser,
          parserOptions: { ecmaFeatures: { jsx: true } },
        },
      },
      motionStyleBlock,
    ],
    file,
  )

const reportsOf = (code: string, file?: string): readonly string[] =>
  messagesOf(code, file).map((message: Linter.LintMessage): string => {
    expect(message.ruleId).toBe(RULE)
    return message.message
  })

// A component rendering the given element, under the given imports.
const panel = (element: string, imports: string = MOTION_IMPORT): string =>
  `${imports}export const Panel = ({ isOn, fade, y, base }) => (\n  ${element}\n)\n`

describe('motion-style-keys', () => {
  it.each([
    ['a ternary spread of the style attribute', '<motion.div {...(isOn ? { style: { opacity: fade } } : {})} />'],
    [
      'a ternary spread with an undefined branch',
      '<motion.div {...(isOn ? { style: { opacity: fade } } : undefined)} />',
    ],
    ['a ternary spread with a null branch', '<motion.div {...(isOn ? { style: { opacity: fade } } : null)} />'],
    ['a ternary spread whose style is a variable', '<motion.div {...(isOn ? { style: base } : {})} />'],
    ['a ternary spread whose style is shorthand', '<motion.div {...(isOn ? { style } : {})} />'],
    ['a ternary spread with the branches swapped', '<motion.div {...(isOn ? {} : { style: { opacity: fade } })} />'],
    ['a logical spread of the style attribute', '<motion.div {...(isOn && { style: { opacity: fade } })} />'],
    ['a spread whose style key is quoted', "<motion.div {...(isOn ? { 'style': { opacity: fade } } : {})} />"],
    ['a spread under a type assertion', '<motion.div {...((isOn ? { style: base } : {}) as object)} />'],
    ['a spread under satisfies', '<motion.div {...((isOn ? { style: base } : {}) satisfies object)} />'],
    ['a style given only on one branch', '<motion.div style={isOn ? base : undefined} />'],
    ['a style given as nothing with void', '<motion.div style={isOn ? base : void 0} />'],
    ['a style given as null on one branch', '<motion.div style={isOn ? { opacity: fade } : null} />'],
    ['a style given through a logical and', '<motion.div style={isOn && { opacity: fade }} />'],
    ['a style falling back to nothing', '<motion.div style={base ?? undefined} />'],
    [
      'a spread whose style a later spread may replace',
      '<motion.div {...(isOn ? { style: { opacity: fade }, ...base } : {})} />',
    ],
  ])('reports %s', (_name: string, element: string) => {
    const reports: readonly string[] = reportsOf(panel(element))
    expect(reports).toHaveLength(1)
    expect(reports[0]).toMatch(/^This Motion element (?:has a style|names opacity in its style) on some renders/u)
  })

  it.each([
    ['branches that name different keys', '<motion.div style={isOn ? { opacity: fade } : { y }} />', 'opacity, y'],
    ['a ternary spread of a key', '<motion.div style={{ y, ...(isOn ? { opacity: fade } : {}) }} />', 'opacity'],
    ['a logical spread of a key', '<motion.div style={{ y, ...(isOn && { opacity: fade }) }} />', 'opacity'],
    ['a key that may be undefined', '<motion.div style={{ opacity: isOn ? fade : undefined }} />', 'opacity'],
    ['a key that may be null', '<motion.div style={{ opacity: isOn ? null : fade }} />', 'opacity'],
    ['a key given through a logical and', '<motion.div style={{ opacity: isOn && fade }} />', 'opacity'],
    ['a key falling back to undefined', '<motion.div style={{ opacity: fade ?? undefined }} />', 'opacity'],
    ['a quoted key that may be undefined', "<motion.div style={{ 'opacity': isOn ? fade : undefined }} />", 'opacity'],
    [
      'a key that may be undefined under as',
      '<motion.div style={{ opacity: (isOn ? fade : undefined) as never }} />',
      'opacity',
    ],
    [
      'keys of a spread style attribute',
      '<motion.div {...(isOn ? { style: { opacity: fade } } : { style: { y } })} />',
      'opacity, y',
    ],
  ])('reports %s by name', (_name: string, element: string, keys: string) => {
    expect(reportsOf(panel(element))).toEqual([expect.stringContaining(`names ${keys} in its style`)])
  })

  it('says what to write instead', () => {
    expect(reportsOf(panel('<motion.div style={isOn ? base : undefined} />'))).toEqual([
      expect.stringContaining('Name every property on every render and give it its resting value'),
    ])
  })

  it('reports each varying attribute of one element at that attribute', () => {
    const messages: readonly Linter.LintMessage[] = messagesOf(
      panel('<motion.div\n    style={{ opacity: isOn ? fade : undefined }}\n    {...(isOn && { style: base })}\n  />'),
    )
    expect(messages.map((message: Linter.LintMessage): number => message.line)).toEqual([4, 5])
  })

  it.each([
    ['m from motion/react', "import { m } from 'motion/react'\n", '<m.div style={isOn ? base : undefined} />'],
    [
      'motion from framer-motion',
      "import { motion } from 'framer-motion'\n",
      '<motion.div style={isOn ? base : undefined} />',
    ],
    ['m from framer-motion', "import { m } from 'framer-motion'\n", '<m.span style={isOn ? base : undefined} />'],
    [
      'an alias of motion',
      "import { motion as anim } from 'motion/react'\n",
      '<anim.div style={isOn ? base : undefined} />',
    ],
    [
      'a quoted import name',
      "import { 'motion' as anim } from 'motion/react'\n",
      '<anim.div style={isOn ? base : undefined} />',
    ],
    [
      'a namespace of motion/react',
      "import * as Motion from 'motion/react'\n",
      '<Motion.motion.div style={isOn ? base : undefined} />',
    ],
    [
      'a namespace of framer-motion',
      "import * as Fm from 'framer-motion'\n",
      '<Fm.m.div style={isOn ? base : undefined} />',
    ],
    [
      'a namespace of motion/react-client',
      "import * as motion from 'motion/react-client'\n",
      '<motion.div style={isOn ? base : undefined} />',
    ],
    [
      'a namespace of motion/react-m',
      "import * as m from 'motion/react-m'\n",
      '<m.section style={isOn ? base : undefined} />',
    ],
    [
      'a named motion element',
      "import { div as MotionDiv } from 'motion/react-client'\n",
      '<MotionDiv style={isOn ? base : undefined} />',
    ],
    [
      'a component made by motion.create',
      `${MOTION_IMPORT}const Card = () => null\nconst MotionCard = motion.create(Card)\n`,
      '<MotionCard style={isOn ? base : undefined} />',
    ],
    [
      'an exported component made by motion.create',
      `${MOTION_IMPORT}const Card = () => null\nexport const MotionCard = motion.create(Card)\n`,
      '<MotionCard style={isOn ? base : undefined} />',
    ],
    [
      'a component made by the older motion call',
      `${MOTION_IMPORT}const Card = () => null\nconst MotionCard = motion(Card)\n`,
      '<MotionCard style={isOn ? base : undefined} />',
    ],
    [
      'a component made through a namespace',
      "import * as Motion from 'motion/react'\nconst Card = () => null\nconst MotionCard = Motion.motion.create(Card)\n",
      '<MotionCard style={isOn ? base : undefined} />',
    ],
  ])('judges an element reached through %s', (_name: string, imports: string, element: string) => {
    expect(reportsOf(panel(element, imports))).toHaveLength(1)
  })

  it('judges a component made after the component that renders it', () => {
    const code: string = `${panel('<MotionCard style={isOn ? base : undefined} />')}const Card = () => null\nconst MotionCard = motion.create(Card)\n`
    expect(reportsOf(code)).toHaveLength(1)
  })

  it('judges a JSX file written in JavaScript', () => {
    expect(reportsOf(panel('<motion.div style={isOn ? base : undefined} />'), 'panel.jsx')).toHaveLength(1)
  })

  it.each([
    ['keys that hold with conditional values', '<motion.div style={{ opacity: isOn ? fade : 1, y }} />'],
    ['a key whose value may be zero', '<motion.div style={{ opacity: isOn ? fade : 0 }} />'],
    ['a key whose value may be false', '<motion.div style={{ opacity: isOn ? fade : false }} />'],
    ['branches that name the same keys', '<motion.div style={isOn ? { opacity: fade } : { opacity: 1 }} />'],
    ['a style held in a variable', '<motion.div style={base} />'],
    ['a style returned by a call', '<motion.div style={styleOf(isOn)} />'],
    ['a style spread in from a variable', '<motion.div style={{ ...base, opacity: fade }} />'],
    ['a ternary between unreadable styles', '<motion.div style={isOn ? base : styleOf(fade)} />'],
    ['a ternary between a variable and an object', '<motion.div style={isOn ? base : { opacity: 1 }} />'],
    ['a style that is empty on every branch', '<motion.div style={isOn ? {} : undefined} />'],
    ['a spread of props', '<motion.div {...base} />'],
    ['a spread of props beside a constant style', '<motion.div {...base} style={{ opacity: fade }} />'],
    ['a spread that varies keys other than the style', '<motion.div {...(isOn ? { id: y } : {})} />'],
    ['a spread object without a style', '<motion.div {...{ ...base, id: y }} />'],
    ['a style given as a string', '<motion.div style="opacity: 1" />'],
    ['a constant style', '<motion.div style={{ opacity: fade }} />'],
    ['a computed key', '<motion.div style={{ [y]: isOn ? fade : undefined }} />'],
    ['a motion value used outside a style', '<motion.div animate={isOn ? { opacity: 1 } : {}} />'],
  ])('passes %s', (_name: string, element: string) => {
    expect(reportsOf(panel(element))).toEqual([])
  })

  it.each([
    ['a plain element', MOTION_IMPORT, '<div style={isOn ? base : undefined} />'],
    [
      'a member element of another library',
      "import { animated } from '@react-spring/web'\n",
      '<animated.div style={isOn ? base : undefined} />',
    ],
    [
      'motion from another package',
      "import { motion } from './motion'\n",
      '<motion.div style={isOn ? base : undefined} />',
    ],
    [
      'an import of motion that is not the factory',
      "import { animate as motion } from 'motion'\n",
      '<motion.div style={isOn ? base : undefined} />',
    ],
    [
      'a component another call made',
      `${MOTION_IMPORT}const Card = memo(() => null)\n`,
      '<Card style={isOn ? base : undefined} />',
    ],
    [
      'a component made inside a function',
      `${MOTION_IMPORT}const make = () => { const Card = motion.create(Box); return Card }\n`,
      '<Card style={isOn ? base : undefined} />',
    ],
  ])('passes over %s', (_name: string, imports: string, element: string) => {
    expect(reportsOf(panel(element, imports))).toEqual([])
  })

  it('caps the combinations it follows and passes an object past the cap', () => {
    const keys: string = Array.from(
      { length: 7 },
      (_unused: unknown, index: number): string => `k${String(index)}: isOn ? fade : undefined`,
    ).join(', ')
    expect(reportsOf(panel(`<motion.div style={{ ${keys} }} />`))).toEqual([])
  })

  it('holds every JSX file of a node project to the rule, with the plugin it names', () => {
    const blocks: readonly unknown[] = nodeConfig.filter((block: unknown): boolean => block === motionStyleBlock)
    expect(blocks).toHaveLength(1)
    expect(motionStyleBlock['files']).toEqual(['**/*.tsx', '**/*.jsx'])
    expect(motionStyleBlock['rules']).toEqual({ [RULE]: 'error' })
  })
})
