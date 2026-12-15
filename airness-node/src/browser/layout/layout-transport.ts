// How a measurement travels from the page to the rules: as JSON text, which `layout-json.ts` writes and reads.
// Playwright's own serialisation walks every value of an answer on both sides of the connection, and for a
// measurement of three thousand elements took about eight times as long as the same answer sent as text, which a pass
// that measures the whole page at every place it judges pays at each of them. An answer that is not a measurement
// fails before a rule reads it.
import type { Page } from '@playwright/test'
import { TEXT_MARK, textInPage, valueOfText } from './layout-json.js'
import { isMeasuredPage, type MeasuredPage } from './layout-scope.js'

/**
 * The page source that answers what an expression resolves to as text.
 * @param source an expression the page evaluates to plain data, or to a promise of it.
 * @returns the source of an expression that resolves to the text.
 */
const asTextInPage = (source: string): string =>
  `(async () => (${String(textInPage)})(await ${source}, ${JSON.stringify(TEXT_MARK)}))()`

/**
 * What the page answers a measurement source with, carried as text.
 * @param page the page to measure.
 * @param source the measurement, as page source.
 * @returns the measurement.
 */
export const measuredBy = async (page: Page, source: string): Promise<MeasuredPage> => {
  const measured: unknown = valueOfText(await page.evaluate<string>(asTextInPage(source)))
  if (!isMeasuredPage(measured)) {
    throw new TypeError('the page answered the layout measurement with something other than a measurement')
  }
  return measured
}
