// What the passes of the managed browser sweep hand each other: the browser surface their page functions
// touch, the records discovery and each pass write, the files they are written to, and the selectors every
// pass shares.
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { expect, type TestInfo } from '@playwright/test'
import type { Shard, SweepPass } from '#src/browser/browser-run'
import type { JudgedPage } from '#src/browser/layout/layout-defects'
import type { DiscoveredStory, TemplateSample } from '#src/browser/scan/browser-discovery'
import type { DeclaredExemption, UsedExemption } from '#src/browser/scan/browser-exemptions'
import type { BrowserFinding, Viewport } from '#src/browser/scan/browser-findings'
import { isArray, isRecord } from '#src/json-shapes'
import { writeJson } from '#src/project'
import { NO_INPUTS, type SweepInputs } from './hostile/hostile-input-policy.js'
import type { RevealedLink } from './interaction/revealed-links-policy.js'
import type { SeededRoute } from './sweep-seeds.js'
import { SWEEP_DIRECTORY, type Visitor, visitorDirectory, visitorOfTags } from './sweep-visitors.js'

// Native DOM types keep callbacks checked against the browser API Playwright passes to them.
export type DomRect = DOMRect
export type DomStyle = CSSStyleDeclaration
export type DomNode = Node
export type DomElement = Element & {
  readonly style?: CSSStyleDeclaration
  readonly blur?: () => void
}
export type DomDocument = Document

export interface CssRule {
  readonly cssText: string
  readonly media?: { readonly mediaText: string }
  readonly selectorText?: string
  readonly cssRules?: ArrayLike<CssRule>
}

/** The window's `getComputedStyle`, which each module declares where its page functions call it. */
export type ComputedStyleOf = (element: DomElement) => DomStyle

/** One page the passes scan: a crawled route or a Storybook story, with what discovery read from it. */
export interface SweepLocation {
  readonly location: string
  readonly url: string
  readonly isStory: boolean
  readonly edges: readonly number[]
  readonly hasDarkMedia: boolean
  readonly controls: number
  /** The digest of the page's elements, roles and input types, which tells two visitors' renders apart. */
  readonly structure?: string
}

/** What discovery hands every later pass. */
export interface Discovery {
  readonly routes: readonly string[]
  readonly stories: readonly DiscoveredStory[]
  readonly locations: readonly SweepLocation[]
  readonly samples: readonly TemplateSample[]
  /** What the crawled pages let a visitor send, which the last step asks whatever the change scope. */
  readonly inputs: SweepInputs
}

/** What stands in for a discovery that recorded nothing. */
export const NOTHING_DISCOVERED: Discovery = {
  routes: [],
  stories: [],
  locations: [],
  samples: [],
  inputs: NO_INPUTS,
}

/** What a shard of a pass leaves for the summary. */
export interface PassReport {
  readonly pass: SweepPass
  readonly engine: string
  readonly shard: Shard
  readonly findings: readonly BrowserFinding[]
  readonly used: readonly UsedExemption[]
  readonly declared: readonly DeclaredExemption[]
  readonly judgedRules: readonly string[]
  readonly places: number
  readonly locations: readonly string[]
  readonly notes: readonly string[]
  /** The links its disclosures showed only once they were open, which the summary asks discovery about. */
  readonly revealed: readonly RevealedLink[]
  /** How long the shard took, which is what its budget allowance is calibrated against. */
  readonly elapsedMs: number
}

/** What the sweep covers: everything, or the routes and stories a `delta` run's change reaches. */
export interface ScopeRecord {
  /** True when a change scope narrowed the sweep, so its coverage is not complete. */
  readonly isScoped: boolean
  /** The level, the baseline, the changed files, and each route and story with the reason it is swept. */
  readonly lines: readonly string[]
}

/**
 * What discovery leaves for the summary. Discovery records its problems rather than failing on them,
 * because every pass depends on it and a failed dependency would stop them all; the summary judges them.
 */
export interface DiscoveryReport {
  readonly findings: readonly BrowserFinding[]
  /** Why the discovery is incomplete: the seed did not answer, the route cap, declared pages unswept. */
  readonly problems: readonly string[]
  /** What did not fail and is still worth a reader's eye, such as a story that finished only on its second load. */
  readonly notes: readonly string[]
  readonly places: number
  readonly locations: readonly string[]
  readonly elapsedMs: number
  readonly scope: ScopeRecord
  readonly visitedRoutes: readonly string[]
  /** Every route the crawl found, including those dropped at the route ceiling. */
  readonly foundRoutes: readonly string[]
  readonly answeredRoutes: readonly string[]
  /** The htmx fragments the crawled pages requested that rendered, kept apart from the pages swept whole. */
  readonly fragmentRoutes: readonly string[]
  /** The inventory routes no link reached, which discovery requested by itself, with what each came to. */
  readonly seededRoutes: readonly SeededRoute[]
  /** The route the signed-in crawl proved its session with, which the summary checks again at the end. */
  readonly probeRoute?: string
}

