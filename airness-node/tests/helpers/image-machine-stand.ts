// A stand-in for the machine the image gate builds, lists and boots images on, which records what the gate asked
// of it, and the member projects the image gate specs plant their Dockerfiles in.
import type { RunResult } from '@/exec.js'
import type { Member } from '@/project.js'
import type { BootRequest } from '@/run/image-boot.js'
import type { BootOutcome, ImageMachine } from '@/run/image-machine.js'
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
  /** What the machine did to images, in order: `catalogue <tag>` and `remove <tag>`. */
  readonly events: readonly string[]
}

interface MachineOptions {
  readonly build?: (dockerfile: string) => RunResult
  /** What inspecting the image prints, an unprivileged image exposing port 3000 unless a test says otherwise. */
  readonly configured?: RunResult
  readonly boot?: BootOutcome
  /** Whether a stop arrived before the gate began. */
  readonly stopped?: boolean
  /** The scanner image the machine names; the pinned one unless a test says it names none. */
  readonly scanner?: string | undefined
  readonly catalogue?: RunResult
}

export interface Machine {
  readonly machine: ImageMachine
  readonly recorded: Recorded
}

export const SCANNER: string = `aquasec/trivy:0.76.2@sha256:${'a'.repeat(64)}`

export const LISTED_DOCUMENT: Readonly<Record<string, unknown>> = {
  bomFormat: 'CycloneDX',
  specVersion: '1.7',
  components: [],
}

const LISTED: string = JSON.stringify(LISTED_DOCUMENT)

// What `docker image inspect` prints for the configuration of an image running as the user and exposing the ports.
export const configured = (user: string, exposed: string): string =>
  `{"User":${JSON.stringify(user)},"ExposedPorts":${exposed}}\n`

const BOOTED: BootOutcome = {
  verdict: { ok: true, findings: [] },
  result: answered(''),
}

/* eslint-disable functional/immutable-data -- the stand-in machine records what the gate built, booted and removed, which is what the tests read */
export const stand = (options: MachineOptions = {}): Machine => {
  const recorded: { built: string[]; removed: string[]; boots: BootRequest[]; events: string[] } = {
    built: [],
    removed: [],
    boots: [],
    events: [],
  }
  const machine: ImageMachine = {
    tag: (): string => `airness-image-${String(recorded.built.length)}:verification`,
    build: async (_member: Member, dockerfile: string, tag: string): Promise<RunResult> => {
      recorded.built.push(`${dockerfile}=${tag}`)
      await Promise.resolve()
      return options.build?.(dockerfile) ?? answered('built')
    },
    metadata: (): RunResult => options.configured ?? answered(configured('1000:1000', '{"3000/tcp":{}}')),
    remove: (tag: string): void => {
      recorded.removed.push(tag)
      recorded.events.push(`remove ${tag}`)
    },
    scannerImage: (): string | undefined => ('scanner' in options ? options.scanner : SCANNER),
    catalogue: (tag: string, scanner: string): RunResult => {
      recorded.events.push(`catalogue ${tag} with ${scanner}`)
      return options.catalogue ?? answered(LISTED)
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
