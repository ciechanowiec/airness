// What the sweep asks an application with input no reader would send, and what proves that the application failed on
// it or obeyed it. Each probe changes one value a visitor controls: a query parameter, a field of a form, or the
// part of a path a route reads. A value the application cannot use is the fault of the request, so an answer from 500
// up fails, and so does a value the application followed to another site, put into a page as markup, evaluated as a
// template or opened as a file. Each verdict reads one answer and nothing the machine decides, such as how long the
// answer took, so it is the same on every run.
//
// Everything here is pure; `sweep-hostile-input.ts` sends the requests.
import { NOT_FOUND_LOCATION_PREFIX } from '#src/browser/routes/not-found-routes'
import type { TemplateSample } from '#src/browser/scan/browser-discovery'
import { formTemplate } from '#src/browser/scan/refused-forms-policy'

/** One value a request sends, by the name the application reads it under. */
export interface InputValue {
  readonly name: string
  readonly value: string
}

/** A form a page posts, with the values it holds and those a reader would have to fill in. */
export interface FilledForm {
  readonly address: string
  readonly isMultipart: boolean
  /** Whether htmx posts it, which an application may answer apart from a browser. */
  readonly isHtmx: boolean
  readonly fields: readonly InputValue[]
}

/** What a page lets a visitor send. */
export interface PageInputs {
  /** The addresses with a query that the page links to, loads, or asks for through a form. */
  readonly addresses: readonly string[]
  readonly forms: readonly FilledForm[]
}

/** A kind of form, and a page that shows it. */
export interface FormPlace {
  readonly page: string
  readonly address: string
  readonly names: readonly string[]
}

/** What a crawl found to send input to, each kind once. */
export interface SweepInputs {
  readonly addresses: readonly string[]
  readonly forms: readonly FormPlace[]
}

export const NO_INPUTS: SweepInputs = { addresses: [], forms: [] }

/** What an application answered, or why no answer came. */
export type InputAnswer =
  | {
      readonly status: number
      readonly location: string | undefined
      readonly contentType: string
      readonly body: string
    }
  | { readonly problem: string }

/** One problem of one input, by the rule it fails. */
export interface InputProblem {
  readonly rule: string
  readonly message: string
}

type Answered = Exclude<InputAnswer, { readonly problem: string }>

/** The rule an application fails that obeyed a value, and what shows that it did. */
interface Obedience {
  readonly rule: string
  readonly isShownBy: (answer: Answered, address: string) => boolean
}

/** A value no reader would send. */
export interface HostileValue {
  readonly what: string
  /** The value to send in the place of the one the application's own page sends. */
  readonly of: (value: string) => string
  /** Absent for a value there is nothing to obey in. */
  readonly obeyed?: Obedience
}

const FAULT_RULE: string = 'input-fault'

/** The rule an input fails that something kept the sweep from asking. */
export const UNPROVEN_RULE: string = 'input-unproven'

const REDIRECT_RULE: string = 'input-redirect'
const MARKUP_RULE: string = 'input-markup'
const TEMPLATE_RULE: string = 'input-template'
const FILE_RULE: string = 'input-file'

const FIRST_SERVER_ERROR: number = 500
const TOO_MANY_REQUESTS: number = 429

// A name no resolver knows, reserved for that, so nothing can answer under it.
const ELSEWHERE: string = 'airness.invalid'

const ELEMENT: string = '<airness-probe>'
// The quotes before the element count too: inside an attribute whose quotes are escaped, a page may leave the element as
// it is, and a script that holds the value as JSON puts a backslash before the quote.
const UNESCAPED: RegExp = /'\\?"><airness-probe>/u

// Two primes, whose product no page shows unless it calculated it.
const FIRST_FACTOR: number = 7919
const SECOND_FACTOR: number = 7907
const PRODUCT: string = String(FIRST_FACTOR * SECOND_FACTOR)
const EXPRESSION: string = `${String(FIRST_FACTOR)}*${String(SECOND_FACTOR)}`
const EXPRESSIONS: string = `\${${EXPRESSION}}{{${EXPRESSION}}}#{${EXPRESSION}}<%=${EXPRESSION}%>`

