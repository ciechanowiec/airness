// The rule on colours a stylesheet spells out although the project has a token for them.
//
// A project that names its colours changes one by editing one line, and every place that spells the value out instead is
// left behind: a new brand colour that misses a button, a dark theme that misses a border. The project is judged by its
// own tokens and by nothing else, so a colour no token holds passes, and a project without tokens is not judged. Greys,
// black and white pass too: a project holds the same grey under several names, and which one a place means only its
// author knows. A literal stands where a token cannot: as the fallback of `var()`, inside an address, and as the
// argument of a Sass function, which computes before the browser reads a custom property.
import { parse } from 'postcss-scss'

/** One stylesheet of the project. */
export interface Stylesheet {
  readonly file: string
  readonly text: string
}

/** One colour spelt out that a token of the project holds. */
export interface SpeltColour {
  readonly file: string
  /** 1-based line. */
  readonly line: number
  /** The colour, as written. */
  readonly colour: string
  /** The token that holds it, as a declaration reads it. */
  readonly holder: string
}

interface Declaration {
  readonly file: string
  readonly line: number
  readonly property: string
  readonly value: string
}

/** A declaration node of a parsed stylesheet, as far as this rule reads one. */
interface DeclarationNode {
  readonly prop: string
  readonly value: string
  readonly source?: { readonly start?: { readonly line: number } | undefined } | undefined
}

// A colour in hexadecimal, or a call that names no other call, which is one where its name is a colour space.
const COLOUR: RegExp = /#[\da-f]{3,8}(?![\w-])|(?<![\w.-])[a-z]+\([^()]*\)/giu

const NAMED_VALUE: RegExp = /^(?:--|\$)[\w-]+$/u

// The CSS functions a colour may stand in where `var()` may stand as well. Any other name is a Sass function, an
// address, or `var()` itself.
const CSS_FUNCTIONS: ReadonlySet<string> = new Set<string>([
  '',
  'linear-gradient',
  'radial-gradient',
  'conic-gradient',
  'repeating-linear-gradient',
  'repeating-radial-gradient',
  'repeating-conic-gradient',
  'color-mix',
  'light-dark',
  'drop-shadow',
  'image-set',
])

const HEX_BASE: number = 16
const BYTE_DIGITS: number = 2
const SHORT_HEX: number = 4
const LONG_HEX: number = 8
const CHANNELS: number = 3

const isZero = (part: string | undefined): boolean => part !== undefined && Number(part.replace('%', '')) === 0

// Whether a colour has no hue, by the function that spells it and what it is given.
const GREY_TESTS: ReadonlyMap<string, (parts: readonly string[]) => boolean> = new Map<
  string,
  (parts: readonly string[]) => boolean
>([
  ['rgb', ([red, green, blue]: readonly string[]): boolean => red === green && green === blue],
  ['hsl', ([, saturation]: readonly string[]): boolean => isZero(saturation)],
  ['hwb', (): boolean => false],
  ['lab', ([, first, second]: readonly string[]): boolean => isZero(first) && isZero(second)],
  ['oklab', ([, first, second]: readonly string[]): boolean => isZero(first) && isZero(second)],
  ['lch', ([, chroma]: readonly string[]): boolean => isZero(chroma)],
  ['oklch', ([, chroma]: readonly string[]): boolean => isZero(chroma)],
])

/** A colour as one spelling stands for all of them. */
interface Spelling {
  readonly text: string
  readonly isGrey: boolean
}

const hexSpelling = (digits: string): Spelling => {
  const long: string = (digits.length > SHORT_HEX ? digits : digits.replaceAll(/./gu, '$&$&')).padEnd(LONG_HEX, 'f')
  const [red, green, blue] = long.match(/../gu) ?? []
  return { text: `#${long}`, isGrey: red === green && green === blue }
}

const byteOf = (channel: string): string => Number(channel).toString(HEX_BASE).padStart(BYTE_DIGITS, '0')

