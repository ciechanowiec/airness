// The screenshots the sweep takes for its own judgements and reports, framed in the page's console so what taking one
// makes the page log is told apart from what the page logs itself.
import type { Page } from '@playwright/test'
import { SCREENSHOT_BEGINS, SCREENSHOT_ENDS } from '#src/browser/browser-health'

const logMarkerInPage = (marker: string): void => {
  console.info(marker)
}

/** How the sweep takes a screenshot of its own. */
export interface SweepScreenshotOptions {
  readonly fullPage?: boolean
  readonly animations?: 'disabled'
  readonly caret?: 'hide'
}

/**
 * A screenshot the sweep takes for its own judgement or report, framed by a marker on each side in the page's
 * console, so what taking it makes the page log is told apart from what the page logs itself.
 * @param page the page.
 * @param options how the screenshot is taken.
 * @returns the screenshot.
 */
export const sweepScreenshot = async (page: Page, options: SweepScreenshotOptions): Promise<Buffer> => {
  await page.evaluate(logMarkerInPage, SCREENSHOT_BEGINS)
  try {
    return await page.screenshot(options)
  } finally {
    await page.evaluate(logMarkerInPage, SCREENSHOT_ENDS)
  }
}
