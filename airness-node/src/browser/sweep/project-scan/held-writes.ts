// Keeps what the passes do to a page from changing the record a specification prepared for it. The passes press
// buttons, choose from lists and paste into fields, and the specification goes on with the same record afterwards. A
// request that could change data is therefore aborted once the page was operated. What a page asks for by itself while
// it loads still reaches the application, because some pages read their own content with a POST.
import type { BrowserContext, Page, Request, Route } from '@playwright/test'
import { SAFE_METHODS } from '#src/browser/sweep/interaction/sweep-change'

const OPERATED: string = '__airnessOperated'

// How the browser words the failure of a request this module aborted. The network guard's own refusals read otherwise.
const HELD: string = 'ERR_ABORTED'

// Every event operating a page raises, whether a pass drives the browser or dispatches it. Tab counts, because a field
// may save what it holds as the focus leaves it.
const watchOperationInPage = (name: string): void => {
  const note = (): void => {
    Reflect.set(globalThis, name, true)
  }
  for (const operation of ['pointerdown', 'touchstart', 'click', 'keydown', 'input', 'change', 'paste']) {
    globalThis.addEventListener(operation, note, { capture: true })
  }
}

const isOperatedInPage = (name: string): boolean => Reflect.get(globalThis, name) === true

// A request whose page is gone or not there yet was sent by operating the page that asked for it.
const isSentByOperation = async (request: Request): Promise<boolean> => {
  try {
    return await request.frame().evaluate(isOperatedInPage, OPERATED)
  } catch {
    return true
  }
}

/**
 * Abort each request of a context that could change data, once the page that sends it was operated.
 * @param context the context, before a page opens in it.
 */
export const holdWrites = async (context: BrowserContext): Promise<void> => {
  await context.addInitScript(watchOperationInPage, OPERATED)
  await context.route('**/*', async (route: Route, request: Request): Promise<void> => {
    const isHeld: boolean = !SAFE_METHODS.has(request.method()) && (await isSentByOperation(request))
    await (isHeld ? route.abort('aborted') : route.fallback())
  })
}

/**
 * Whether a request a page sent since an earlier look was held back.
 * @param page the page.
 * @param earlier the requests the page had sent before, which it keeps across its navigations.
 * @returns whether one was.
 */
export const hasHeldWrite = async (page: Page, earlier: readonly Request[]): Promise<boolean> => {
  const requests: readonly Request[] = await page.requests()
  return requests.some(
    (request: Request): boolean =>
      !(earlier.includes(request) || SAFE_METHODS.has(request.method())) &&
      (request.failure()?.errorText ?? '').includes(HELD),
  )
}