/** What visiting one item of a pass yields. */
export interface Visit extends JudgedPage {
  readonly notes: readonly string[]
  /** The links a disclosure showed only once it was open, which the disclosure pass alone reads. */
  readonly revealed?: readonly RevealedLink[]
}

export const EMPTY_VISIT: Visit = {
  findings: [],
  used: [],
  declared: [],
  notes: [],
}

// Every element a person can operate, wherever it sits on the page.
export const CONTROLS: string = [
  'a[href]',
  'button',
  'input:not([type="hidden"])',
  'select',
  'textarea',
  'summary',
  '[role="button"]',
  '[role="link"]',
  '[role="checkbox"]',
  '[role="radio"]',
  '[role="switch"]',
  '[role="tab"]',
  '[role="menuitem"]',
  '[role="option"]',
  '[role="combobox"]',
  '[role="slider"]',
  '[tabindex]:not([tabindex="-1"])',
].join(', ')

// The site chrome renders identically on every page, so its controls are driven once per viewport, on
// the first location, rather than once per page.
export const CHROME: string = 'header, footer'

export const PROBE_ATTRIBUTE: string = 'data-airness-probe'

export const DISCLOSURE_ATTRIBUTE: string = 'data-airness-disclosure'

/**
 * Several visits as one.
 * @param visits the visits.
 * @returns their findings, exemptions and notes together.
 */
export const merged = (visits: readonly Visit[]): Visit => ({
  findings: visits.flatMap((visit: Visit): readonly BrowserFinding[] => visit.findings),
  used: visits.flatMap((visit: Visit): readonly UsedExemption[] => visit.used),
  declared: visits.flatMap((visit: Visit): readonly DeclaredExemption[] => visit.declared),
  notes: visits.flatMap((visit: Visit): readonly string[] => visit.notes),
  revealed: visits.flatMap((visit: Visit): readonly RevealedLink[] => visit.revealed ?? []),
})

export const DESKTOP: Viewport = { width: 1280, height: 800 }

// ---------------------------------------------------------------------------------------------------
// Files

/**
 * The directory every engine's passes of one visitor hand their files through. Every project shares the
 * config's output directory, so discovery, run once per visitor, is read from here by every engine.
 * @param info the running test.
 * @param visitor the visitor, by default the one the running test visits as.
 * @returns the directory.
 */
export const sweepRoot = (info: TestInfo, visitor: Visitor = visitorOfTags(info.tags)): string =>
  visitorDirectory(path.join(info.project.outputDir, SWEEP_DIRECTORY), visitor)

/**
 * The directory the passes of one engine write their reports and progress to.
 * @param info the running test.
 * @param engine the engine.
 * @param visitor the visitor, by default the one the running test visits as.
 * @returns the directory.
 */
export const engineDirectory = (info: TestInfo, engine: string, visitor?: Visitor): string =>
  path.join(sweepRoot(info, visitor), engine)

/**
 * The directory a pass keeps the items in whose story did not finish, until each has had its second load.
 * @param info the running test.
 * @param part the engine, pass and visitor; the visitor is by default the running test's.
 * @returns the directory, which exists once the pass has kept an item.
 */
export const setAsideDirectory = (info: TestInfo, part: Omit<ReportPart, 'shard'>): string =>
  path.join(engineDirectory(info, part.engine, part.visitor), 'set-aside', part.pass)

const parsedJson = (file: string): unknown => {
  try {
    return JSON.parse(readFileSync(file, 'utf8'))
  } catch {
    return undefined
  }
}

/**
 * Read a JSON file another pass wrote, as the shape that pass writes.
 * @param file the file to read.
 * @param isShape whether a parsed value has the shape.
 * @returns the parsed value, or undefined when it is absent, unreadable or of another shape.
 */
export const readJson = <Shape>(file: string, isShape: (value: unknown) => value is Shape): Shape | undefined => {
  const value: unknown = parsedJson(file)
  return isShape(value) ? value : undefined
}

/**
 * Write what a later part of the sweep reads.
 * @param file the file to write.
 * @param value the value.
 * @returns whether it was written.
 */
export const wasRecorded = (file: string, value: unknown): boolean => {
  try {
    writeJson(file, value)
    return true
  } catch {
    return false
  }
}

const hasArrays = (value: Readonly<Record<string, unknown>>, keys: readonly string[]): boolean =>
  keys.every((key: string): boolean => isArray(value[key]))

const hasNumbers = (value: Readonly<Record<string, unknown>>, keys: readonly string[]): boolean =>
  keys.every((key: string): boolean => typeof value[key] === 'number')

/**
 * Whether a parsed value is what discovery writes for the later passes.
 * @param value the parsed value.
 * @returns whether it carries every list a discovery has.
 */