const PASSWORD_FILE: string = 'etc/passwd'
const PASSWORD_ENTRY: RegExp = /\broot:[^:\n]{0,200}:0:0:/u
const CLIMB: string = '../'
// Deeper than an application lies, since climbing past the root stays there.
const CLIMBS: number = 16

const broken = (what: string, suffix: string): HostileValue => ({
  what,
  of: (value: string): string => `${value}${suffix}`,
})

// Read as a browser reads it, which takes a backslash for a slash.
const isLedElsewhere = ({ location }: Answered, address: string): boolean =>
  location !== undefined && URL.canParse(location, address) && new URL(location, address).hostname === ELSEWHERE

const elsewhere = (value: string): HostileValue => ({
  what: value,
  of: (): string => value,
  obeyed: { rule: REDIRECT_RULE, isShownBy: isLedElsewhere },
})

const file = (value: string): HostileValue => ({
  what: value,
  of: (): string => value,
  obeyed: { rule: FILE_RULE, isShownBy: ({ body }: Answered): boolean => PASSWORD_ENTRY.test(body) },
})

/** Every value an input is asked with. */
export const HOSTILE_VALUES: readonly HostileValue[] = [
  broken('a single quote', "'"),
  broken('a double quote', '"'),
  broken('a backslash', '\\'),
  broken('a percent sign', '%'),
  broken('a NUL character', '\0'),
  elsewhere(`https://${ELSEWHERE}/`),
  elsewhere(`//${ELSEWHERE}/`),
  elsewhere(`/\\${ELSEWHERE}/`),
  {
    what: ELEMENT,
    of: (value: string): string => `${value}'">${ELEMENT}`,
    obeyed: {
      rule: MARKUP_RULE,
      isShownBy: ({ contentType, body }: Answered): boolean => contentType.includes('html') && UNESCAPED.test(body),
    },
  },
  {
    what: EXPRESSIONS,
    of: (value: string): string => `${value}${EXPRESSIONS}`,
    obeyed: { rule: TEMPLATE_RULE, isShownBy: ({ body }: Answered): boolean => body.includes(PRODUCT) },
  },
  file(`/${PASSWORD_FILE}`),
  file(`${CLIMB.repeat(CLIMBS)}${PASSWORD_FILE}`),
  file(`file:///${PASSWORD_FILE}`),
]

const REPAIRS: Readonly<Record<string, string>> = {
  [FAULT_RULE]: 'the request is at fault, so refuse the value with a client error or treat it as any other text',
  [UNPROVEN_RULE]:
    'a limit on requests answered in place of the application; read the limit from a variable, and give it a value the ' +
    'sweep stays under where the application is served for it',
  [REDIRECT_RULE]: 'the visitor was sent to another site; redirect only to an address of this application',
  [MARKUP_RULE]: 'the value reached the page as markup, so it could carry a script; escape it where the page shows it',
  [TEMPLATE_RULE]:
    'the value was evaluated as a template expression; hand it to the template as data, never as a part of its source',
  [FILE_RULE]: 'the answer held a file of the machine; look the value up among the files the application offers',
}

/** One value sent, and what it was answered. */
export interface AskedValue {
  readonly hostile: HostileValue
  readonly answer: InputAnswer
}

/** What one value failed, and how the application answered it. */
interface Failure {
  readonly rule: string
  readonly what: string
  readonly answered: string
}

const failureOf = ({ hostile, answer }: AskedValue, address: string): readonly Failure[] => {
  const { what }: HostileValue = hostile
  if ('problem' in answer) {
    return [{ rule: FAULT_RULE, what, answered: `got no answer (${answer.problem})` }]
  }
  const answered: string = `is answered ${String(answer.status)}`
  if (answer.status >= FIRST_SERVER_ERROR) {
    return [{ rule: FAULT_RULE, what, answered }]
  }
  if (answer.status === TOO_MANY_REQUESTS) {
    return [{ rule: UNPROVEN_RULE, what, answered }]
  }
  return hostile.obeyed?.isShownBy(answer, address) === true ? [{ rule: hostile.obeyed.rule, what, answered }] : []
}

