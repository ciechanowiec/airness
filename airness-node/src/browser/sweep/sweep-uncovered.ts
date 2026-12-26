// The notice discovery ends with: every inventory route nothing covers yet.
import { existsSync } from 'node:fs'
import type { TestInfo } from '@playwright/test'
import { uncoveredRoutes } from '#src/browser/routes/route-coverage'
import type { DeclaredRoute } from '#src/browser/routes/route-map'
import { SKIPPED_ROUTE_PREFIXES } from '#src/browser/scan/a11y'
import { completedScanRoutes } from '#src/browser/scan/scan-evidence'
import { projectDirectory, projectSettings } from '#src/project-settings'
import { seedAnswersOf, uncoveredNotice } from './sweep-seeds.js'
import { type DiscoveryReport, discoveryReportFile, isDiscoveryReport, origin, readJson } from './sweep-shared.js'
import { hasSignedInVisitor, type Visitor } from './sweep-visitors.js'

// Whether this visitor's discovery is the last one, after which every route the sweep reaches is known.
const isLastVisitor = (visitor: Visitor): boolean =>
  visitor === 'signed-in' || !hasSignedInVisitor(projectDirectory, existsSync)

/**
 * Say in the run log which inventory routes nothing covers yet, over both visitors' discoveries, once the last has
 * crawled. The summary judges the same question after every pass, when a scan a specification completed counts too.
 * @param declared the routes the inventory declares.
 * @param visitor whose discovery has just been recorded.
 * @param info the discovery test.
 */
export const noticeUncovered = (declared: readonly DeclaredRoute[], visitor: Visitor, info: TestInfo): void => {
  if (!isLastVisitor(visitor)) {
    return
  }
  const visitors: readonly Visitor[] = visitor === 'signed-in' ? ['anonymous', 'signed-in'] : ['anonymous']
  const visits: readonly (readonly [Visitor, DiscoveryReport])[] = visitors.flatMap((each: Visitor) => {
    const report: DiscoveryReport | undefined = readJson(discoveryReportFile(info, each), isDiscoveryReport)
    return report === undefined ? [] : [[each, report] as const]
  })
  const routesOf = (read: (report: DiscoveryReport) => readonly string[]): readonly string[] =>
    visits.flatMap(([, report]: readonly [Visitor, DiscoveryReport]): readonly string[] => read(report))
  const uncovered: readonly DeclaredRoute[] = uncoveredRoutes({
    declaredRoutes: declared,
    visitedRoutes: routesOf((report: DiscoveryReport): readonly string[] => report.visitedRoutes),
    answeredRoutes: routesOf((report: DiscoveryReport): readonly string[] => report.answeredRoutes),
    fragmentRoutes: routesOf((report: DiscoveryReport): readonly string[] => report.fragmentRoutes),
    completedRoutes: completedScanRoutes(info.project.outputDir, origin),
    skippedPrefixes: SKIPPED_ROUTE_PREFIXES,
    customSkippedPrefixes: projectSettings.accessibilityCustomSkipRoutes,
  })
  const answers: ReadonlyMap<string, readonly string[]> = seedAnswersOf(
    visits.map(([each, report]: readonly [Visitor, DiscoveryReport]) => ({
      visitor: each,
      seeded: report.seededRoutes,
    })),
  )
  const lines: readonly string[] = uncoveredNotice(
    uncovered.map((route: DeclaredRoute): string => route.route),
    answers,
  )
  for (const line of lines) {
    console.info(line)
  }
}
