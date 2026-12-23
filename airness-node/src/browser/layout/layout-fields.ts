// A field that collects a reader's email address, phone number or password and does not say so (rule
// `autofill-missing`), as WCAG 1.3.5 Identify Input Purpose asks.
//
// `autocomplete` is what lets a browser or a password manager fill the field, and a reader who struggles to type or
// to remember is served by nothing else. An email or phone field states any value but `on`, which names no data:
// `email`, `tel` or `username` where it asks for the reader's own, or `off` where it asks for somebody else's, which
// the page must decide rather than leave to a guess. A form that sets `off` decides it for its fields. A password
// field says `current-password` or `new-password`, since a password manager fills the one and proposes the other, or
// `one-time-code`. One that says `off` is left to the rule `paste-blocked`, which fails it already.
//
// A field is known by its type, or, for a plain text field, by the last word of its name or id, such as
// `contactEmail`, `billing_phone` or `user[email]`. A field that is disabled, read-only or not rendered asks for
// nothing and is not judged.
import type { CandidateFinding } from '#src/browser/scan/browser-exemptions'
import type { FieldFacts } from './layout-facts.js'
import type { LayoutNode, LayoutSnapshot } from './layout-snapshot.js'
import { isRendered } from './media-rules.js'

/** The rule a field that does not say what it collects is reported under. */
export const AUTOFILL_RULE: string = 'autofill-missing'

/** An element, as far as a field is read. */
export interface FieldElement {
  readonly tagName: string
  readonly getAttribute: (name: string) => string | null
  readonly closest: (selectors: string) => FieldElement | null
}

/**
 * What an input says it collects. Handed to the page with the rest of the layout tools, by its source, so it reads
 * nothing outside its own parameter.
 * @param element the element.
 * @returns the facts, or undefined for an element that is no input a reader can fill.
 */
export const fieldOf = (element: FieldElement): FieldFacts | undefined => {
  const read = (from: FieldElement | null, name: string): string => (from?.getAttribute(name) ?? '').trim()
  const isFillable: boolean =
    element.tagName.toLowerCase() === 'input' &&
    element.getAttribute('readonly') === null &&
    element.closest(':disabled, [aria-disabled="true"]') === null
  const own: string = read(element, 'autocomplete').toLowerCase()
  const inherited: string = read(element.closest('form'), 'autocomplete').toLowerCase() === 'off' ? 'off' : ''
  return isFillable
    ? {
        type: read(element, 'type').toLowerCase() || 'text',
        name: read(element, 'name'),
        id: read(element, 'id'),
        autocomplete: own || inherited,
      }
    : undefined
}

/** What a judged field collects. */
type Purpose = 'email' | 'password' | 'tel'

const TYPED_PURPOSES: Readonly<Record<string, Purpose>> = { email: 'email', password: 'password', tel: 'tel' }

const EMAIL_NAME: RegExp = /(?:^|-)e-?mail(?:-?address)?$/u
const PHONE_NAME: RegExp = /(?:^|-)(?:(?:tele)?phone|mobile|tel)(?:-?(?:number|no))?$/u

// A name in one spelling: the last part of a path such as `user[email]` or `user.email`, with its words joined by
// hyphens, however the project joins them.
const spelled = (name: string): string =>
  (name.split(/[.[\]]+/u).findLast((part: string): boolean => part.length > 0) ?? '')
    .replaceAll(/(?<=[a-z\d])(?=[A-Z])/gu, '-')
    .replaceAll('_', '-')
    .toLowerCase()

const namedPurpose = (field: FieldFacts): Purpose | undefined => {
  const names: readonly string[] = [spelled(field.name), spelled(field.id)]
  if (names.some((name: string): boolean => EMAIL_NAME.test(name))) {
    return 'email'
  }
  return names.some((name: string): boolean => PHONE_NAME.test(name)) ? 'tel' : undefined
}

const purposeOf = (field: FieldFacts): Purpose | undefined =>
  field.type === 'text' ? namedPurpose(field) : TYPED_PURPOSES[field.type]

const PASSWORD_PURPOSES: ReadonlySet<string> = new Set<string>([
  'current-password',
  'new-password',
  'one-time-code',
  'off',
])

const isDeclared = (purpose: Purpose, autocomplete: string): boolean =>
  purpose === 'password'
    ? autocomplete.split(/\s+/u).some((token: string): boolean => PASSWORD_PURPOSES.has(token))
    : autocomplete !== '' && autocomplete !== 'on'

const ADVICE: Readonly<Record<Purpose, string>> = {
  email: 'an email address; state autocomplete="email", or "off" where it is not the reader\'s own',
  password: 'a password; state autocomplete="current-password" or "new-password"',
  tel: 'a phone number; state autocomplete="tel", or "off" where it is not the reader\'s own',
}

/**
 * Every rendered field that collects an email address, a phone number or a password without saying so.
 * @param snapshot the measured page.
 * @returns one candidate per field, naming what it collects and what to state.
 */
export const findUndeclaredFields = (snapshot: LayoutSnapshot): readonly CandidateFinding[] =>
  snapshot.nodes.flatMap((node: LayoutNode): readonly CandidateFinding[] => {
    const purpose: Purpose | undefined = node.field === undefined ? undefined : purposeOf(node.field)
    return purpose === undefined || isDeclared(purpose, node.field?.autocomplete ?? '') || !isRendered(snapshot, node)
      ? []
      : [
          {
            rule: AUTOFILL_RULE,
            subjects: [node],
            message: `a field no browser can fill collects ${ADVICE[purpose]}: ${node.label}`,
          },
        ]
  })