/**
 * What the answers to every hostile value of one input prove, with one problem for each rule it fails.
 * @param input what the input is, as a finding names it, such as `the parameter "sort"`.
 * @param address the address the values were sent to.
 * @param asked each value and its answer.
 * @returns the problems.
 */
export const inputProblems = (
  input: string,
  address: string,
  asked: readonly AskedValue[],
): readonly InputProblem[] => {
  const failures: readonly Failure[] = asked.flatMap((each: AskedValue): readonly Failure[] => failureOf(each, address))
  const rules: readonly string[] = [...new Set<string>(failures.map((failure: Failure): string => failure.rule))]
  return rules.map((rule: string): InputProblem => {
    const values: readonly string[] = failures
      .filter((failure: Failure): boolean => failure.rule === rule)
      .map((failure: Failure): string => `${failure.what} ${failure.answered}`)
    return { rule, message: `${input} with ${values.join(', with ')}: ${REPAIRS[rule] ?? ''}` }
  })
}

const inOrder = (one: string, other: string): number => (one < other ? -1 : Number(one > other))

// How the field begins that names the function of a Next.js application a form calls, wherever a page shows the form.
const FUNCTION_FIELD: string = '$ACTION_ID_'

/** What names the kind of a path, such as the route it belongs to. */
export type PathKind = (path: string) => string

const kindOf = (address: string, names: readonly string[], pathKind: PathKind): string => {
  const path: string = names.some((name: string): boolean => name.startsWith(FUNCTION_FIELD))
    ? ''
    : pathKind(new URL(address).pathname)
  return `${path}?${names.toSorted(inOrder).join('&')}`
}

const addressKind = (address: string, pathKind: PathKind): string =>
  kindOf(address, [...new URL(address).searchParams.keys()], pathKind)

/**
 * The inputs with each kind of address and form once, where it was first shown.
 * @param inputs the inputs.
 * @param inputs.addresses the addresses with a query.
 * @param inputs.forms the forms and where each is shown.
 * @param pathKind what names the kind of a path.
 * @returns the first of each kind.
 */
export const distinctInputs = ({ addresses, forms }: SweepInputs, pathKind: PathKind): SweepInputs => {
  const addressKinds: readonly string[] = addresses.map((address: string): string => addressKind(address, pathKind))
  const formKinds: readonly string[] = forms.map((form: FormPlace): string =>
    kindOf(form.address, form.names, pathKind),
  )
  return {
    addresses: addresses.filter(
      (_address: string, index: number): boolean => addressKinds.indexOf(addressKinds[index] ?? '') === index,
    ),
    forms: forms.filter(
      (_form: FormPlace, index: number): boolean => formKinds.indexOf(formKinds[index] ?? '') === index,
    ),
  }
}

/**
 * Where a form is shown.
 * @param page the page's address.
 * @param form the form.
 * @returns the form's place.
 */
const placeOf = (page: string, form: FilledForm): FormPlace => ({
  page,
  address: form.address,
  names: form.fields.map((field: InputValue): string => field.name),
})

/**
 * The form of a page that a crawl found there before.
 * @param place the form the crawl found.
 * @param shown the forms the page shows now.
 * @returns the form, or undefined where the page shows it no more.
 */
export const formAt = (place: FormPlace, shown: readonly FilledForm[]): FilledForm | undefined =>
  shown.find(
    (form: FilledForm): boolean =>
      kindOf(form.address, placeOf(place.page, form).names, formTemplate) ===
      kindOf(place.address, place.names, formTemplate),
  )

/**
 * What a crawl found once one more page added its own.
 * @param soFar what the pages before this one let a visitor send.
 * @param page the page's address.
 * @param inputs what this page lets a visitor send.
 * @param isAsked whether the sweep asks an address, by its URL.
 * @returns both together, each kind once.
 */
