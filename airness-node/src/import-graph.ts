// The import graph of a node project as dependency-cruiser reports it, the analyzer the architecture gate runs. The
// gate reads it to judge the project's modules, and a `delta` run follows it to the pages a change reaches.
import { isArray, isRecord } from './json-shapes.js'

/** One module of dependency-cruiser's JSON report, reduced to what the graph needs. */
interface CruisedModule {
  readonly source: string
  readonly dependencies: readonly unknown[]
}

const isCruisedModule = (value: unknown): value is CruisedModule =>
  isRecord(value) && typeof value['source'] === 'string' && isArray(value['dependencies'])

/**
 * The import graph in dependency-cruiser's JSON report, the analyzer the architecture gate runs.
 * @param report the parsed report.
 * @returns each module, relative to where the analyzer ran, and the modules it imports; or undefined
 *   when the value is not such a report.
 */
export const importGraphOf = (report: unknown): Readonly<Record<string, readonly string[]>> | undefined => {
  const modules: unknown = isRecord(report) ? report['modules'] : undefined
  if (!(isArray(modules) && modules.every((module: unknown): boolean => isCruisedModule(module)))) {
    return undefined
  }
  return Object.fromEntries(
    modules
      .filter((module: unknown): module is CruisedModule => isCruisedModule(module))
      .map((module: CruisedModule): readonly [string, readonly string[]] => [
        module.source,
        module.dependencies.flatMap((dependency: unknown): readonly string[] => {
          const resolved: unknown = isRecord(dependency) ? dependency['resolved'] : undefined
          return typeof resolved === 'string' ? [resolved] : []
        }),
      ]),
  )
}
