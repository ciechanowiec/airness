// The generated Payload artefacts must match the configuration that produces them: the gate regenerates the
// types, the admin import map and a database schema the project keeps with its own Payload CLI and fails on any
// drift.
import { type RunResult, runNode } from '@airness/node/exec'
import { failed, type GateResult, notApplicable, passed, withOutput } from '@airness/node/gate-result'
import { findGeneratedDrift, isTracked, type RegeneratedArtefact, readIfPresent } from '@airness/node/generated-drift'
import { memberBin } from '@airness/node/member-tools'
import type { ArtefactGenerator } from '@airness/node/settings'
import { analysisEnvironment, PAYLOAD_PACKAGE, type PayloadMember } from '#src/payload-member'
import { asFindings } from '#src/tool-findings'

/** Where `payload generate:db-schema` writes the Drizzle schema of a SQL adapter. */
const GENERATED_SCHEMA: string = 'src/payload-generated-schema.ts'

/** The files the Payload CLI generates in a member that keeps Payload's layout. */
const PAYLOAD_GENERATED_FILES: readonly string[] = [
  'src/payload-types.ts',
  GENERATED_SCHEMA,
  'src/app/(payload)/admin/importMap.js',
]

// A path with no glob syntax, which names one file a generator writes.
const GLOB_SYNTAX: RegExp = /[*?[\]{}!]/u

/** One Payload CLI generator, and the file whose presence decides whether the member uses it. */
interface Generator {
  readonly command: string
  readonly keptAs?: string
}

/**
 * The generators the Payload CLI runs, in order.
 *
 * The schema generator runs only for a member that keeps the schema: it is the one artefact a project opts
 * into, and only a SQL adapter can produce it, so regenerating it everywhere would write an untracked file
 * into every project that never asked for one and fail it for that.
 */
const GENERATORS: readonly Generator[] = [
  { command: 'generate:types' },
  { command: 'generate:importmap' },
  { command: 'generate:db-schema', keptAs: GENERATED_SCHEMA },
]

// A configuration import opens no socket, but a plugin might, and a hung import must end as a verdict.
const GENERATOR_TIMEOUT_MS: number = 300_000

const regenerate = (
  target: PayloadMember,
  cli: string,
  before: ReadonlyMap<string, string | undefined>,
): RunResult | undefined => {
  const applicable: readonly Generator[] = GENERATORS.filter(
    (generator: Generator): boolean => generator.keptAs === undefined || before.get(generator.keptAs) !== undefined,
  )
  for (const generator of applicable) {
    const result: RunResult = runNode('--no-deprecation', [cli, generator.command], {
      cwd: target.member.root,
      env: analysisEnvironment(target),
      timeoutMs: GENERATOR_TIMEOUT_MS,
    })
    if (result.code !== 0) {
      return result
    }
  }
  return undefined
}

// Payload's own files, and every single file the member declares as generated, such as an import map it moved,
// apart from one the member names with a command of its own, which the node layer's generated gate regenerates.
const targetsOf = (target: PayloadMember): readonly string[] => {
  const commanded: ReadonlySet<string> = new Set<string>(
    target.member.settings.generators.map((generator: ArtefactGenerator): string => generator.file),
  )
  return [
    ...new Set<string>([
      ...PAYLOAD_GENERATED_FILES,
      ...target.member.settings.generatedArtefacts.filter(
        (file: string): boolean => !(GLOB_SYNTAX.test(file) || commanded.has(file)),
      ),
    ]),
  ]
}

/**
 * Regenerate the Payload types, the admin import map and a kept database schema, then fail on any drift.
 * @param target the member being judged.
 * @returns the gate result.
 */
export const payloadGenerated = (target: PayloadMember): GateResult => {
  if (!target.isPayload) {
    return notApplicable('this member is no Payload application')
  }
  const cli: string | undefined = memberBin(target.member, PAYLOAD_PACKAGE)
  if (cli === undefined) {
    return failed('the Payload CLI could not be resolved from the member', [
      `${target.member.path}: "payload" is declared but not installed; run pnpm install`,
    ])
  }
  const root: string = target.member.root
  const targets: readonly string[] = targetsOf(target)
  // Read before the generators run, because they overwrite in place: this is the only moment the previous
  // bytes exist.
  const before: ReadonlyMap<string, string | undefined> = new Map(
    targets.map((file: string): readonly [string, string | undefined] => [file, readIfPresent(root, file)]),
  )
  const failure: RunResult | undefined = regenerate(target, cli, before)
  if (failure !== undefined) {
    return withOutput(
      failed('the Payload CLI could not regenerate the artefacts', asFindings(failure.output)),
      failure.output,
    )
  }
  const regenerated: readonly RegeneratedArtefact[] = targets.map(
    (file: string): RegeneratedArtefact => ({
      target: file,
      isTracked: isTracked(root, file),
      before: before.get(file),
      after: readIfPresent(root, file),
    }),
  )
  const drifted: readonly string[] = findGeneratedDrift(regenerated)
  return drifted.length > 0
    ? failed('the generated Payload artefacts drifted from the configuration', [
        ...drifted,
        'commit the regenerated files',
      ])
    : passed('the generated Payload artefacts match the configuration')
}