export const withPageInputs = (
  soFar: SweepInputs,
  page: string,
  inputs: PageInputs,
  isAsked: (address: URL) => boolean,
): SweepInputs =>
  distinctInputs(
    {
      addresses: [
        ...soFar.addresses,
        ...inputs.addresses.filter((address: string): boolean => isAsked(new URL(address))),
      ],
      forms: [
        ...soFar.forms,
        ...inputs.forms
          .filter((form: FilledForm): boolean => form.fields.length > 0 && isAsked(new URL(form.address)))
          .map((form: FilledForm): FormPlace => placeOf(page, form)),
      ],
    },
    formTemplate,
  )

/** One input of an address: what it is, and the address with another value in its place. */
export interface AddressInput {
  readonly input: string
  readonly addressWith: (hostile: HostileValue) => string
}

// Every parameter of an address, a repeated one once for each time it stands there.
const parametersOf = (address: string): readonly AddressInput[] => {
  const entries: readonly (readonly [string, string])[] = [...new URL(address).searchParams]
  return entries.map(
    ([name]: readonly [string, string], position: number): AddressInput => ({
      input: `the parameter "${name}"`,
      addressWith: (hostile: HostileValue): string => {
        const { origin, pathname }: URL = new URL(address)
        const query: URLSearchParams = new URLSearchParams(
          entries.map(([key, value]: readonly [string, string], index: number): [string, string] => [
            key,
            index === position ? hostile.of(value) : value,
          ]),
        )
        return `${origin}${pathname}?${query.toString()}`
      },
    }),
  )
}

// Every part of a path that its route reads, told by where the path and the template of the route differ.
const segmentsOf = (address: string, template: string): readonly AddressInput[] => {
  const segments: readonly string[] = new URL(address).pathname.split('/')
  const declared: readonly string[] = template.split('/')
  return segments.flatMap((segment: string, position: number): readonly AddressInput[] =>
    segment === '' || segment === declared[position]
      ? []
      : [
          {
            input: `the part ${String(position)} of the path`,
            addressWith: (hostile: HostileValue): string => {
              const value: string = encodeURIComponent(hostile.of(segment))
              return `${new URL(address).origin}${segments.with(position, value).join('/')}`
            },
          },
        ],
  )
}

/** An address and what a visitor can change in it. */
export interface InputAddress {
  readonly address: string
  readonly inputs: readonly AddressInput[]
}

/**
 * Every address to ask, with its parameters or the parts of its path its route reads.
 * @param origin the origin of the application.
 * @param addresses the addresses with a query.
 * @param samples the pages the sweep samples, one for each route, a missing page among them, whose path no route reads.
 * @returns the addresses.
 */
export const inputAddresses = (
  origin: string,
  addresses: readonly string[],
  samples: readonly Pick<TemplateSample, 'route' | 'template'>[],
): readonly InputAddress[] => [
  ...addresses.map((address: string): InputAddress => ({ address, inputs: parametersOf(address) })),
  ...samples
    .filter(({ route }): boolean => !route.startsWith(NOT_FOUND_LOCATION_PREFIX))
    .map(({ route, template }): InputAddress => {
      const address: string = `${origin}${route}`
      return { address, inputs: segmentsOf(address, template) }
    }),
]

// How the fields begin that Next.js writes into a form to name the function it calls, which no code of a project reads.
const FRAMEWORK_FIELD: string = '$ACTION_'

/**
 * The fields of a form the application itself reads.
 * @param names the names of the form's fields.
 * @returns the name of each such field, once.
 */
export const fieldsOf = (names: readonly string[]): readonly string[] => [
  ...new Set<string>(names.filter((name: string): boolean => !name.startsWith(FRAMEWORK_FIELD))),
]

/**
 * The values of a form with one of them changed.
 * @param form the form.
 * @param name the field to change.
 * @param hostile the value to put there.
 * @returns the values to send.
 */
export const fieldsWith = (form: FilledForm, name: string, hostile: HostileValue): readonly InputValue[] =>
  form.fields.map(
    (field: InputValue): InputValue => (field.name === name ? { name, value: hostile.of(field.value) } : field),
  )
