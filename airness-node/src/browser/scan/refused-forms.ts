// What a page shows when the server refuses a form that htmx posts.
//
// A browser that posts a form itself shows whatever comes back. htmx hands the answer to the page instead, and by
// default draws nothing of a 4xx: the reader presses the button and nothing happens. A test of the script that is to
// draw it proves only the event the test made up. So the page is opened again, each of its forms is sent, and every
// request but a read is answered here with a refusal, so nothing reaches the application. The refusal carries the
// page's own document, which holds whatever part the form swaps.
import type { Browser, BrowserContext, BrowserContextOptions, Dialog, Page, Response, Route } from '@playwright/test'
import { SAFE_METHODS } from '#src/browser/sweep/interaction/sweep-change'
import { type BrowserFinding, findingAt } from './browser-findings.js'
import { distinctForms, formTemplate, type PostedForm } from './refused-forms-policy.js'
import { engineOf, locationOf } from './scanner.js'

/** The rule a form fails whose refusal leaves the page as it was. */
const SILENT_REFUSAL_RULE: string = 'refusal-silent'

const REFUSED: number = 422

// How long a form may take to ask, how long a mark of the request, such as a busy button, may outlive its answer, and
// how long the page may take to show the refusal.
const ASKED_WITHIN_MS: number = 2000
const REQUEST_MARKS_MS: number = 400
const SHOWN_WITHIN_MS: number = 2000
const POLL_MS: number = 100

interface SceneNode {
  readonly nodeType: number
  readonly textContent: string | null
}

interface SceneElement {
  readonly checkVisibility: (options: object) => boolean
  readonly childNodes: ArrayLike<SceneNode>
  readonly matches: (selector: string) => boolean
  readonly querySelector: (selector: string) => SceneElement | null
  readonly getAttribute: (name: string) => string | null
  readonly setAttribute: (name: string, value: string) => void
  readonly removeAttribute: (name: string) => void
  readonly click: () => void
}

declare const document: {
  readonly body: SceneElement
  readonly forms: ArrayLike<SceneElement>
  readonly querySelectorAll: (selector: string) => ArrayLike<SceneElement>
}

const VERBS: readonly string[] = ['hx-post', 'hx-put', 'hx-patch', 'hx-delete'].flatMap(
  (verb: string): readonly string[] => [verb, `data-${verb}`],
)

/** The control that sends a form, which the address htmx posts it to may stand on. */
export const SUBMIT: string = 'button:not([type]), [type="submit"]'

const BOOSTED: string = ['hx-boost', 'data-hx-boost']
  .map(
    (attribute: string): string =>
      `[${attribute}="true"] form[method="post" i], form[${attribute}="true"][method="post" i]`,
  )
  .join(', ')

// Which forms htmx posts, and where: the form or its button names the address, or the form is boosted.
const postedFormsInPage = ({
  verbs,
  submit,
  boosted,
}: {
  readonly verbs: readonly string[]
  readonly submit: string
  readonly boosted: string
}): readonly PostedForm[] => {
  const addressOf = (element: SceneElement): string | null =>
    verbs
      .map((verb: string): string | null => element.getAttribute(verb))
      .find((address: string | null): boolean => address !== null) ?? null
  return Array.from(document.forms).flatMap((form: SceneElement, index: number): readonly PostedForm[] => {
    const button: SceneElement | null = form.querySelector(submit)
    if (button?.checkVisibility({ visibilityProperty: true }) !== true) {
      return []
    }
    const isBoosted: boolean = form.matches(boosted)
    const address: string | null =
      addressOf(button) ?? addressOf(form) ?? (isBoosted ? form.getAttribute('action') : null)
    return address === null ? [] : [{ index, address }]
  })
}

/** What marks an element as seen before the form was sent, and holds the text it showed then. */
const SEEN: string = 'data-airness-shown'

// Whether a visible element shows something else than its mark says, marking each afresh where asked. An element of the
// answer carries no mark, even where it says the same as the one it replaced.
const isSceneChangedInPage = ({ seen, isMarking }: { readonly seen: string; readonly isMarking: boolean }): boolean => {
  const textNode: number = 3
  const shownBy = (element: SceneElement): string =>
    Array.from(element.childNodes, (child: SceneNode): string =>
      child.nodeType === textNode ? (child.textContent ?? '') : '',
    ).join('') + String(element.getAttribute('aria-invalid'))
  const changed: readonly SceneElement[] = Array.from(document.querySelectorAll('body, body *')).filter(
    (element: SceneElement): boolean =>
      element.checkVisibility({ visibilityProperty: true }) && element.getAttribute(seen) !== shownBy(element),
  )
  if (isMarking) {
    for (const element of changed) {
      element.setAttribute(seen, shownBy(element))
    }
  }
  return changed.length > 0
}

