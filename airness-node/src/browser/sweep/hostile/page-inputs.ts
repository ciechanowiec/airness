// What a page lets a visitor send: the addresses with a query it links to, loads through htmx or asks for through a
// form, and the forms a browser or htmx posts. The page functions read what the page declares; what follows from it is
// decided here.
import type { Page } from '@playwright/test'
import { SUBMIT } from '#src/browser/scan/refused-forms'
import type { FilledForm, InputValue, PageInputs } from './hostile-input-policy.js'

/** A form as the page declares it, or a single field that htmx asks an address with. */
interface ShownForm {
  readonly method: string
  /** The address htmx posts it to, or asks for with it, before the one the browser would send it to. */
  readonly posted: string | null
  readonly asked: string | null
  readonly action: string
  readonly isMultipart: boolean
  readonly fields: readonly (InputValue & { readonly type: string })[]
}

// What an empty field is sent with, by the type of its control, so that a form is not refused for the fields a probe
// leaves alone. A choice, such as "any status", and a hidden field may be empty on purpose, so they are sent as they are.
const FILLED: Readonly<Record<string, string>> = {
  date: '2026-01-15',
  'datetime-local': '2026-01-15T10:00',
  email: 'airness@example.com',
  month: '2026-01',
  number: '1',
  password: 'a known text',
  search: 'a known text',
  tel: '100200300',
  text: 'a known text',
  textarea: 'a known text',
  time: '10:00',
  url: 'https://example.com/',
  week: '2026-W03',
}

const formsInPage = (submit: string): readonly ShownForm[] => {
  // A required box or choice nobody made yet, without which the application refuses the form as a whole.
  const requiredChoices = (form: HTMLFormElement, data: FormData): readonly HTMLInputElement[] =>
    Array.from(form.querySelectorAll<HTMLInputElement>('input[type="checkbox"], input[type="radio"]')).filter(
      (input: HTMLInputElement, index: number, inputs: readonly HTMLInputElement[]): boolean =>
        input.required &&
        !data.has(input.name) &&
        inputs.findIndex((other: HTMLInputElement): boolean => other.name === input.name) === index,
    )
  return Array.from(document.querySelectorAll('form'), (form: HTMLFormElement): ShownForm => {
    const button: Element | null = form.querySelector(submit)
    const isSubmitter: boolean = button instanceof HTMLButtonElement || button instanceof HTMLInputElement
    const data: FormData = new FormData(form, isSubmitter && button instanceof HTMLElement ? button : null)
    const addressFor = (verb: string): string | null =>
      [button, form]
        .flatMap((element: Element | null): readonly (string | null | undefined)[] => [
          element?.getAttribute(verb),
          element?.getAttribute(`data-${verb}`),
        ])
        .find((address: string | null | undefined): address is string => typeof address === 'string') ?? null
    const typeOf = (name: string): string =>
      Array.from(form.elements)
        .filter((element: Element): element is HTMLInputElement => element.getAttribute('name') === name)
        .map((element: HTMLInputElement): string => element.type)[0] ?? ''
    return {
      method: form.getAttribute('method') ?? 'get',
      posted: addressFor('hx-post'),
      asked: addressFor('hx-get'),
      action: form.getAttribute('action') ?? '',
      isMultipart: form.getAttribute('enctype')?.toLowerCase() === 'multipart/form-data',
      fields: [
        ...Array.from(data).flatMap(([name, value]: [string, FormDataEntryValue]) =>
          typeof value === 'string' ? { name, value, type: typeOf(name) } : [],
        ),
        ...requiredChoices(form, data).map(({ name, value, type }: HTMLInputElement) => ({ name, value, type })),
      ],
    }
  })
}

