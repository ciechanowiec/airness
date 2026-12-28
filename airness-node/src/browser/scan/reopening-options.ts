// What a page opened again beside a specification's own takes over from the run.
import type { BrowserContextOptions, TestInfo } from '@playwright/test'

// What the run sets for every page whatever the engine. The rest, such as the user agent, belongs to one engine.
const SHARED_OPTIONS: ReadonlySet<string> = new Set<string>([
  'colorScheme',
  'deviceScaleFactor',
  'ignoreHTTPSErrors',
  'locale',
  'reducedMotion',
  'serviceWorkers',
  'timezoneId',
])

/**
 * The options a run sets for every page, for a context opened beside a specification's own.
 * @param use the options of the specification's Playwright project.
 * @returns those that hold in every engine.
 */
export const contextOptionsOf = (use: TestInfo['project']['use']): BrowserContextOptions =>
  Object.fromEntries(
    Object.entries(use).filter(
      ([name, value]: readonly [string, unknown]): boolean => SHARED_OPTIONS.has(name) && value !== undefined,
    ),
  )
