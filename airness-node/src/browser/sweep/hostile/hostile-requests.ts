// How the values of `hostile-input-policy.ts` reach the application: in the parameters of an address, in the parts of a
// path its route reads, and in the fields of a form as the page shows it.
import type { APIRequestContext, APIResponse, Page } from '@playwright/test'
import { type BrowserFinding, findingAt } from '#src/browser/scan/browser-findings'
import { engineOf } from '#src/browser/scan/scanner'
import { settleForScan } from '#src/browser/settle'
import {
  type AddressInput,
  type AskedValue,
  type FilledForm,
  type FormPlace,
  fieldsOf,
  fieldsWith,
  formAt,
  HOSTILE_VALUES,
  type HostileValue,
  type InputAddress,
  type InputAnswer,
  type InputProblem,
  type InputValue,
  inputProblems,
  UNPROVEN_RULE,
} from './hostile-input-policy.js'
import { postedForms } from './page-inputs.js'

const ANSWER_WITHIN_MS: number = 30_000

/** What one input may take, since its values are asked one after the other. */
export const INPUT_WITHIN_MS: number = ANSWER_WITHIN_MS * HOSTILE_VALUES.length

/** One input of the application, where a finding places it, and how a value reaches it. */
interface ReachableInput {
  readonly location: string
  readonly input: string
  readonly address: string
  readonly send: (hostile: HostileValue) => Promise<APIResponse<unknown>>
}

const inTurn = async <Item, Result>(
  items: readonly Item[],
  resultOf: (item: Item) => Promise<readonly Result[]>,
): Promise<readonly Result[]> =>
  await items.reduce(async (earlier: Promise<readonly Result[]>, item: Item): Promise<readonly Result[]> => {
    const done: readonly Result[] = await earlier
    return [...done, ...(await resultOf(item))]
  }, Promise.resolve<readonly Result[]>([]))

const answerOf = async (sent: Promise<APIResponse<unknown>>): Promise<InputAnswer> => {
  try {
    const response: APIResponse<unknown> = await sent
    const headers: Readonly<Record<string, string>> = response.headers()
    return {
      status: response.status(),
      // htmx follows a header of its own, on an answer that is no redirect to a browser.
      location: headers['location'] ?? headers['hx-redirect'],
      contentType: headers['content-type'] ?? '',
      body: await response.text(),
    }
  } catch (error) {
    // The first line alone: the lines below it quote the headers of the request, and with them the session.
    return { problem: (error instanceof Error ? error.message : String(error)).split('\n', 1)[0] ?? '' }
  }
}

const findingOf = (page: Page, location: string, { rule, message }: InputProblem): BrowserFinding =>
  findingAt({ location, state: 'input', engine: engineOf(page), viewport: undefined }, rule, message)

// One value after the other: the values of one form share every field but one, so sent at once they would race for the
// same record, and the verdict would depend on which came first.
const findingsOf = async (page: Page, inputs: readonly ReachableInput[]): Promise<readonly BrowserFinding[]> =>
  await inTurn(inputs, async ({ location, input, address, send }: ReachableInput) => {
    const asked: readonly AskedValue[] = await inTurn(HOSTILE_VALUES, async (hostile: HostileValue) => [
      { hostile, answer: await answerOf(send(hostile)) },
    ])
    return inputProblems(input, address, asked).map(
      (problem: InputProblem): BrowserFinding => findingOf(page, location, problem),
    )
  })

/**
 * Ask every input of each address with every hostile value, in the session of a request context.
 * @param page the page whose engine a finding names.
 * @param context the request context.
 * @param addresses the addresses and their inputs.
 * @returns one finding for each rule an input fails.
 */
export const addressFindings = async (
  page: Page,
  context: APIRequestContext,
  addresses: readonly InputAddress[],
): Promise<readonly BrowserFinding[]> =>
  await findingsOf(
    page,
    addresses.flatMap(({ address, inputs }: InputAddress): readonly ReachableInput[] =>
      inputs.map(
        ({ input, addressWith }: AddressInput): ReachableInput => ({
          location: new URL(address).pathname,
          input,
          address,
          send: async (hostile: HostileValue): Promise<APIResponse<unknown>> =>
            await context.get(addressWith(hostile), { maxRedirects: 0, timeout: ANSWER_WITHIN_MS }),
        }),
      ),
    ),
  )

const bodyOf = (
  form: FilledForm,
  values: readonly InputValue[],
): { readonly form: FormData } | { readonly multipart: FormData } => {
  const data: FormData = new FormData()
  for (const { name, value } of values) {
    data.append(name, value)
  }
  return form.isMultipart ? { multipart: data } : { form: data }
}

/** A form a page shows, and the cookies its visitor held then, among them the session its token belongs to. */
interface ShownForm {
  readonly form: FilledForm
  readonly cookies: string
}

const cookiesOf = async (page: Page): Promise<string> => JSON.stringify(await page.context().cookies())

// The form as the page shows it to a visitor who comes for the first time, whom no form sent before signed in. Its token
// against forged requests belongs to this visit.
const shownForm = async (page: Page, place: FormPlace): Promise<ShownForm | undefined> => {
  await page.context().clearCookies()
  await page.goto(place.page)
  await settleForScan(page)
  const form: FilledForm | undefined = formAt(place, await postedForms(page))
  return form === undefined ? undefined : { form, cookies: await cookiesOf(page) }
}

// An answer that changed the cookies may have signed the visitor in, and the token of the form with it, so that every
// later value would be refused unread. The form is then opened anew.
const currentForm = async (page: Page, place: FormPlace, shown: ShownForm): Promise<FilledForm> => {
  if ((await cookiesOf(page)) === shown.cookies) {
    return shown.form
  }
  const anew: ShownForm | undefined = await shownForm(page, place)
  return anew?.form ?? shown.form
}

const formInputs = (page: Page, place: FormPlace, shown: ShownForm): readonly ReachableInput[] =>
  fieldsOf(place.names).map(
    (name: string): ReachableInput => ({
      location: new URL(shown.form.address).pathname,
      input: `the field "${name}" of the form on ${new URL(place.page).pathname}`,
      address: shown.form.address,
      send: async (hostile: HostileValue): Promise<APIResponse<unknown>> => {
        const form: FilledForm = await currentForm(page, place, shown)
        return await page.context().request.post(form.address, {
          ...bodyOf(form, fieldsWith(form, name, hostile)),
          headers: {
            origin: new URL(place.page).origin,
            referer: place.page,
            ...(form.isHtmx && { 'hx-request': 'true' }),
          },
          maxRedirects: 0,
          timeout: ANSWER_WITHIN_MS,
        })
      },
    }),
  )

/**
 * Ask every field of each form with every hostile value, as a visitor without a session.
 * @param page the page the forms are opened in, whose cookies are dropped before each.
 * @param places the forms, and where each is shown.
 * @returns one finding for each rule a field fails.
 */
export const formFindings = async (page: Page, places: readonly FormPlace[]): Promise<readonly BrowserFinding[]> =>
  await inTurn(places, async (place: FormPlace): Promise<readonly BrowserFinding[]> => {
    const shown: ShownForm | undefined = await shownForm(page, place)
    return shown === undefined
      ? [
          findingOf(page, new URL(place.page).pathname, {
            rule: UNPROVEN_RULE,
            message: `the page no longer shows the form the sweep found there, sent to ${place.address}`,
          }),
        ]
      : await findingsOf(page, formInputs(page, place, shown))
  })
