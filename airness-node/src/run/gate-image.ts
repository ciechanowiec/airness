// The deployable image of a node project: every Dockerfile of the member builds, with the node project's directory as
// it stands after the build as the context, so a member of a pnpm workspace reaches the lockfile it installs by, with
// no build argument and no service, and, for a member that serves an application, the image starts against services as
// a fresh deployment finds them and answers every probed path below 500. An application that answers is then asked for
// what no visitor may see, sent malformed requests, which it must refuse, and scanned for known mistakes, as
// `image-defects.ts` and `image-scan.ts` describe.
//
// Linting a Dockerfile proves nothing about the image it makes. A `COPY` of a directory that does not exist, a build
// that reads a secret it is never given, a configuration that leaves an empty production database without a schema, an
// origin set only in the stage that builds: each passes the linter and fails the first deployment. So the image is
// built and run as a deployment runs it. The services come from the member's own test wrapper, asked through a variable
// of the harness's own to start them empty and to describe them, so the container reaches them on a network they share;
// a member without a wrapper gets a run with no services of the harness's own, which still names and removes the
// container. The image runs as an unprivileged user, and it boots as a hardened deployment runs it: with a root
// filesystem it cannot write, no capability and no way to gain a privilege, so a path the application writes is one the
// image declares as a volume. Before an image is removed, the packages it holds are listed beside the gate's result,
// which is the only moment the image can be read, for the closing step's vulnerability check. Every image of a member's
// Dockerfile is removed afterwards, also when the gate is stopped. Before any image is built, the final stage of every
// Dockerfile of a Next.js application must copy the standalone output, or the module's third-party notices, from the
// build context, so the image ships the notices airness:shipped-packages copied there. A build that installs a harness
// not yet published gets it from the gate, as `image-registry.ts` describes, so an image is judged before a release.
import { readFileSync } from 'node:fs'
import path from 'node:path'
import type { OwnershipFailure } from '#src/browser/run-ownership'
import { type RunResult, tailOf } from '#src/exec'
import { isBrowserApp, isNextApp } from '#src/facets'
import { failed, type GateContext, type GateResult, notApplicable, passed } from '#src/gate-result'
import { isHarnessPackage } from '#src/harness-packages'
import { LOCKFILE, type Lockfile, type ResolvedPackage, readLockfile } from '#src/install/lockfile'
import { asRecord, parseJsonc } from '#src/json-shapes'
import { type Member, readText } from '#src/project'
import { workingTreeFiles } from '#src/working-tree'
import { memberDockerfiles } from './dockerfiles.js'
import { type CatalogueOutcome, catalogue, type ImageRun } from './image-catalogue.js'
import type { BeyondPages } from './image-defects.js'
import { type BootOutcome, type ImageMachine, SYSTEM_IMAGE_MACHINE, TRIVY_IMAGE_VARIABLE } from './image-machine.js'
import { type HarnessRegistry, routedDockerfile, SNAPSHOT_SUFFIX } from './image-registry.js'
import type { ScanRequest } from './image-scan.js'
import {
  NUCLEI_IMAGE_VARIABLE,
  NUCLEI_TEMPLATES_VARIABLE,
  type ScannerBuild,
  type ScannerPins,
  scannerBuild,
} from './image-scanner.js'
import {
  hasNotices,
  imageNoticesFindings,
  type NoticesLocation,
  noticesLocationOf,
  STANDALONE_DIRECTORY,
} from './shipped-licenses.js'

const TCP: string = '/tcp'
const ROOT_NAMES: ReadonlySet<string> = new Set<string>(['', 'root', '0'])

/** What the gate reads of the image's metadata: the user it runs as and the TCP ports it exposes. */
interface ImageMetadata {
  readonly user: string
  readonly ports: readonly number[]
}

/**
 * The image's metadata, read from what `docker image inspect` printed for its configuration.
 * @param printed the JSON of the image's `Config`.
 * @returns the user, empty when the image names none, and the TCP ports in the order the image lists them.
 */
const metadataOf = (printed: string): ImageMetadata => {
  const { User: user, ExposedPorts: ports }: Record<string, unknown> = asRecord(parseJsonc(printed.trim()).value)
  const exposed: Record<string, unknown> = asRecord(ports)
  return {
    user: typeof user === 'string' ? user.trim() : '',
    ports: Object.keys(exposed)
      .filter((port: string): boolean => port.endsWith(TCP))
      .map((port: string): number => Number(port.slice(0, -TCP.length))),
  }
}

/**
 * Why the image runs as root, if it does: it names no user, so it inherits root, or it names root by name or ID.
 * @param dockerfile the Dockerfile the image was built from.
 * @param user the user the image's configuration names, as `name`, `uid` or either with `:group`.
 * @returns the finding, none for an unprivileged user.
 */