// Send the form past the browser's own validation, which would hold it back.
const sendInPage = ({ index, submit }: { readonly index: number; readonly submit: string }): void => {
  const form: SceneElement | undefined = document.forms[index]
  form?.setAttribute('novalidate', '')
  form?.querySelector(submit)?.click()
}

const unmarkBodyInPage = (seen: string): void => {
  document.body.removeAttribute(seen)
}

// A message the browser itself shows is gone once it is answered, so it is kept as a change of the body.
const answerDialog = async (page: Page, dialog: Dialog): Promise<void> => {
  await dialog.accept()
  if (dialog.type() === 'alert') {
    await page.evaluate(unmarkBodyInPage, SEEN)
  }
}

const settled = async <Value>(awaited: Promise<Value>): Promise<Value | undefined> => {
  try {
    return await awaited
  } catch {
    return undefined
  }
}

// Open the page in a tab of its own, which a form sent before cannot have led away, send one of its forms, refuse what it asks, and answer whether the page kept that to itself.
const isSilent = async (context: BrowserContext, url: string, form: PostedForm): Promise<boolean> => {
  const page: Page = await context.newPage()
  page.on('dialog', (dialog: Dialog): void => {
    void settled(answerDialog(page, dialog))
  })
  const opened: Response | null = await page.goto(url)
  const body: string = (await opened?.text()) ?? ''
  const refuse = async (route: Route): Promise<void> => {
    await (SAFE_METHODS.has(route.request().method())
      ? route.fallback()
      : route.fulfill({ status: REFUSED, contentType: 'text/html; charset=utf-8', body }))
  }
  await page.route('**/*', refuse)
  await page.evaluate(isSceneChangedInPage, { seen: SEEN, isMarking: true })
  try {
    const [answer]: readonly [Response | undefined, unknown] = await Promise.all([
      settled(
        page.waitForResponse((response: Response): boolean => response.status() === REFUSED, {
          timeout: ASKED_WITHIN_MS,
        }),
      ),
      page.evaluate(sendInPage, { index: form.index, submit: SUBMIT }),
    ])
    if (answer?.request().isNavigationRequest() !== false) {
      return false
    }
    // eslint-disable-next-line sonarjs/no-fixed-wait-in-tests -- a page that stays as it was raises no event to wait for, and the marks of the request itself must be gone before it is compared
    await page.waitForTimeout(REQUEST_MARKS_MS)
    const change: unknown = await settled(
      page.waitForFunction(
        isSceneChangedInPage,
        { seen: SEEN, isMarking: false },
        { polling: POLL_MS, timeout: SHOWN_WITHIN_MS },
      ),
    )
    return change === undefined
  } finally {
    await page.close()
  }
}

const silentRefusal = (page: Page, form: PostedForm): BrowserFinding =>
  findingAt(
    { location: locationOf(page), state: 'refused', engine: engineOf(page), viewport: undefined },
    SILENT_REFUSAL_RULE,
    `the form sent to ${formTemplate(form.address)} was refused with ${String(REFUSED)}, and nothing on the page ` +
      'changed: htmx draws no 4xx answer by itself, so draw it or say that the form was refused',
  )

/**
 * The forms of a page that htmx posts and whose refusal the page does not show.
 *
 * The page is opened again beside the one given, in its session, and no request but a read leaves the browser. A form
 * the page holds back itself, one in a closed dialog, and one the browser posts are not judged.
 * @param page the page a specification scanned.
 * @param options what the run sets for every page.
 * @returns one finding for each kind of form whose refusal changes nothing a reader sees.
 */
export const silentRefusals = async (
  page: Page,
  options: BrowserContextOptions = {},
): Promise<readonly BrowserFinding[]> => {
  const url: string = page.url()
  const forms: readonly PostedForm[] = distinctForms(
    await page.evaluate(postedFormsInPage, {
      verbs: VERBS,
      submit: SUBMIT,
      boosted: BOOSTED,
    }),
  )
  const browser: Browser | null = page.context().browser()
  if (browser === null || forms.length === 0) {
    return []
  }
  const context: BrowserContext = await browser.newContext({
    ...options,
    storageState: await page.context().storageState(),
  })
  try {
    return await forms.reduce(
      async (earlier: Promise<readonly BrowserFinding[]>, form: PostedForm): Promise<readonly BrowserFinding[]> => {
        const done: readonly BrowserFinding[] = await earlier
        return (await isSilent(context, url, form)) ? [...done, silentRefusal(page, form)] : done
      },
      Promise.resolve<readonly BrowserFinding[]>([]),
    )
  } finally {
    await context.close()
  }
}
