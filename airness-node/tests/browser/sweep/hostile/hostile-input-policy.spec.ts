import { describe, expect, it } from 'vitest'
import {
  type AddressInput,
  distinctInputs,
  type FilledForm,
  type FormPlace,
  fieldsOf,
  fieldsWith,
  formAt,
  HOSTILE_VALUES,
  type HostileValue,
  type InputAnswer,
  type InputProblem,
  inputAddresses,
  inputProblems,
  NO_INPUTS,
  type SweepInputs,
  withPageInputs,
} from '@/browser/sweep/hostile/hostile-input-policy'

const ORIGIN: string = 'http://127.0.0.1:3000'
const ADDRESS: string = `${ORIGIN}/search`

const answered = (answer: Partial<Exclude<InputAnswer, { readonly problem: string }>>): InputAnswer => ({
  status: 200,
  location: undefined,
  contentType: 'text/html; charset=utf-8',
  body: '',
  ...answer,
})

// The rules an input fails when every hostile value of it is answered alike.
const rulesOf = (answer: InputAnswer): readonly string[] =>
  inputProblems(
    'the parameter "q"',
    ADDRESS,
    HOSTILE_VALUES.map((hostile: HostileValue) => ({ hostile, answer })),
  ).map((problem: InputProblem): string => problem.rule)

const hostileOf = (what: string): HostileValue => {
  const hostile: HostileValue | undefined = HOSTILE_VALUES.find((each: HostileValue): boolean => each.what === what)
  if (hostile === undefined) {
    throw new Error(`No hostile value is ${what}`)
  }
  return hostile
}

const form = (names: readonly string[], address: string = `${ORIGIN}/language`): FilledForm => ({
  address,
  isMultipart: false,
  isHtmx: false,
  fields: names.map((name: string) => ({ name, value: 'known' })),
})

describe('what an answer proves', () => {
  it.each([500, 502, 503, 599])('is a failure of the application at %i, whatever it says', (status: number) => {
    expect(rulesOf(answered({ status }))).toEqual(['input-fault'])
  })

  it.each([200, 302, 400, 403, 404, 422, 499])('is a value that was handled at %i', (status: number) => {
    expect(rulesOf(answered({ status }))).toEqual([])
  })

  it('is a failure where no answer came', () => {
    expect(rulesOf({ problem: 'socket hang up' })).toEqual(['input-fault'])
  })

  it('is nothing where a limit on requests answered', () => {
    expect(rulesOf(answered({ status: 429 }))).toEqual(['input-unproven'])
  })

  it.each([
    'https://airness.invalid/',
    '//airness.invalid/',
    '/\\airness.invalid/',
    '\\\\airness.invalid/',
    'https:airness.invalid',
  ])('is a redirect to another site at %s', (location: string) => {
    expect(rulesOf(answered({ status: 302, location }))).toEqual(['input-redirect'])
  })

  it.each(['/', '/airness.invalid/', '/sign-in?next=https%3A%2F%2Fairness.invalid%2F', 'https://['])(
    'is no redirect to another site at %s',
    (location: string) => {
      expect(rulesOf(answered({ status: 302, location }))).toEqual([])
    },
  )

  it('is markup in an HTML page alone', () => {
    const body: string = `<p>known'"><airness-probe></p>`
    expect(rulesOf(answered({ body }))).toEqual(['input-markup'])
    expect(rulesOf(answered({ status: 404, body }))).toEqual(['input-markup'])
    expect(rulesOf(answered({ body, contentType: 'application/json' }))).toEqual([])
    expect(rulesOf(answered({ body: '<p>&lt;airness-probe&gt; \\u003cairness-probe></p>' }))).toEqual([])
  })

  it('is markup in a script that holds the value as JSON', () => {
    const found: string = JSON.stringify({ q: `known'"><airness-probe>` })
    const body: string = `<script>const found = ${found}</script>`
    expect(rulesOf(answered({ body }))).toEqual(['input-markup'])
  })

  it.each([`<input value="known'&quot;><airness-probe>">`, `<input value='known&#39;"><airness-probe>'>`])(
    'is no markup inside an attribute whose quotes are escaped, as in %s',
    (body: string) => {
      expect(rulesOf(answered({ body }))).toEqual([])
    },
  )

  it('is an evaluated template where the page shows the product, and not where it shows the expression', () => {
    expect(rulesOf(answered({ body: 'Hello 62615533' }))).toEqual(['input-template'])
    expect(rulesOf(answered({ body: `Hello \${7919*7907}` }))).toEqual([])
  })

  it.each(['root:x:0:0:root:/root:/bin/sh', '{"file":"root:*:0:0:System"}'])(
    'is a file of the machine in %s',
    (body: string) => {
      expect(rulesOf(answered({ body, contentType: 'text/plain' }))).toEqual(['input-file'])
    },
  )
})

