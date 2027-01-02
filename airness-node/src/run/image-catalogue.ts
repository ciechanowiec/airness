// The packages a built image holds, listed while the image still exists and written beside the gate's result,
// where the closing step reads them: it looks every one up in the vulnerability database and holds the system
// packages to the image's base, whose newer release is the repair for one it ships vulnerable. The image gate
// removes every image it judges, so this is the only moment the image can be read.
//
// The list is Trivy's CycloneDX document, made by the scanner image Airness pins with no network and no
// vulnerability database: it names packages and judges nothing. Java archives are left out, because the ones an
// image ships are the Maven build's output, which the dependency scan already judges.
//
// Trivy names no Node.js and no Java an image installs from an archive, and splits the license an Alpine package
// declares into a list without its AND and OR. So the files of the image are read too, by a script the installed
// harness hands over, and each runtime it finds is run once to state its version. The closing step joins them.
import path from 'node:path'
import { type RunResult, tailOf } from '#src/exec'
import type { GateContext } from '#src/gate-result'
import { asRecord, parseJsonc } from '#src/json-shapes'
import { type Member, writeJson } from '#src/project'
import {
  CONTENTS_SCRIPT_VARIABLE,
  type ImageMachine,
  PACKAGES_SCRIPT_VARIABLE,
  TRIVY_IMAGE_VARIABLE,
} from './image-machine.js'
import type { HarnessRegistry } from './image-registry.js'
import type { ScanRequest } from './image-scan.js'

const EVIDENCE_CONTRACT: number = 2
const UNSAFE_NAME: RegExp = /[^A-Z0-9.]+/gi

/** One run of the image gate over one member: the machine it builds on, the member, and where it writes evidence. */
export interface ImageRun {
  readonly machine: ImageMachine
  readonly member: Member
  readonly context: GateContext
  /** How a booted application is scanned, undefined when the gate runs outside `mvn verify`. */
  readonly scan: ScanRequest | undefined
  /** What serves an unpublished harness to the builds, undefined when no build needs it. */
  readonly registry: HarnessRegistry | undefined
}

/** What listing the packages of one image came back with. */
export interface CatalogueOutcome {
  readonly findings: readonly string[]
  readonly evidence: readonly string[]
  /** The tools that ran as containers, each by its pinned image. */
  readonly tools: readonly string[]
}

const NOTHING: CatalogueOutcome = { findings: [], evidence: [], tools: [] }

/** A value the build hands over, or why the gate cannot go on without it. */
type Handed = { readonly value: string } | { readonly problem: readonly string[] }

/** What the image's own files say, or why they could not be read. */
type Contents =
  | { readonly contents: string; readonly versions: Readonly<Record<string, string>> }
  | { readonly problem: readonly string[] }

/**
 * The Dockerfile as the closing step reads it: relative to the node project's directory, in POSIX form.
 * @param member the member that holds the Dockerfile.
 * @param dockerfile the Dockerfile, relative to the member.
 * @returns the path from the node project's directory.
 */
const projectDockerfile = (member: Member, dockerfile: string): string =>
  path.posix.join(member.path.split(path.sep).join(path.posix.sep), dockerfile)

/**
 * The file the packages of one Dockerfile's image are written to, unique among a node project's members.
 * @param member the member that holds the Dockerfile.
 * @param dockerfile the Dockerfile, relative to the member.
 * @returns a plain file name, such as `image-web-Dockerfile.json`.
 */
const imageEvidenceName = (member: Member, dockerfile: string): string =>
  `image-${projectDockerfile(member, dockerfile).replaceAll(UNSAFE_NAME, '-')}.json`

const isCycloneDx = (text: string): boolean => {
  try {
    return asRecord(parseJsonc(text).value)['bomFormat'] === 'CycloneDX'
  } catch {
    return false
  }
}

const handedOver = (value: string | undefined, variable: string, refusal: string): Handed =>
  value === undefined || value.length === 0
    ? {
        problem: [
          `${refusal}, because ${variable} hands over nothing; run the gate through \`mvn verify -Pextended\`, ` +
            'which passes what Airness pins',
        ],
      }
    : { value }

const RUNTIME_LINE: RegExp = /^runtime\t[^\t\n]+\t(?<runtime>\/[^\t\n]+)$/gmu

// The files of the image, and the version of each runtime found among them, as the runtime itself states it. The
// closing step reads both, and refuses a runtime that printed no version.
const contentsOf = (machine: ImageMachine, dockerfile: string, tag: string, scanner: string): Contents => {
  const script: Handed = handedOver(
    machine.contentsScript(),
    CONTENTS_SCRIPT_VARIABLE,
    `${dockerfile}: the files of the image cannot be read`,
  )
  if ('problem' in script) {
    return script
  }
  const read: RunResult = machine.contents(tag, scanner, script.value)
  if (read.code !== 0) {
    return {
      problem: [
        `${dockerfile}: the files of the image could not be read (exit code ${String(read.code)}):`,
        ...tailOf(read.output),
      ],
    }
  }
  const runtimes: readonly string[] = [...read.stdout.matchAll(RUNTIME_LINE)].map(
    (line: RegExpMatchArray): string => line.groups?.['runtime'] ?? '',
  )
  return {
    contents: read.stdout,
    versions: Object.fromEntries(
      runtimes.map((runtime: string): readonly [string, string] => [
        runtime,
        machine.runtimeVersion(tag, runtime).stdout,
      ]),
    ),
  }
}

/**
 * List the packages of a built image and write them beside the gate's result.
 * @param run the gate's run: the machine the image was built on, the member, and the gate's context, without whose
 * result file nothing is listed, since nothing would read it.
 * @param dockerfile the Dockerfile, relative to the member.
 * @param tag the image the Dockerfile built.
 * @returns the findings of a list that could not be made, and the evidence file written.
 */
export const catalogue = (run: ImageRun, dockerfile: string, tag: string): CatalogueOutcome => {
  const { machine, member, context } = run
  if (context.evidenceDirectory === undefined) {
    return NOTHING
  }
  const refusal: string = `${dockerfile}: the packages of the image cannot be listed`
  const scanner: Handed = handedOver(machine.trivyImage(), TRIVY_IMAGE_VARIABLE, refusal)
  if ('problem' in scanner) {
    return { findings: scanner.problem, evidence: [], tools: [] }
  }
  const script: Handed = handedOver(machine.packagesScript(), PACKAGES_SCRIPT_VARIABLE, refusal)
  if ('problem' in script) {
    return { findings: script.problem, evidence: [], tools: [] }
  }
  const listed: RunResult = machine.catalogue(tag, scanner.value, script.value)
  if (listed.code !== 0 || !isCycloneDx(listed.stdout)) {
    return {
      findings: [
        `${dockerfile}: the packages of the image could not be listed (exit code ${String(listed.code)}):`,
        ...tailOf(listed.output),
      ],
      evidence: [],
      tools: [scanner.value],
    }
  }
  const read: Contents = contentsOf(machine, dockerfile, tag, scanner.value)
  if ('problem' in read) {
    return { findings: read.problem, evidence: [], tools: [scanner.value] }
  }
  const name: string = imageEvidenceName(member, dockerfile)
  writeJson(path.join(context.evidenceDirectory, name), {
    contract: EVIDENCE_CONTRACT,
    dockerfile: projectDockerfile(member, dockerfile),
    sbom: parseJsonc(listed.stdout).value,
    contents: read.contents,
    versions: read.versions,
  })
  return { findings: [], evidence: [name], tools: [scanner.value] }
}
