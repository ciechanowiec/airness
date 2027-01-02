// A stand-in for the machine the image gate builds, lists and boots images on, which records what the gate asked
// of it, and the member projects the image gate specs plant their Dockerfiles in.
import type { OwnershipFailure } from '@/browser/run-ownership.js'
import type { RunResult } from '@/exec.js'
import type { Member } from '@/project.js'
import type { BootRequest } from '@/run/image-boot.js'
import type { BootOutcome, ImageMachine } from '@/run/image-machine.js'
import type { HarnessRegistry } from '@/run/image-registry.js'
import type { ScannerBuild, ScannerPins } from '@/run/image-scanner.js'
import { removeProject, temporaryProject } from './temporary-project.js'

export const answered = (stdout: string, code: number = 0): RunResult => ({
  code,
  output: stdout,
  stdout,
})

interface Recorded {
  readonly built: readonly string[]
  readonly removed: readonly string[]
  readonly boots: readonly BootRequest[]
  /** What the machine did to images, in order: `catalogue <tag>` and `remove <tag>`, and when it served the harness. */
  readonly events: readonly string[]
}

interface MachineOptions {
  readonly build?: (dockerfile: string) => RunResult
  /** What inspecting the image prints, an unprivileged image exposing port 3000 unless a test says otherwise. */
  readonly configured?: RunResult
  readonly boot?: BootOutcome
  /** Whether a stop arrived before the gate began. */
  readonly stopped?: boolean
  /** The Trivy image the machine names; the pinned one unless a test says it names none. */
  readonly trivy?: string | undefined
  /** The script that lists packages; one of the harness's unless a test says there is none. */
  readonly packagesScript?: string | undefined
  readonly catalogue?: RunResult
  /** The script that reads the files of the image; one of the harness's unless a test says there is none. */
  readonly contentsScript?: string | undefined
  /** What reading the files of the image printed: no runtime and no license unless a test says otherwise. */
  readonly contents?: RunResult
  /** What a runtime of the image prints for its version. */
  readonly version?: (runtime: string) => RunResult
  /** The scanner the machine names; the pinned one unless a test says it names none. */
  readonly nuclei?: ScannerPins | undefined
  /** What building the scanner of booted applications came back with. */
  readonly scannerBuilt?: RunResult
  /** Why the packages of an unpublished harness cannot be served; they are unless a test says so. */
  readonly unserved?: OwnershipFailure
}

export interface Machine {
  readonly machine: ImageMachine
  readonly recorded: Recorded
}

export const TRIVY: string = `aquasec/trivy:0.76.2@sha256:${'a'.repeat(64)}`

export const LISTED_DOCUMENT: Readonly<Record<string, unknown>> = {
  bomFormat: 'CycloneDX',
  specVersion: '1.7',
  components: [],
}

export const NUCLEI: ScannerPins = {
  engine: `projectdiscovery/nuclei:v3.11.1@sha256:${'b'.repeat(64)}`,
  templates: 'd'.repeat(40),
}

/** The ID of the scanner image the machine builds. */
export const SCANNER_ID: string = `sha256:${'c'.repeat(64)}`

const LISTED: string = JSON.stringify(LISTED_DOCUMENT)

// What `docker image inspect` prints for the configuration of an image running as the user and exposing the ports.
export const configured = (user: string, exposed: string): string =>
  `{"User":${JSON.stringify(user)},"ExposedPorts":${exposed}}\n`

const BOOTED: BootOutcome = {
  verdict: { ok: true, findings: [] },
  result: answered(''),
}

/* eslint-disable functional/immutable-data -- the stand-in machine records what the gate built, booted and removed, which is what the tests read */
interface Recording {
  readonly built: string[]
  readonly removed: string[]
  readonly boots: BootRequest[]
  readonly events: string[]
}

const served =
  (events: string[], unserved: OwnershipFailure | undefined): ImageMachine['serveHarness'] =>
  async (_member: Member, scanner: string): Promise<HarnessRegistry | OwnershipFailure> => {
    await Promise.resolve()
    events.push(`serve from ${scanner}`)
    const close = (): void => {
      events.push('close the registry')
    }
    return unserved ?? { address: 'the-registry', close }
  }

export const stand = (options: MachineOptions = {}): Machine => {
  const recorded: Recording = { built: [], removed: [], boots: [], events: [] }
  const machine: ImageMachine = {
    tag: (): string => `airness-image-${String(recorded.built.length)}:verification`,
    build: async (
      _member: Member,
      dockerfile: string,
      tag: string,
      registry: HarnessRegistry | undefined,
    ): Promise<RunResult> => {
      const source: string = registry === undefined ? '' : ` from ${registry.address}`
      recorded.built.push(`${dockerfile}=${tag}${source}`)
      await Promise.resolve()
      return options.build?.(dockerfile) ?? answered('built')
    },
    serveHarness: served(recorded.events, options.unserved),
    metadata: (): RunResult => options.configured ?? answered(configured('1000:1000', '{"3000/tcp":{}}')),
    remove: (tag: string): void => {
      recorded.removed.push(tag)
      recorded.events.push(`remove ${tag}`)
    },
    trivyImage: (): string | undefined => ('trivy' in options ? options.trivy : TRIVY),
    packagesScript: (): string | undefined =>
      'packagesScript' in options ? options.packagesScript : 'list the packages',
    catalogue: (tag: string, scanner: string, script: string): RunResult => {
      recorded.events.push(`catalogue ${tag} with ${scanner} to ${script}`)
      return options.catalogue ?? answered(LISTED)
    },
    contentsScript: (): string | undefined => ('contentsScript' in options ? options.contentsScript : 'read the files'),
    contents: (): RunResult => options.contents ?? answered(''),
    runtimeVersion: (_tag: string, runtime: string): RunResult => options.version?.(runtime) ?? answered(''),
    scannerPins: (): ScannerPins | undefined => ('nuclei' in options ? options.nuclei : NUCLEI),
    buildScanner: async (build: ScannerBuild): Promise<RunResult> => {
      recorded.events.push(`scanner ${build.tag}`)
      await Promise.resolve()
      return options.scannerBuilt ?? answered(`${SCANNER_ID}\n`)
    },
    boot: async (_member: Member, request: BootRequest): Promise<BootOutcome> => {
      recorded.boots.push(request)
      await Promise.resolve()
      return options.boot ?? BOOTED
    },
    holdStops: async <T>(body: (isStopped: () => boolean) => Promise<T>): Promise<T> =>
      await body((): boolean => options.stopped === true),
  }
  return { machine, recorded }
}
/* eslint-enable functional/immutable-data -- the tests below only read what the stand-in recorded */

export const withProject = async (
  files: Readonly<Record<string, string>>,
  body: (root: string) => Promise<void>,
): Promise<void> => {
  const root: string = temporaryProject(files)
  try {
    await body(root)
  } finally {
    removeProject(root)
  }
}

export const DOCKERFILE: string = 'FROM node:26-alpine\nEXPOSE 3000\n'
