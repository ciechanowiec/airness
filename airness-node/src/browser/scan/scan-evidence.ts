// Completed project scans share the current run's output directory. Discovery clears it before its
// dependent project tests start; the teardown reads it after those tests finish.
import { createHash } from 'node:crypto'
import { existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import type { PageTypeScan } from '#src/browser/sweep/project-scan/project-scan-policy'
import { isRecord } from '#src/json-shapes'

const DIRECTORY: string = 'airness-project-scans'

const PAGE_TYPES: string = 'airness-page-types'

const directoryOf = (outputDirectory: string): string => path.join(outputDirectory, DIRECTORY)

/** Clear evidence from earlier runs before any dependent project specification starts. */
export const clearCompletedScans = (outputDirectory: string): void => {
  for (const directory of [directoryOf(outputDirectory), path.join(outputDirectory, PAGE_TYPES)]) {
    rmSync(directory, { recursive: true, force: true })
  }
}

/** What a record proves: a page scanned whole, or an htmx fragment it requested that rendered. */
export type ScanKind = 'page' | 'fragment'

/**
 * Record a successful combined scan, after every required viewport has been judged, or a fragment the scanned
 * page requested that rendered. The kind keeps the two apart in the evidence; both cover their route.
 * @param outputDirectory the shared output directory of the current Playwright run.
 * @param testId the identity supplied by the running test.
 * @param url the unchanged URL whose complete page was scanned, or the fragment's URL.
 * @param kind what the record proves.
 */
export const recordCompletedScan = (
  outputDirectory: string,
  testId: string,
  url: string,
  kind: ScanKind = 'page',
): void => {
  const directory: string = directoryOf(outputDirectory)
  const name: string = createHash('sha256').update(`${testId}\n${kind}\n${url}`).digest('hex')
  mkdirSync(directory, { recursive: true })
  writeFileSync(path.join(directory, `${name}.json`), JSON.stringify({ url, testId, kind }))
}

/**
 * Read the routes successfully scanned on this application's origin. Stories and auxiliary servers
 * cannot supply evidence for a similarly named application route. A damaged record fails the summary.
 * @param outputDirectory the shared output directory of the current Playwright run.
 * @param origin the application origin.
 * @returns the routes reached by completed combined scans.
 */
export const completedScanRoutes = (outputDirectory: string, origin: string): readonly string[] => {
  const directory: string = directoryOf(outputDirectory)
  if (!existsSync(directory)) {
    return []
  }
  return readdirSync(directory).flatMap((name: string): readonly string[] => {
    const value: unknown = JSON.parse(readFileSync(path.join(directory, name), 'utf8'))
    if (!isRecord(value) || typeof value['url'] !== 'string' || typeof value['testId'] !== 'string') {
      throw new Error(`Invalid completed scan record: ${name}`)
    }
    const url: URL = new URL(value['url'])
    return url.origin === origin ? [url.pathname] : []
  })
}

// One record for a page type judged by every pass, and one for a type whose page did not open again.
const pageTypeFile = (outputDirectory: string, scan: Omit<PageTypeScan, 'shown'>): string => {
  const key: string = scan.unopened === undefined ? scan.type : `${scan.type}\nunopened`
  return path.join(outputDirectory, PAGE_TYPES, `${createHash('sha256').update(key).digest('hex')}.json`)
}

/**
 * Whether a project scan of this run had every pass judge a page type.
 * @param outputDirectory the shared output directory of the current Playwright run.
 * @param type the page type.
 * @returns whether one did.
 */
export const isPageTypeJudged = (outputDirectory: string, type: string): boolean =>
  existsSync(pageTypeFile(outputDirectory, { type }))

/**
 * Record how a page type only a project's specification reached is judged.
 * @param outputDirectory the shared output directory of the current Playwright run.
 * @param scan the page type, and why the passes did not run where they did not.
 */
export const recordPageTypeScan = (outputDirectory: string, scan: PageTypeScan): void => {
  mkdirSync(path.join(outputDirectory, PAGE_TYPES), { recursive: true })
  writeFileSync(pageTypeFile(outputDirectory, scan), JSON.stringify(scan))
}

const isPageTypeScan = (value: unknown): value is PageTypeScan =>
  isRecord(value) &&
  typeof value['type'] === 'string' &&
  typeof value['shown'] === 'string' &&
  ['string', 'undefined'].includes(typeof value['unopened'])

/**
 * What the project scans of this run recorded of the page types only they reached.
 * @param outputDirectory the shared output directory of the current Playwright run.
 * @returns every record.
 * @throws {Error} when a record is damaged.
 */
export const pageTypeScans = (outputDirectory: string): readonly PageTypeScan[] => {
  const directory: string = path.join(outputDirectory, PAGE_TYPES)
  if (!existsSync(directory)) {
    return []
  }
  return readdirSync(directory).map((name: string): PageTypeScan => {
    const value: unknown = JSON.parse(readFileSync(path.join(directory, name), 'utf8'))
    if (!isPageTypeScan(value)) {
      throw new Error(`Invalid page type record: ${name}`)
    }
    return value
  })
}