// A field that asks an address itself, as a search that answers while the reader types does.
const askingFieldsInPage = (): readonly ShownForm[] =>
  Array.from(
    document.querySelectorAll<HTMLInputElement>(
      ':is(input, select, textarea)[name]:is([hx-get], [data-hx-get]):not([type="checkbox"], [type="radio"])',
    ),
    ({ name, value, type, dataset, attributes }: HTMLInputElement): ShownForm => ({
      method: 'get',
      posted: null,
      asked: attributes.getNamedItem('hx-get')?.value ?? dataset['hxGet'] ?? '',
      action: '',
      isMultipart: false,
      fields: [{ name, value, type }],
    }),
  )

const baseInPage = (): string => document.baseURI

const isPosted = (form: ShownForm): boolean => form.posted !== null || form.method.toLowerCase() === 'post'

const valuesOf = (form: ShownForm): readonly InputValue[] =>
  form.fields.map(
    ({ name, value, type }): InputValue => ({ name, value: value === '' ? (FILLED[type] ?? value) : value }),
  )

const ownAddress = (address: string, from: string, origin: string): readonly URL[] =>
  URL.canParse(address, from) && new URL(address, from).origin === origin ? [new URL(address, from)] : []

// A form that names no address is sent to the page's own.
const addressOf = (form: ShownForm, page: string, base: string): readonly URL[] => {
  const named: string = form.posted ?? form.asked ?? form.action
  return ownAddress(named, named === '' ? page : base, new URL(page).origin)
}

// A browser replaces the query of the address with the form's values, and htmx adds them to it.
const queried = (address: URL, form: ShownForm): string => {
  const kept: readonly (readonly [string, string])[] = form.asked === null ? [] : [...address.searchParams]
  const sent: readonly (readonly [string, string])[] = valuesOf(form).map(({ name, value }) => [name, value] as const)
  const query: URLSearchParams = new URLSearchParams([...kept, ...sent].map(([name, value]) => [name, value]))
  return `${address.origin}${address.pathname}?${query.toString()}`
}

const filledForms = (forms: readonly ShownForm[], page: string, base: string): readonly FilledForm[] =>
  forms
    .filter((form: ShownForm): boolean => isPosted(form))
    .flatMap((form: ShownForm): readonly FilledForm[] =>
      addressOf(form, page, base).map(
        ({ href }: URL): FilledForm => ({
          address: href,
          isMultipart: form.isMultipart,
          isHtmx: form.posted !== null,
          fields: valuesOf(form),
        }),
      ),
    )

/**
 * Read the forms a page posts to its own origin.
 * @param page the page, settled.
 * @returns the forms.
 */
export const postedForms = async (page: Page): Promise<readonly FilledForm[]> =>
  filledForms(await page.evaluate(formsInPage, SUBMIT), page.url(), await page.evaluate(baseInPage))

/**
 * Read what a page lets a visitor send to its own origin.
 * @param page the page, settled.
 * @param links the addresses the page links to and loads through htmx, as it names them.
 * @returns its addresses with a query and its posted forms.
 */
export const pageInputs = async (page: Page, links: readonly string[]): Promise<PageInputs> => {
  const base: string = await page.evaluate(baseInPage)
  const shown: string = page.url()
  const forms: readonly ShownForm[] = [
    ...(await page.evaluate(formsInPage, SUBMIT)),
    ...(await page.evaluate(askingFieldsInPage)),
  ]
  const linked: readonly string[] = links
    .flatMap((address: string): readonly URL[] => ownAddress(address, base, new URL(shown).origin))
    .map((url: URL): string => `${url.origin}${url.pathname}${url.search}`)
  const asked: readonly string[] = forms
    .filter((form: ShownForm): boolean => !isPosted(form) && form.method.toLowerCase() !== 'dialog')
    .flatMap((form: ShownForm): readonly string[] =>
      addressOf(form, shown, base).map((url: URL): string => queried(url, form)),
    )
  return {
    addresses: [...linked, ...asked].filter((address: string): boolean => new URL(address).search !== ''),
    forms: filledForms(forms, shown, base),
  }
}
