// Every generated file the project names with the command that produces it matches what the command produces now.
//
// A file a tool generates and the project commits, such as an API client generated from an OpenAPI description,
// GraphQL types or a list of routes, still compiles when the tool's inputs change and nobody reruns it: the new
// field the description gained is simply missing from the client. Declaring the file under `generatedArtefacts`
// exempts it from every rule, so the gate holds it to its generator instead: it reads the file, runs the command,
// and fails when the result differs from the committed bytes or when git does not track the file. The regenerated
// bytes stay in place, so committing them is the repair.
import { clockedEnvironment } from '#src/browser/clock-environment'
import { type RunResult, run } from '#src/exec'
import { failed, type GateResult, notApplicable, passed, withOutput } from '#src/gate-result'
import { findGeneratedDrift, isTracked, type RegeneratedArtefact, readIfPresent } from '#src/generated-drift'
import type { Member } from '#src/project'
import type { ArtefactGenerator } from '#src/settings'
import { isolatedGitEnvironment } from './git-isolation.js'

// A path with glob syntax names files no single command is known to write.
const GLOB_SYNTAX: RegExp = /[*?[\]{}!]/u

// A generator reads a description and writes a file, but one may fetch or hang, and a hung one must end as a verdict.
const GENERATOR_TIMEOUT_MS: number = 300_000

const OUTPUT_LINES: number = 20

// A command that names node runs the Node the harness pins, as every gate does, rather than whichever the PATH finds.
const NODE: string = 'node'

// Runs each generator in turn and returns the first that failed, if one did.
const regenerate = (member: Member, generators: readonly ArtefactGenerator[]): RunResult | undefined => {
  for (const generator of generators) {
    const [command = '', ...commandArguments] = generator.command
    const result: RunResult = run(command === NODE ? process.execPath : command, commandArguments, {
      cwd: member.root,
      env: { ...clockedEnvironment(member, '--no-deprecation'), ...isolatedGitEnvironment(member.root) },
      timeoutMs: GENERATOR_TIMEOUT_MS,
    })
    if (result.code !== 0) {
      return result
    }
  }
  return undefined
}

/**
 * Regenerate every generated file the member names with a command, and fail on any drift.
 * @param member the member being judged.
 * @returns the gate result.
 */
export const generated = (member: Member): GateResult => {
  const generators: readonly ArtefactGenerator[] = member.settings.generators
  if (generators.length === 0) {
    return notApplicable(`${member.path} names no generated file with the command that produces it`)
  }
  const patterns: readonly ArtefactGenerator[] = generators.filter((generator: ArtefactGenerator): boolean =>
    GLOB_SYNTAX.test(generator.file),
  )
  if (patterns.length > 0) {
    return failed(
      'a generated artefact with a command names a pattern',
      patterns.map(
        (generator: ArtefactGenerator): string =>
          `${generator.file}: name the one file the command writes, and declare each further file on its own`,
      ),
    )
  }
  // Read before the generators run, because they overwrite in place: this is the only moment the previous bytes
  // exist.
  const before: ReadonlyMap<string, string | undefined> = new Map(
    generators.map((generator: ArtefactGenerator): readonly [string, string | undefined] => [
      generator.file,
      readIfPresent(member.root, generator.file),
    ]),
  )
  const failure: RunResult | undefined = regenerate(member, generators)
  if (failure !== undefined) {
    return withOutput(
      failed('a generator failed', failure.output.trim().split('\n').slice(-OUTPUT_LINES)),
      failure.output,
    )
  }
  const drifted: readonly string[] = findGeneratedDrift(
    generators.map(
      (generator: ArtefactGenerator): RegeneratedArtefact => ({
        target: generator.file,
        isTracked: isTracked(member.root, generator.file),
        before: before.get(generator.file),
        after: readIfPresent(member.root, generator.file),
      }),
    ),
  )
  return drifted.length > 0
    ? failed('a generated file drifted from what its command produces', [...drifted, 'commit the regenerated files'])
    : passed('every generated file matches what its command produces')
}