const rootFindings = (dockerfile: string, user: string): readonly string[] => {
  const [name = '']: readonly string[] = user.split(':', 1)
  if (!ROOT_NAMES.has(name.trim())) {
    return []
  }
  const cause: string = user === '' ? 'neither its final stage nor its base image sets USER' : `it sets USER ${user}`
  return [
    `${dockerfile}: the image runs as root, because ${cause}; add USER with an unprivileged user ID, such as ` +
      'USER 10001:10001, to the final stage after the last step that needs root',
  ]
}

/**
 * The paths a boot asks: the declared origin's own path, then each a stack layer adds.
 * @param member the member.
 * @returns the paths, each once.
 */
const probePaths = (member: Member): readonly string[] => [
  ...new Set<string>([new URL(member.settings.serverUrl).pathname, ...member.settings.imageProbes]),
]

// An escape of a byte no character of UTF-8 begins with.
const UNDECODABLE: string = '%FF'
const PUBLIC_DIRECTORY: string = 'public/'

/**
 * What a boot asks once beside those paths. Next.js serves the addresses under `/_next/` and the files of `public`
 * itself, so a page that refuses a malformed request proves nothing of them.
 * @param member the member.
 * @returns the undecodable address, and the first file of `public` the member ships.
 */
const beyondPages = (member: Member): BeyondPages => {
  if (!isNextApp(member)) {
    return { undecodable: `/${UNDECODABLE}`, staticFile: undefined }
  }
  const file: string | undefined = workingTreeFiles(member.root).find(
    (shipped: string): boolean => shipped.startsWith(PUBLIC_DIRECTORY) && !shipped.includes('/.'),
  )
  return {
    undecodable: `/_next/${UNDECODABLE}`,
    staticFile:
      file === undefined
        ? undefined
        : `/${file
            .slice(PUBLIC_DIRECTORY.length)
            .split('/')
            .map((name: string): string => encodeURIComponent(name))
            .join('/')}`,
  }
}

/** The one port an image serves on, or why it cannot be booted on one. */
type ContainerPort = { readonly port: number } | { readonly problem: string }

const containerPortOf = (dockerfile: string, ports: readonly number[]): ContainerPort => {
  const [port] = ports
  if (port !== undefined && ports.length === 1) {
    return { port }
  }
  return {
    problem:
      ports.length === 0
        ? `${dockerfile}: the image of an application that serves exposes no TCP port; add EXPOSE with the port ` +
          'it listens on, which the image gate publishes'
        : `${dockerfile}: the image exposes the TCP ports ${ports.join(', ')}, so the port the application serves ` +
          'on is not stated; expose that one alone',
  }
}

const bootFindings = async (
  run: ImageRun,
  dockerfile: string,
  tag: string,
  ports: readonly number[],
): Promise<readonly string[]> => {
  const { machine, member } = run
  const port: ContainerPort = containerPortOf(dockerfile, ports)
  if ('problem' in port) {
    return [port.problem]
  }
  const outcome: BootOutcome = await machine.boot(member, {
    image: tag,
    containerPort: port.port,
    serverUrl: member.settings.serverUrl,
    serverUrlVariables: member.settings.serverUrlVariables,
    probes: probePaths(member),
    beyond: beyondPages(member),
    scan: run.scan,
  })
  if (outcome.verdict === undefined) {
    return [
      `${dockerfile}: the image could not be booted, because the test wrapper did not complete the boot ` +
        `(exit code ${String(outcome.result.code)}):`,
      ...tailOf(outcome.result.output),
    ]
  }
  return outcome.verdict.ok
    ? []
    : [
        `${dockerfile}: the image does not pass its boot against empty services:`,
        ...outcome.verdict.findings.map((finding: string): string => `  ${finding}`),
      ]
}

/** What judging one Dockerfile came back with: the findings, and the evidence written beside the result. */
type ImageOutcome = CatalogueOutcome

// The scanner of a booted application, by the image Airness pins, on which the one the scan runs is built.
const scannedWith = (run: ImageRun): readonly string[] => {
  const pins: ScannerPins | undefined = run.scan === undefined ? undefined : run.machine.scannerPins()
  return pins === undefined ? [] : [pins.engine]
}