describe('a problem', () => {
  it('names every value that failed the rule once, with what it was answered', () => {
    const problems: readonly InputProblem[] = inputProblems('the parameter "q"', ADDRESS, [
      { hostile: hostileOf('a single quote'), answer: answered({ status: 500 }) },
      { hostile: hostileOf('a backslash'), answer: answered({ status: 400 }) },
      { hostile: hostileOf('a NUL character'), answer: { problem: 'socket hang up' } },
    ])
    expect(problems).toHaveLength(1)
    expect(problems[0]?.message).toContain(
      'the parameter "q" with a single quote is answered 500, with a NUL character got no answer (socket hang up): ',
    )
  })
})

const parametersOf = (address: string): readonly AddressInput[] =>
  inputAddresses(ORIGIN, [address], []).flatMap(({ inputs }) => inputs)

const segmentsOf = (route: string, template: string): readonly AddressInput[] =>
  inputAddresses(ORIGIN, [], [{ route, template }]).flatMap(({ inputs }) => inputs)

const addressesOf = (inputs: readonly AddressInput[], what: string): readonly string[] =>
  inputs.map((input: AddressInput): string => input.addressWith(hostileOf(what)))

describe('the inputs of an address', () => {
  it('are its parameters, each changed alone', () => {
    const inputs: readonly AddressInput[] = parametersOf(`${ADDRESS}?q=pear&page=2`)
    expect(inputs.map((input: AddressInput): string => input.input)).toEqual([
      'the parameter "q"',
      'the parameter "page"',
    ])
    expect(addressesOf(inputs, 'a NUL character')).toEqual([
      `${ADDRESS}?q=pear%00&page=2`,
      `${ADDRESS}?q=pear&page=2%00`,
    ])
  })

  it('hold a repeated parameter once for each time it stands there', () => {
    expect(addressesOf(parametersOf(`${ADDRESS}?tag=a&tag=b`), 'a single quote')).toEqual([
      `${ADDRESS}?tag=a%27&tag=b`,
      `${ADDRESS}?tag=a&tag=b%27`,
    ])
  })

  it.each(['/posts/[slug]', '/posts/{slug}'])('are the parts of the path that %s reads', (template: string) => {
    expect(addressesOf(segmentsOf('/posts/first', template), 'a percent sign')).toEqual([`${ORIGIN}/posts/first%25`])
  })

  it('are every part a route reads whole', () => {
    expect(segmentsOf('/docs/guide/start', '/docs/[...path]')).toHaveLength(2)
  })

  it('are none in a path that names its template', () => {
    expect(segmentsOf('/about', '/about')).toEqual([])
    expect(segmentsOf('/', '/')).toEqual([])
  })

  it('are none in a missing page, whose address no route reads', () => {
    expect(
      segmentsOf('not-found:/posts/__airness_missing_page__', 'not-found:/posts/__airness_missing_page__'),
    ).toEqual([])
  })

  it('stay in the part of the path they are put in', () => {
    const [climbed = ''] = addressesOf(segmentsOf('/posts/first', '/posts/[slug]'), '/etc/passwd')
    expect(climbed).toBe(`${ORIGIN}/posts/%2Fetc%2Fpasswd`)
  })
})

describe('the inputs of a form', () => {
  it('are its fields once, without what Next.js reads itself', () => {
    expect(fieldsOf(['$ACTION_ID_4f', 'tag', 'tag', 'back'])).toEqual(['tag', 'back'])
  })

  it('are changed one at a time', () => {
    expect(fieldsWith(form(['_csrf', 'back']), 'back', hostileOf('a double quote'))).toEqual([
      { name: '_csrf', value: 'known' },
      { name: 'back', value: 'known"' },
    ])
  })
})

