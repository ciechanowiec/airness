// Module architecture: no cycle, no unresolvable import, no production import of a spec, of test code or of a
// development-only dependency, under the shipped dependency-cruiser contract; and, where the member has them,
// the Next.js application layer and the declared pure-logic floor, rendered on top of it outside the tree, with the
// application's routes directory under `src` where that layer is drawn; no production stylesheet that loads a
// development-only dependency; and no directory under a source root that holds more authored script files than one
// directory covers.
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { fromRun, type RunResult, runNode } from '#src/exec'
import { isNextApp } from '#src/facets'
import { failed, type GateResult, passed, withOutput } from '#src/gate-result'
import { CLOUDFRONT_RUNTIME, rolesFor } from '#src/javascript-runtimes'
import { parseJsonc } from '#src/json-shapes'
import { harnessDirectory, type Member, resolveTool, writeJson } from '#src/project'
import { allowedJavaScriptFiles, memberFiles } from '#src/source-selection'
import { presentWorkingTreeFiles } from '#src/working-tree'
import { type ArchitectureRule, layerRules, misplacedRouteDirectoryFindings } from './architecture-layers.js'
import { oversizedDirectoryFindings } from './directory-size.js'
import { importGraphOf } from './import-graph.js'
import { developmentStylesheetImports } from './stylesheet-dependencies.js'

// Every source root that exists: a cycle through `tests` or `scripts` is still a cycle, and the analyzer
// refuses a directory it cannot open.
const presentSourceRoots = (member: Member): readonly string[] =>
  member.settings.sourceRoots.filter((root: string): boolean => existsSync(path.join(member.root, root)))

/** The member's modules hold to the shipped architecture contract. */
const cruise = (member: Member, options: readonly string[]): RunResult => {
  const roots: readonly string[] = presentSourceRoots(member)
  if (roots.length === 0) {
    return { code: 0, output: '', stdout: '{"modules":[]}' }
  }
  const shipped: string = path.join(harnessDirectory(), 'configs', 'dependency-cruiser.json')
  const rules: readonly ArchitectureRule[] = layerRules(
    isNextApp(member),
    member.settings.pureLogicRoots,
    member.settings.sourceRoots,
    allowedJavaScriptFiles(
      presentWorkingTreeFiles(member.root),
      rolesFor(member.settings.javascriptRuntimes, CLOUDFRONT_RUNTIME),
      member.siblingPaths,
    ),
  )
  // Every production root carries the test-code rule, so the contract is always rendered, even when it adds
  // nothing to the shipped configuration it extends.
  const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-arch-'))
  try {
    const config: string = path.join(directory, 'dependency-cruiser.json')
    writeJson(config, { extends: shipped, forbidden: rules })
    return runNode(
      resolveTool('dependency-cruiser', 'depcruise'),
      [...roots, '--no-progress', '--config', config, ...options],
      { cwd: member.root },
    )
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}

const cruised = (member: Member): GateResult =>
  presentSourceRoots(member).length === 0
    ? passed('the member holds no source directory to cruise')
    : fromRun(cruise(member, []), 'the module architecture holds', 'the module architecture contract is broken')

/**
 * The member's modules hold to the shipped architecture contract, a Next.js member's routes sit under `src`, no
 * production stylesheet loads a development-only dependency, and no directory under a source root outgrows the area
 * it covers.
 */
export const architecture = (member: Member): GateResult => {
  const files: readonly string[] = memberFiles(presentWorkingTreeFiles(member.root), member.siblingPaths)
  const breaches: readonly (readonly [string, readonly string[]])[] = [
    ['the Next.js routes sit outside src', misplacedRouteDirectoryFindings(isNextApp(member), files)],
    [
      'a production stylesheet loads a development-only dependency',
      developmentStylesheetImports({
        files,
        read: (file: string): string => readFileSync(path.join(member.root, file), 'utf8'),
        manifest: member.packageJson,
        sourceRoots: member.settings.sourceRoots,
        generatedArtefacts: member.settings.generatedArtefacts,
      }),
    ],
    [
      'a directory holds more source files than one area',
      oversizedDirectoryFindings(files, member.settings.sourceRoots, [
        ...member.settings.generatedArtefacts,
        ...member.settings.productionEntries,
      ]),
    ],
  ]
  const result: GateResult = cruised(member)
  const broken: readonly (readonly [string, readonly string[]])[] = breaches.filter(
    ([, findings]: readonly [string, readonly string[]]): boolean => findings.length > 0,
  )
  const first: readonly [string, readonly string[]] | undefined = broken[0]
  if (first === undefined) {
    return result
  }
  return withOutput(
    failed(first[0], [
      ...broken.flatMap(([, findings]: readonly [string, readonly string[]]): readonly string[] => findings),
      ...(result.ok ? [] : result.findings),
    ]),
    result.output ?? '',
  )
}

/** Read the architecture analyzer's graph; malformed output or a failed analyzer is never an empty graph. */
export const importGraph = (member: Member): Readonly<Record<string, readonly string[]>> | GateResult => {
  const result: RunResult = cruise(member, ['--output-type', 'json'])
  const graph: Readonly<Record<string, readonly string[]>> | undefined = importGraphOf(parseJsonc(result.stdout).value)
  return graph !== undefined && result.code === 0
    ? graph
    : failed('the import graph could not be read', [result.output])
}