export const isDiscovery = (value: unknown): value is Discovery =>
  isRecord(value) &&
  hasArrays(value, ['routes', 'stories', 'locations', 'samples']) &&
  isRecord(value['inputs']) &&
  hasArrays(value['inputs'], ['addresses', 'forms'])

/**
 * Whether a parsed value is what discovery writes for the summary.
 * @param value the parsed value.
 * @returns whether it carries every field a discovery report has.
 */
export const isDiscoveryReport = (value: unknown): value is DiscoveryReport =>
  isRecord(value) &&
  hasArrays(value, [
    'findings',
    'problems',
    'notes',
    'locations',
    'visitedRoutes',
    'foundRoutes',
    'answeredRoutes',
    'fragmentRoutes',
    'seededRoutes',
  ]) &&
  hasNumbers(value, ['places', 'elapsedMs']) &&
  isRecord(value['scope']) &&
  typeof value['scope']['isScoped'] === 'boolean' &&
  hasArrays(value['scope'], ['lines'])

/**
 * Whether a parsed value is what a shard of a pass writes for the summary.
 * @param value the parsed value.
 * @returns whether it carries every field a pass report has.
 */
export const isPassReport = (value: unknown): value is PassReport =>
  isRecord(value) &&
  typeof value['pass'] === 'string' &&
  typeof value['engine'] === 'string' &&
  isRecord(value['shard']) &&
  hasArrays(value, ['findings', 'used', 'declared', 'judgedRules', 'locations', 'notes', 'revealed']) &&
  hasNumbers(value, ['places', 'elapsedMs'])

/**
 * The file discovery writes for every later pass, in every engine.
 * @param info the running test.
 * @param visitor the visitor, by default the one the running test visits as.
 * @returns the file.
 */
export const discoveryFile = (info: TestInfo, visitor?: Visitor): string =>
  path.join(sweepRoot(info, visitor), 'discovered.json')

/**
 * The file discovery writes its findings and problems to, for the summary.
 * @param info the running test.
 * @param visitor the visitor, by default the one the running test visits as.
 * @returns the file.
 */
export const discoveryReportFile = (info: TestInfo, visitor?: Visitor): string =>
  path.join(sweepRoot(info, visitor), 'discovery.json')

/**
 * How a report file names one shard of a pass.
 * @param pass the pass.
 * @param shard the shard.
 * @returns the file's name.
 */
export const reportName = (pass: SweepPass, shard: Shard): string =>
  `${pass}-${String(shard.index + 1)}-of-${String(shard.count)}.json`

/** One part of a pass: the engine it ran in, the pass, the shard, and the visitor it visited as. */
export interface ReportPart {
  readonly engine: string
  readonly pass: SweepPass
  readonly shard: Shard
  readonly visitor?: Visitor
}

/**
 * The file one shard of a pass writes its report to.
 * @param info the running test.
 * @param part the engine, pass, shard and visitor; the visitor is by default the running test's.
 * @returns the file.
 */
export const reportFile = (info: TestInfo, part: ReportPart): string =>
  path.join(engineDirectory(info, part.engine, part.visitor), reportName(part.pass, part.shard))

/**
 * What the discovery of each visitor reported in this run, anonymous first.
 * @param info the running test.
 * @returns each visitor whose discovery left a report, with the report.
 */
export const discoveryReports = (info: TestInfo): readonly (readonly [Visitor, DiscoveryReport])[] =>
  (['anonymous', 'signed-in'] as const).flatMap(
    (visitor: Visitor): readonly (readonly [Visitor, DiscoveryReport])[] => {
      const report: DiscoveryReport | undefined = readJson(discoveryReportFile(info, visitor), isDiscoveryReport)
      return report === undefined ? [] : [[visitor, report]]
    },
  )

const signedInFinding = (finding: BrowserFinding): BrowserFinding => ({ ...finding, isSignedIn: true })

/**
 * The findings as the visitor that made them: a signed-in visit's findings say so, so a reader reproduces
 * them signed in.
 * @param findings the findings.
 * @param visitor the visitor that made them.
 * @returns the findings, marked when signed in.
 */
export const visitedAs = (findings: readonly BrowserFinding[], visitor: Visitor): readonly BrowserFinding[] =>
  visitor === 'anonymous'
    ? findings
    : findings.map((finding: BrowserFinding): BrowserFinding => signedInFinding(finding))

/**
 * What discovery recorded, failing the test when it recorded nothing.
 * @param info the running test.
 * @returns the discovery.
 */
export const readDiscovery = (info: TestInfo): Discovery => {
  const discovery: Discovery | undefined = readJson(discoveryFile(info), isDiscovery)
  expect(discovery, 'discovery did not record what to scan; its own test names the reason').toBeDefined()
  return discovery ?? NOTHING_DISCOVERED
}