const placeOf = (page: string, names: readonly string[], address: string = `${ORIGIN}${page}`): FormPlace => ({
  page: `${ORIGIN}${page}`,
  address,
  names,
})

// The route each page of a site belongs to, as its route inventory names it.
const routeOf = (path: string): string => (path.startsWith('/posts/') ? '/posts/[slug]' : path)

describe('the inputs of a site', () => {
  it('are asked once for each route that shows them, however many pages it has', () => {
    const found: SweepInputs = distinctInputs(
      {
        addresses: ['/posts/first', '/posts/second', '/about'].map((path: string): string => `${ORIGIN}${path}?page=2`),
        forms: ['/posts/first', '/posts/second', '/about'].map((page: string) => placeOf(page, ['email'])),
      },
      routeOf,
    )
    expect(found.addresses).toEqual([`${ORIGIN}/posts/first?page=2`, `${ORIGIN}/about?page=2`])
    expect(found.forms).toEqual([placeOf('/posts/first', ['email']), placeOf('/about', ['email'])])
  })

  it('hold a form that names its function once, on whatever route it is shown', () => {
    const forms: readonly FormPlace[] = [
      placeOf('/about', ['$ACTION_ID_4f', 'email']),
      placeOf('/', ['$ACTION_ID_4f', 'email']),
      placeOf('/', ['$ACTION_ID_5a', 'email']),
    ]
    expect(distinctInputs({ addresses: [], forms }, routeOf).forms).toEqual([forms[0], forms[2]])
  })
})

describe('a form found again', () => {
  it('is the one sent to the same address with the same fields', () => {
    const shown: readonly FilledForm[] = [form(['name']), form(['name', 'role']), form(['name'], `${ORIGIN}/other`)]
    expect(formAt(placeOf('/', ['role', 'name'], `${ORIGIN}/language`), shown)).toBe(shown[1])
    expect(formAt(placeOf('/', ['email'], `${ORIGIN}/language`), shown)).toBeUndefined()
  })
})

const isAsked = (address: URL): boolean => !address.pathname.startsWith('/admin')

describe('what a crawl found to ask', () => {
  it('holds each kind of address and form once, where it was first shown', () => {
    const first: SweepInputs = withPageInputs(
      NO_INPUTS,
      `${ORIGIN}/`,
      { addresses: [`${ORIGIN}/posts?page=2`, `${ORIGIN}/posts?page=3`], forms: [form(['back']), form(['back'])] },
      isAsked,
    )
    const second: SweepInputs = withPageInputs(
      first,
      `${ORIGIN}/posts`,
      { addresses: [`${ORIGIN}/posts?page=1`, `${ORIGIN}/posts?tag=a`], forms: [form(['back'])] },
      isAsked,
    )
    expect(second.addresses).toEqual([`${ORIGIN}/posts?page=2`, `${ORIGIN}/posts?tag=a`])
    expect(second.forms).toEqual([placeOf('/', ['back'], `${ORIGIN}/language`)])
  })

  it('tells no two addresses apart by their values, their identifiers or the order of their parameters', () => {
    const addresses: readonly string[] = [
      `${ORIGIN}/orders/12?sort=name&page=1`,
      `${ORIGIN}/orders/9?page=7&sort=price`,
      `${ORIGIN}/orders/9?page=7`,
    ]
    const found: SweepInputs = withPageInputs(NO_INPUTS, `${ORIGIN}/`, { addresses, forms: [] }, isAsked)
    expect(found.addresses).toEqual([addresses[0], addresses[2]])
  })

  it('leaves out what the sweep does not visit, and a form that sends nothing', () => {
    const found: SweepInputs = withPageInputs(
      NO_INPUTS,
      `${ORIGIN}/`,
      { addresses: [`${ORIGIN}/admin?tab=1`], forms: [form(['name'], `${ORIGIN}/admin/users`), form([])] },
      isAsked,
    )
    expect(found).toEqual(NO_INPUTS)
  })
})