const imageOutcome = async (run: ImageRun, dockerfile: string): Promise<ImageOutcome> => {
  const { machine, member } = run
  const tag: string = machine.tag()
  const built: RunResult = await machine.build(member, dockerfile, tag, run.registry)
  // Docker tags an image only once its build succeeded, so a failed build leaves nothing to remove.
  if (built.code !== 0) {
    return {
      findings: [
        `${dockerfile}: the image does not build from the node project's directory with no build argument and no ` +
          `service (docker build exited ${String(built.code)}):`,
        ...tailOf(built.output),
      ],
      evidence: [],
      tools: [],
    }
  }
  try {
    const listed: CatalogueOutcome = catalogue(run, dockerfile, tag)
    const inspected: RunResult = machine.metadata(tag)
    if (inspected.code !== 0) {
      return {
        findings: [
          ...listed.findings,
          `${dockerfile}: the built image could not be inspected: ${inspected.output.trim()}`,
        ],
        evidence: listed.evidence,
        tools: listed.tools,
      }
    }
    const metadata: ImageMetadata = metadataOf(inspected.stdout)
    const booted: readonly string[] = isBrowserApp(member)
      ? await bootFindings(run, dockerfile, tag, metadata.ports)
      : []
    return {
      findings: [...listed.findings, ...rootFindings(dockerfile, metadata.user), ...booted],
      evidence: listed.evidence,
      tools: [...listed.tools, ...scannedWith(run)],
    }
  } finally {
    machine.remove(tag)
  }
}

const judged = async (
  run: ImageRun,
  dockerfiles: readonly string[],
  isStopped: () => boolean,
): Promise<ImageOutcome> => {
  const [dockerfile, ...rest] = dockerfiles
  if (dockerfile === undefined) {
    return { findings: [], evidence: [], tools: [] }
  }
  if (isStopped()) {
    return { findings: [`${dockerfile}: not judged, because the gate was stopped`], evidence: [], tools: [] }
  }
  const outcome: ImageOutcome = await imageOutcome(run, dockerfile)
  const others: ImageOutcome = await judged(run, rest, isStopped)
  return {
    findings: [...outcome.findings, ...others.findings],
    evidence: [...outcome.evidence, ...others.evidence],
    tools: [...new Set<string>([...outcome.tools, ...others.tools])],
  }
}

// The verdict over every image built, carrying the evidence written for the images it could list.
const verdictOf = (member: Member, dockerfiles: readonly string[], outcome: ImageOutcome): GateResult => {
  const what: string = isBrowserApp(member) ? 'builds an image that boots against empty services' : 'builds'
  const verdict: GateResult =
    outcome.findings.length === 0
      ? passed(`every Dockerfile (${dockerfiles.join(', ')}) ${what}`)
      : failed(
          `an image of ${member.path} does not build, cannot be listed or does not pass its boot`,
          outcome.findings,
        )
  return {
    ...verdict,
    ...(outcome.evidence.length > 0 && { evidence: outcome.evidence }),
    ...(outcome.tools.length > 0 && { tools: outcome.tools }),
  }
}

const EMPTY_CONTEXT: GateContext = { evidenceDirectory: undefined }

// Whether an install of the node project, which an image makes by the project's lockfile, brings a harness that is not
// published, which the image can get from the gate alone.
const doesInstallSnapshot = (member: Member): boolean => {
  const lockfile: Lockfile | undefined = readLockfile(readText(path.join(member.projectRoot, LOCKFILE)) ?? '')
  return (lockfile?.packages ?? []).some(
    ({ name, version }: ResolvedPackage): boolean => isHarnessPackage(name) && version.endsWith(SNAPSHOT_SUFFIX),
  )
}

// A path relative to the build context with forward slashes, or undefined when it lies outside the context.
const contextPath = (context: string, target: string): string | undefined => {
  const relative: string = path.relative(context, target)
  return relative.startsWith('..') || path.isAbsolute(relative) ? undefined : relative.split(path.sep).join('/')
}

// Every Dockerfile of a Next.js application whose image would ship without the module's third-party notices. It reads
// the Dockerfiles alone. A gate run outside airness:node-gate knows no module, and a module that ships no third-party
// component has no notices.
const noticesFindings = (member: Member, context: GateContext, dockerfiles: readonly string[]): readonly string[] => {
  const location: NoticesLocation | undefined = noticesLocationOf(context.evidenceDirectory)
  if (location === undefined || !isNextApp(member) || !hasNotices(location)) {
    return []
  }
  const notices: string | undefined = contextPath(member.projectRoot, location.directory)
  const standalone: string =
    contextPath(member.projectRoot, path.join(member.root, '.next', STANDALONE_DIRECTORY)) ?? ''
  return dockerfiles.flatMap((dockerfile: string): readonly string[] =>
    imageNoticesFindings(dockerfile, readFileSync(path.join(member.root, dockerfile), 'utf8'), notices, standalone),
  )
}

/** The image booted applications are scanned with, or why there is none. */
type Scanner = { readonly id: string | undefined } | { readonly problem: readonly string[] }

