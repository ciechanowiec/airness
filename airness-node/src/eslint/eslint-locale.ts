// Collation and formatting that name the locale they follow.
//
// `localeCompare`, the Intl constructors and the `toLocale...` methods follow the locale their arguments name and
// otherwise the runtime's: the server's on a server render, each visitor's in a browser, each developer's on a
// laptop. The same list then sorts in a different order, and the same number or date reads differently,
// depending on where the code runs, which makes a server-rendered page disagree with its own hydration and a
// test pass on one machine and fail on another. So every one of them names its locale.
//
// The rule reads syntax, not types, and claims only what syntax decides:
// - `localeCompare` is reported without a second argument or with `undefined` in its place, so the common
//   `a.localeCompare(b, undefined, { numeric: true })` is reported too.
// - `Intl.Collator`, `DateTimeFormat`, `DisplayNames`, `DurationFormat`, `ListFormat`, `NumberFormat`,
//   `PluralRules` and `RelativeTimeFormat`, with or without `new`, and `toLocaleString`, `toLocaleDateString`,
//   `toLocaleTimeString`, `toLocaleUpperCase` and `toLocaleLowerCase` are reported without a first argument or
//   with `undefined` in its place. `Intl.Segmenter` splits text into graphemes the same way in every locale for
//   the uses an application has, so it is passed over.
// - A locale held in a variable, returned by a call or spread in cannot be read here and is passed over.
// - A formatter made only to read `resolvedOptions()` formats nothing, so the idiom that reads the runtime's
//   own locale, `new Intl.DateTimeFormat().resolvedOptions().locale`, is passed over.
import type { RestrictedSyntax } from './eslint-security.js'
import { INTL, memberNamed, READ_ONLY, union } from './eslint-time-zone.js'

const MESSAGE: string =
  "[implicit-locale] Pass an explicit locale, for example 'en' or the locale the text is written in. Without " +
  "it the runtime's locale decides how text is ordered and how a number or date is written, so a server " +
  "render, each visitor's browser and each machine running the tests can disagree. For an order only a " +
  'program reads, such as of paths or keys, compare with < instead.'

const COLLATE: string = `CallExpression${memberNamed('callee', "'localeCompare'")}`

const INTL_FORMATTER: string =
  `:matches(NewExpression, CallExpression)${INTL}` +
  memberNamed(
    'callee',
    '/^(?:Collator|DateTimeFormat|DisplayNames|DurationFormat|ListFormat|NumberFormat|PluralRules|RelativeTimeFormat)$/',
  ) +
  READ_ONLY

const LOCALE_METHOD: string = `CallExpression${memberNamed('callee', '/^toLocale(?:String|DateString|TimeString|UpperCase|LowerCase)$/')}`

// The argument at a position absent, or `undefined` in its place. A spread before it may supply it, so a call
// that spreads its first argument is passed over.
const absentAt = (position: number): string =>
  union([
    `:not([arguments.${String(position)}]):not([arguments.0.type='SpreadElement'])`,
    `[arguments.${String(position)}.type='Identifier'][arguments.${String(position)}.name='undefined']`,
  ])

/** Collation and formatting that leave the locale to the runtime. */
export const LOCALE_RESTRICTIONS: readonly RestrictedSyntax[] = [
  {
    selector: union([`${COLLATE}${absentAt(1)}`, `${INTL_FORMATTER}${absentAt(0)}`, `${LOCALE_METHOD}${absentAt(0)}`]),
    message: MESSAGE,
  },
]