const functionSpelling = (name: string, parts: readonly string[]): Spelling | undefined => {
  const isGrey: ((given: readonly string[]) => boolean) | undefined = GREY_TESTS.get(name)
  if (isGrey === undefined) {
    return undefined
  }
  const isBytes: boolean = parts.length === CHANNELS && parts.every((part: string): boolean => /^\d+$/u.test(part))
  return name === 'rgb' && isBytes
    ? hexSpelling(parts.map((part: string): string => byteOf(part)).join(''))
    : { text: `${name} ${parts.join(' ')}`, isGrey: isGrey(parts) }
}

// One spelling for each colour: hexadecimal with its alpha, or the function and what it is given, in lower case.
const spellingOf = (colour: string): Spelling | undefined => {
  const lower: string = colour.toLowerCase()
  const [name = '', ...parts] = lower.split(/[\s,/()]+/u).filter((part: string): boolean => part !== '')
  return lower.startsWith('#')
    ? hexSpelling(lower.slice(1))
    : functionSpelling(name.replace(/^(rgb|hsl)a$/u, '$1'), parts)
}

// The functions around one place of a value, outermost first.
const callsAround = (before: string): readonly string[] =>
  (before.match(/(?<![\w.-])[\w.-]*\(|\)/gu) ?? []).reduce(
    (open: readonly string[], mark: string): readonly string[] =>
      mark === ')' ? open.slice(0, -1) : [...open, mark.slice(0, -1).toLowerCase()],
    [],
  )

const declarationsOf = ({ file, text }: Stylesheet): readonly Declaration[] => {
  const declarations: Declaration[] = []
  parse(text).walkDecls((node: DeclarationNode): void => {
    // eslint-disable-next-line functional/immutable-data -- PostCSS hands its declarations over one at a time
    declarations.push({ file, line: node.source?.start?.line ?? 1, property: node.prop, value: node.value })
  })
  return declarations
}

const isToken = ({ property }: Declaration): boolean => NAMED_VALUE.test(property)

// Every token whose whole value is one colour, by the spelling of that colour; the first to hold it names it.
const tokensOf = (declarations: readonly Declaration[]): ReadonlyMap<string, string> =>
  new Map<string, string>(
    declarations
      .filter((declaration: Declaration): boolean => isToken(declaration))
      .toReversed()
      .flatMap(({ property, value }: Declaration): readonly (readonly [string, string])[] => {
        const whole: string = value.replace('!default', '').trim()
        const spelling: Spelling | undefined = whole.match(COLOUR)?.[0] === whole ? spellingOf(whole) : undefined
        return spelling === undefined || spelling.isGrey
          ? []
          : [[spelling.text, property.startsWith('$') ? property : `var(${property})`]]
      }),
  )

const speltIn = ({ file, line, value }: Declaration, tokens: ReadonlyMap<string, string>): readonly SpeltColour[] =>
  Array.from(value.matchAll(COLOUR)).flatMap((match: RegExpExecArray): readonly SpeltColour[] => {
    const holder: string | undefined = tokens.get(spellingOf(match[0])?.text ?? '')
    const isReplaceable: boolean = callsAround(value.slice(0, match.index)).every((name: string): boolean =>
      CSS_FUNCTIONS.has(name),
    )
    return holder === undefined || !isReplaceable ? [] : [{ file, line, colour: match[0], holder }]
  })

/**
 * Find every colour the stylesheets of a project spell out although one of its tokens holds it.
 * @param stylesheets the stylesheets, each of which parses.
 * @returns the colours, in the order they are written.
 */
export const findSpeltColours = (stylesheets: readonly Stylesheet[]): readonly SpeltColour[] => {
  const declarations: readonly Declaration[] = stylesheets.flatMap((stylesheet: Stylesheet): readonly Declaration[] =>
    declarationsOf(stylesheet),
  )
  const tokens: ReadonlyMap<string, string> = tokensOf(declarations)
  return declarations
    .filter((declaration: Declaration): boolean => !isToken(declaration))
    .flatMap((declaration: Declaration): readonly SpeltColour[] => speltIn(declaration, tokens))
}