// The scanner image, built in every run: an image already on the machine under its tag could be anybody's. A gate run
// outside airness:node-gate knows no pinned scanner and scans nothing, as it lists no packages; one run by it that is
// handed none is broken.
const scannerOf = async (machine: ImageMachine, member: Member, context: GateContext): Promise<Scanner> => {
  if (!isBrowserApp(member)) {
    return { id: undefined }
  }
  const pins: ScannerPins | undefined = machine.scannerPins()
  if (pins === undefined) {
    return context.evidenceDirectory === undefined
      ? { id: undefined }
      : {
          problem: [
            `the running application cannot be scanned, because ${NUCLEI_IMAGE_VARIABLE} and ` +
              `${NUCLEI_TEMPLATES_VARIABLE} name no scanner; run the gate through \`mvn verify -Pextended\`, which ` +
              'passes what Airness pins',
          ],
        }
  }
  const build: ScannerBuild = scannerBuild(pins)
  const built: RunResult = await machine.buildScanner(build)
  return built.code === 0
    ? { id: built.stdout.trim() }
    : {
        problem: [
          `the scanner of the running application could not be built (docker build exited ${String(built.code)}):`,
          ...tailOf(built.output),
        ],
      }
}

/** What serves an unpublished harness to the image builds, or why nothing does. */
type Served = { readonly registry: HarnessRegistry | undefined } | { readonly problem: readonly string[] }

// A registry for the builds that run a command while the member installs an unpublished harness: any command may be the
// one that installs it. A gate run outside airness:node-gate is handed no image to serve it from, and the packages are
// served to no such run anyway, so its builds find the packages a registry holds.
const registryOf = async (
  { machine, member, context }: Omit<ImageRun, 'registry' | 'scan'>,
  dockerfiles: readonly string[],
): Promise<Served> => {
  const isNeeded: boolean =
    doesInstallSnapshot(member) &&
    dockerfiles.some((dockerfile: string): boolean => {
      const text: string = readFileSync(path.join(member.root, dockerfile), 'utf8')
      return routedDockerfile(text) !== text
    })
  const scanner: string | undefined = machine.trivyImage()
  if (!isNeeded || (scanner === undefined && context.evidenceDirectory === undefined)) {
    return { registry: undefined }
  }
  const served: HarnessRegistry | OwnershipFailure =
    scanner === undefined
      ? { problem: `${TRIVY_IMAGE_VARIABLE} names no image to serve them from`, details: [] }
      : await machine.serveHarness(member, scanner)
  return 'problem' in served
    ? {
        problem: [
          `the images of ${member.path} cannot install the unpublished harness, because ${served.problem}`,
          ...served.details,
        ],
      }
    : { registry: served }
}

// Every image judged, each application scanned with the one scanner, without which none is built, and each build
// reaching the one registry of an unpublished harness.
const judgedWithTools = async (
  run: Omit<ImageRun, 'registry' | 'scan'>,
  dockerfiles: readonly string[],
  isStopped: () => boolean,
): Promise<ImageOutcome> => {
  const { machine, member, context } = run
  const scanner: Scanner = await scannerOf(machine, member, context)
  if ('problem' in scanner) {
    return { findings: scanner.problem, evidence: [], tools: [] }
  }
  const served: Served = await registryOf(run, dockerfiles)
  if ('problem' in served) {
    return { findings: served.problem, evidence: [], tools: [] }
  }
  const { id } = scanner
  const scan: ScanRequest | undefined =
    id === undefined ? undefined : { scanner: id, exemptions: member.settings.scanExemptions }
  try {
    return await judged({ ...run, scan, registry: served.registry }, dockerfiles, isStopped)
  } finally {
    served.registry?.close()
  }
}

/**
 * Build every Dockerfile of a member, list the packages of each image, and boot the image of one that serves an
 * application.
 * @param member the member.
 * @param context the gate's context, beside whose result the packages of every built image are written.
 * @param machine the machine, replaced only by tests.
 * @returns not applicable for a member without a Dockerfile; a failure, before any image is built, for a Next.js
 * application whose image would ship without the module's third-party notices; otherwise the verdict over every image,
 * listing the evidence it wrote.
 */
export const image = async (
  member: Member,
  context: GateContext = EMPTY_CONTEXT,
  machine: ImageMachine = SYSTEM_IMAGE_MACHINE,
): Promise<GateResult> => {
  const dockerfiles: readonly string[] = memberDockerfiles(member)
  if (dockerfiles.length === 0) {
    return notApplicable(`${member.path} holds no Dockerfile`)
  }
  const unnoticed: readonly string[] = noticesFindings(member, context, dockerfiles)
  if (unnoticed.length > 0) {
    return failed(`an image of ${member.path} would ship without the third-party notices`, unnoticed)
  }
  const outcome: ImageOutcome = await machine.holdStops(
    async (isStopped: () => boolean): Promise<ImageOutcome> =>
      await judgedWithTools({ machine, member, context }, dockerfiles, isStopped),
  )
  return verdictOf(member, dockerfiles, outcome)
}
