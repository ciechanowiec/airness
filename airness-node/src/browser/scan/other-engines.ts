// A page a project's own specification scans, opened again in the engines the specification does not run in.
//
// The sweep reaches Firefox and WebKit by following links, on whatever data the application starts with. A page whose
// defect takes the records a specification creates was measured in Chromium alone, so a layout that only another engine
// draws wrong passed. A specification holds the state in its session and in the application, so the same address opened
// with the same storage draws the same page. What an address does not lead back to, such as an open dialog or an
// answer to a posted form, stays judged in the specification's engine alone.
import {
  type Browser,
  type BrowserContext,
  type BrowserContextOptions,
  type BrowserType,
  firefox,
  type Page,
  type Response,
  type TestInfo,
  test,
  webkit,
} from '@playwright/test'
import {
  BROWSER_ENDPOINT_ENVIRONMENT_VARIABLE,
  BROWSER_TUNNEL_ENVIRONMENT_VARIABLE,
  endpointForWorker,
} from '#src/browser/browser-run'
import { coversEveryEngine } from '#src/change/change-scope-policy'
import type { BrowserFinding } from './browser-findings.js'
import { scanPageInPlace } from './page-scan.js'
import { contextOptionsOf } from './reopening-options.js'
import { engineOf } from './scanner.js'
import { type SessionState, sessionStateIn } from './session-state.js'

const OTHER_ENGINES: readonly BrowserType[] = [firefox, webkit]

// What one engine may add to the time of the test that asked for the scan.
const ENGINE_ALLOWANCE_MS: number = 60_000

/** The address of a page, and what a browser needs to open it as the specification sees it. */
interface Reopening {
  readonly url: string
  readonly storageState: SessionState
  readonly endpoint: string
  readonly options: BrowserContextOptions
}

const scanIn = async (engine: BrowserType, reopening: Reopening): Promise<readonly BrowserFinding[]> => {
  const isTunnelled: boolean = process.env[BROWSER_TUNNEL_ENVIRONMENT_VARIABLE] !== undefined
  const browser: Browser = await engine.connect(reopening.endpoint, {
    ...(isTunnelled && { exposeNetwork: '<loopback>' }),
  })
  try {
    const context: BrowserContext = await browser.newContext({
      ...reopening.options,
      storageState: sessionStateIn(reopening.storageState, engine.name(), reopening.url),
    })
    const page: Page = await context.newPage()
    const answer: Response | null = await page.goto(reopening.url)
    return answer?.ok() === true && page.url() === reopening.url ? await scanPageInPlace(page, false) : []
  } finally {
    await browser.close()
  }
}

/**
 * Judge the layout, text and media of a page in every engine beside the one it is open in, where the run covers every
 * engine and the page's address opens it again.
 * @param page the page a specification scanned.
 * @returns every finding, each naming its engine; none in a run that measures in one engine.
 */
export const scanInOtherEngines = async (page: Page): Promise<readonly BrowserFinding[]> => {
  const endpoint: string | undefined = endpointForWorker(
    process.env[BROWSER_ENDPOINT_ENVIRONMENT_VARIABLE],
    process.env['TEST_PARALLEL_INDEX'],
  )
  if (endpoint === undefined || !coversEveryEngine(process.env)) {
    return []
  }
  const engines: readonly BrowserType[] = OTHER_ENGINES.filter(
    (engine: BrowserType): boolean => engine.name() !== engineOf(page),
  )
  const info: TestInfo = test.info()
  info.setTimeout(info.timeout + engines.length * ENGINE_ALLOWANCE_MS)
  const reopening: Reopening = {
    url: page.url(),
    storageState: await page.context().storageState(),
    endpoint,
    options: contextOptionsOf(info.project.use),
  }
  const scans: readonly (readonly BrowserFinding[])[] = await Promise.all(
    engines.map(async (engine: BrowserType): Promise<readonly BrowserFinding[]> => await scanIn(engine, reopening)),
  )
  return scans.flat()
}
