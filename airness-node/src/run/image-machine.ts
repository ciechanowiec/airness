// The machine the image gate and the boot under the wrapper run on: Docker, the member's wrapper and the stop
// signals. The decisions they take are measured in gate-image.ts and image-boot.ts against stand-ins; what these
// bindings do is proven by the integration suite against a real daemon.

import { randomBytes } from 'node:crypto'
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { freePorts } from '#src/browser/browser-origin'
import {
  claimOwnership,
  isOwnershipFailure,
  type OwnershipFailure,
  ownerLabelArguments,
  type RunOwner,
} from '#src/browser/run-ownership'
import { type RunResult, run, runStreaming, tailOf } from '#src/exec'
import { asRecord, isArray } from '#src/json-shapes'
import { pause, subscribeToStops } from '#src/process-tree'
import type { Member } from '#src/project'
import { streamApp } from './app-process.js'
import type { BootRequest, BootRuntime, BootVerdict } from './image-boot.js'
import {
  ANSWERING_SCRIPT,
  CONFIGURATION_SECRET,
  type HarnessRegistry,
  IGNORED_CONFIGURATION,
  REGISTRY_CONFIGURATION,
  REGISTRY_HOST,
  REGISTRY_PORT,
  routedDockerfile,
  SERVED_DIRECTORY,
  SERVED_SEPARATOR,
  type ServedFiles,
  servedFiles,
} from './image-registry.js'
import { askOnce } from './image-request.js'
import { pinsOf, type ScannerBuild, type ScannerPins } from './image-scanner.js'
import { IMAGE_VERIFICATION_ON, IMAGE_VERIFICATION_VARIABLE } from './services-description.js'

/** What one boot under the wrapper came back with. */
export interface BootOutcome {
  /** The verdict the boot wrote, undefined when it never wrote one because the wrapper did not complete it. */
  readonly verdict: BootVerdict | undefined
  readonly result: RunResult
}

/** What the gate does to the machine, replaceable so its decisions can be measured without Docker. */
export interface ImageMachine {
  /** A tag of this run's own for the image of one Dockerfile. */
  readonly tag: () => string
  /**
   * Build the image of one Dockerfile of the member, with the node project's directory as the build context, and with
   * the registry of an unpublished harness within its reach when there is one.
   */
  readonly build: (
    member: Member,
    dockerfile: string,
    tag: string,
    registry: HarnessRegistry | undefined,
  ) => Promise<RunResult>
  /**
   * Serve the packages of the unpublished harness the member installs to every image build of this run, from a container
   * of the scanner image; or why they cannot be served.
   */
  readonly serveHarness: (member: Member, scanner: string) => Promise<HarnessRegistry | OwnershipFailure>
  /** What `docker image inspect` prints for the image's configuration, its user and exposed ports among it, as JSON. */
  readonly metadata: (tag: string) => RunResult
  readonly remove: (tag: string) => void
  /** The Trivy image the installed harness pins, undefined when the gate runs outside `mvn verify`. */
  readonly trivyImage: () => string | undefined
  /** The script that lists an image's packages, undefined when the gate runs outside `mvn verify`. */
  readonly packagesScript: () => string | undefined
  /** Trivy's CycloneDX list of the packages the image holds, which the script prints on standard output. */
  readonly catalogue: (tag: string, scanner: string, script: string) => RunResult
  /** The script that reads an image's files, undefined when the gate runs outside `mvn verify`. */
  readonly contentsScript: () => string | undefined
  /** What the script printed over the image's files, exported from a container that never starts. */
  readonly contents: (tag: string, scanner: string, script: string) => RunResult
  /** What a runtime the image holds prints for its version, run in the image with no network. */
  readonly runtimeVersion: (tag: string, runtime: string) => RunResult
  /** The scanner the installed harness pins, undefined when the gate runs outside `mvn verify`. */
  readonly scannerPins: () => ScannerPins | undefined
  /** Build the image a booted application is scanned with, from Docker's cache where it can, and print its ID. */
  readonly buildScanner: (build: ScannerBuild) => Promise<RunResult>
  /** Boot the image inside the member's wrapper, or inside an empty services run of the harness's own. */
  readonly boot: (member: Member, request: BootRequest) => Promise<BootOutcome>
  /**
   * Run the body while holding every stop signal back until it is done, so the images it judged are removed before
   * the process ends with the signal; the body is told once one arrived, so it starts nothing further.
   */
  readonly holdStops: <T>(body: (isStopped: () => boolean) => Promise<T>) => Promise<T>
}

/** The variable through which `airness:node-gate` names the scanner image the installed harness pins. */
export const TRIVY_IMAGE_VARIABLE: string = 'AIRNESS_TRIVY_IMAGE'

/** The variable through which `airness:node-gate` hands over the script that lists an image's packages. */
export const PACKAGES_SCRIPT_VARIABLE: string = 'AIRNESS_IMAGE_PACKAGES_SCRIPT'

/** The variable through which `airness:node-gate` hands over the script that reads an image's files. */
export const CONTENTS_SCRIPT_VARIABLE: string = 'AIRNESS_IMAGE_CONTENTS_SCRIPT'

const TAG_BYTES: number = 6
const PREFIX: string = '[image]'
const CATALOGUE_TIMEOUT_MS: number = 600_000
const VERSION_TIMEOUT_MS: number = 120_000

const versionArguments = (name: string): readonly string[] => [
  'run',
  '--rm',
  '--init',
  `--name=${name}`,
  '--cap-drop=ALL',
  '--security-opt=no-new-privileges',
  '--network=none',
  '--read-only',
  '--memory=512m',
  '--pids-limit=256',
  '--env=NODE_OPTIONS=',
  '--env=_JAVA_OPTIONS=',
  '--env=JAVA_TOOL_OPTIONS=',
  '--env=JDK_JAVA_OPTIONS=',
]

// The image reaches the scanner on its standard input, saved to a file of this run first, so no directory of the
// host is mounted into the container, which runs with no network, no capability and no way to gain privileges.
const CATALOGUE_SCRIPT: string =
  'docker save --output "$1" "$2" && docker run --rm --interactive --cap-drop=ALL ' +
  '--security-opt=no-new-privileges --network none --entrypoint sh "$3" -c "$4" < "$1"'

// The files of the image reach the scanner's container the same way, exported from a container of the image that is
// created, never started, and removed. An image that names no command needs one to be created, which nothing runs.
const CONTENTS_SCRIPT: string =
  'container=$(docker create "$2" /airness) && docker export --output "$1" "$container" && ' +
  'docker run --rm --interactive --cap-drop=ALL --security-opt=no-new-privileges --network none ' +
  '--entrypoint sh "$3" -c "$4" < "$1"; status=$?; ' +
  '[ -z "$container" ] || docker rm --force --volumes "$container" > /dev/null; exit "$status"'

// The harness's own entry points, each named by its literal specifier, which the dead-code gate follows.
const bootScript = (): string => fileURLToPath(import.meta.resolve('#harness/run/image-boot-main'))
const emptyServicesScript = (): string => fileURLToPath(import.meta.resolve('#harness/run/image-services-main'))

// The member as its boot runs: under its own wrapper, or, when it declares none, under a services run of the
// harness's own that starts nothing, so the container is named, networked and removed the same way.
const bootMember = (member: Member): Member =>
  member.settings.testWrapper.length > 0
    ? member
    : {
        ...member,
        settings: { ...member.settings, testWrapper: [process.execPath, emptyServicesScript()] },
      }

const verdictAt = (file: string): BootVerdict | undefined => {
  try {
    const record: Record<string, unknown> = asRecord(JSON.parse(readFileSync(file, 'utf8')))
    const { ok, findings } = record
    return typeof ok === 'boolean' && isArray(findings) && findings.every((line) => typeof line === 'string')
      ? { ok, findings }
      : undefined
  } catch {
    return undefined
  }
}

// Each line Docker and the wrapper print as they work, without the blank ones a plain build progress separates its
// steps with.
const report = (line: string): void => {
  if (line.trim().length > 0) {
    console.info(`${PREFIX} ${line}`)
  }
}

// The Dockerfile a build reads in place of the member's, and what the build needs to reach the registry. Docker reads the
// ignore file beside the Dockerfile it is given, and without one the ignore file of the context.
const routedArguments = (
  context: string,
  dockerfile: string,
  directory: string,
  registry: HarnessRegistry,
): readonly string[] => {
  const routed: string = path.join(directory, 'Dockerfile')
  const config: string = path.join(directory, 'npmrc')
  const ignored: string | undefined = [`${dockerfile}.dockerignore`, path.join(context, '.dockerignore')].find(
    (file: string): boolean => existsSync(file),
  )
  const patterns: string = ignored === undefined ? '' : readFileSync(ignored, 'utf8')
  writeFileSync(routed, routedDockerfile(readFileSync(dockerfile, 'utf8')))
  writeFileSync(config, REGISTRY_CONFIGURATION)
  writeFileSync(`${routed}.dockerignore`, `${patterns}\n${IGNORED_CONFIGURATION}\n`)
  return [
    '--file',
    routed,
    `--add-host=${REGISTRY_HOST}:${registry.address}`,
    `--secret=id=${CONFIGURATION_SECRET},src=${config}`,
  ]
}

const harnessFilesOf = async (member: Member): Promise<ServedFiles | OwnershipFailure> => {
  try {
    const files: ServedFiles = await servedFiles(member.projectRoot)
    return files.size > 0
      ? files
      : { problem: 'the registry the .npmrc of the node project names holds no SNAPSHOT of the harness', details: [] }
  } catch (error: unknown) {
    return { problem: 'the harness packages could not be read', details: [`| ${String(error)}`] }
  }
}

// The packages are copied into the container before it starts, so no directory of the host is mounted into it, and no
// port of it is published. It answers itself once before any build asks it, and its address is printed last. The
// scanner image is one every run has anyway, and its BusyBox listens and answers.
const REGISTRY_SCRIPT: string =
  'name="$1"; files="$2"; asked="$3"; shift 3; docker create --name "$name" "$@" > /dev/null && ' +
  'docker cp "$files/." "$name:/" > /dev/null && docker start "$name" > /dev/null && ' +
  'docker exec "$name" sh -c \'for _ in $(seq 50); do wget -q -O /dev/null "$1" && exit 0; sleep 0.2; done; exit 1\' ' +
  'sh "$asked" && docker inspect --format \'{{(index .NetworkSettings.Networks "bridge").IPAddress}}\' "$name"'

const startedRegistry = (name: string, owner: RunOwner, files: ServedFiles, scanner: string): RunResult => {
  const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-registry-'))
  try {
    mkdirSync(path.join(directory, SERVED_DIRECTORY))
    writeFileSync(path.join(directory, 'answer.sh'), ANSWERING_SCRIPT)
    for (const [file, content] of files) {
      writeFileSync(path.join(directory, SERVED_DIRECTORY, file), content)
    }
    const [asked = '']: readonly string[] = [...files.keys()]
    const listening: readonly string[] = ['-lk', '-p', String(REGISTRY_PORT), '-e', 'sh', '/answer.sh']
    return run(
      'sh',
      [
        '-c',
        REGISTRY_SCRIPT,
        'sh',
        name,
        directory,
        `http://127.0.0.1:${String(REGISTRY_PORT)}/${asked.replaceAll(SERVED_SEPARATOR, '/')}`,
        ...ownerLabelArguments(owner),
        '--init',
        '--network=bridge',
        '--cap-drop=ALL',
        '--security-opt=no-new-privileges',
        '--memory=256m',
        '--pids-limit=128',
        '--entrypoint=nc',
        scanner,
        ...listening,
      ],
      // The image may still have to be pulled, as it is for the listing.
      { cwd: process.cwd(), timeoutMs: CATALOGUE_TIMEOUT_MS },
    )
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}

/** The machine itself. */
export const SYSTEM_IMAGE_MACHINE: ImageMachine = {
  tag: (): string => `airness-image-${randomBytes(TAG_BYTES).toString('hex')}:verification`,
  // The context is the node project's directory, which holds the lockfile and the workspace file a member of a pnpm
  // workspace installs by; for the project itself it is the member's own directory.
  build: async (
    member: Member,
    dockerfile: string,
    tag: string,
    registry: HarnessRegistry | undefined,
  ): Promise<RunResult> => {
    const file: string = path.join(member.path, dockerfile)
    const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-image-'))
    try {
      const source: readonly string[] =
        registry === undefined
          ? ['--file', file]
          : routedArguments(member.projectRoot, path.join(member.projectRoot, file), directory, registry)
      return await runStreaming('docker', ['build', '--progress=plain', ...source, '--tag', tag, '.'], {
        cwd: member.projectRoot,
        onLine: report,
      })
    } finally {
      rmSync(directory, { recursive: true, force: true })
    }
  },
  serveHarness: async (member: Member, scanner: string): Promise<HarnessRegistry | OwnershipFailure> => {
    const files: ServedFiles | OwnershipFailure = await harnessFilesOf(member)
    if ('problem' in files) {
      return files
    }
    const owner: RunOwner | OwnershipFailure = claimOwnership(process.cwd())
    if (isOwnershipFailure(owner)) {
      return owner
    }
    const name: string = `airness-registry-${randomBytes(TAG_BYTES).toString('hex')}`
    const close = (): void => {
      run('docker', ['rm', '--force', '--volumes', name], { cwd: process.cwd() })
    }
    const started: RunResult = startedRegistry(name, owner, files, scanner)
    const address: string = started.stdout.trim()
    if (started.code === 0 && address.length > 0) {
      return { address, close }
    }
    close()
    return { problem: 'the container that serves the harness packages did not start', details: tailOf(started.output) }
  },
  metadata: (tag: string): RunResult =>
    run('docker', ['image', 'inspect', '--format', '{{json .Config}}', tag], { cwd: process.cwd() }),
  remove: (tag: string): void => {
    const removed: RunResult = run('docker', ['image', 'rm', '--force', tag], { cwd: process.cwd() })
    if (removed.code !== 0) {
      console.error(`${PREFIX} the image ${tag} could not be removed: ${removed.output.trim()}`)
    }
  },
  trivyImage: (): string | undefined => process.env[TRIVY_IMAGE_VARIABLE],
  packagesScript: (): string | undefined => process.env[PACKAGES_SCRIPT_VARIABLE],
  catalogue: (tag: string, scanner: string, script: string): RunResult => {
    const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-image-'))
    try {
      return run('sh', ['-c', CATALOGUE_SCRIPT, 'sh', path.join(directory, 'image.tar'), tag, scanner, script], {
        cwd: process.cwd(),
        timeoutMs: CATALOGUE_TIMEOUT_MS,
      })
    } finally {
      rmSync(directory, { recursive: true, force: true })
    }
  },
  contentsScript: (): string | undefined => process.env[CONTENTS_SCRIPT_VARIABLE],
  contents: (tag: string, scanner: string, script: string): RunResult => {
    const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-image-'))
    try {
      return run('sh', ['-c', CONTENTS_SCRIPT, 'sh', path.join(directory, 'files.tar'), tag, scanner, script], {
        cwd: process.cwd(),
        timeoutMs: CATALOGUE_TIMEOUT_MS,
      })
    } finally {
      rmSync(directory, { recursive: true, force: true })
    }
  },
  // Nobody may have reviewed what the image holds, so the run has no network, writes nothing and is held to a share of the
  // machine, and its container is removed even when the run is given up. The options an image sets for its application,
  // which can load code of the application's, are emptied.
  runtimeVersion: (tag: string, runtime: string): RunResult => {
    const name: string = `airness-runtime-${randomBytes(TAG_BYTES).toString('hex')}`
    try {
      return run('docker', [...versionArguments(name), '--entrypoint', runtime, tag, '--version'], {
        cwd: process.cwd(),
        timeoutMs: VERSION_TIMEOUT_MS,
      })
    } finally {
      run('docker', ['rm', '--force', '--volumes', name], { cwd: process.cwd() })
    }
  },
  scannerPins: (): ScannerPins | undefined => pinsOf(process.env),
  buildScanner: async (build: ScannerBuild): Promise<RunResult> => {
    const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-nuclei-'))
    try {
      for (const [name, text] of Object.entries(build.files)) {
        writeFileSync(path.join(directory, name), text)
      }
      const built: RunResult = await runStreaming(
        'docker',
        ['build', '--progress=plain', '--provenance=false', '--tag', build.tag, directory],
        { cwd: directory, onLine: report },
      )
      // The scan runs the image by its ID, since anything on the machine can move a tag. Provenance would give every
      // build another ID, and the build of a parallel run would take this one's image away.
      return built.code === 0
        ? run('docker', ['image', 'inspect', '--format', '{{.Id}}', build.tag], { cwd: directory })
        : built
    } finally {
      rmSync(directory, { recursive: true, force: true })
    }
  },
  boot: async (member: Member, request: BootRequest): Promise<BootOutcome> => {
    const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-image-'))
    try {
      const verdictFile: string = path.join(directory, 'verdict.json')
      const result: RunResult = await streamApp(
        bootMember(member),
        [bootScript(), verdictFile, JSON.stringify(request)],
        { cwd: member.root, env: { [IMAGE_VERIFICATION_VARIABLE]: IMAGE_VERIFICATION_ON }, onLine: report },
      )
      return { verdict: verdictAt(verdictFile), result }
    } finally {
      rmSync(directory, { recursive: true, force: true })
    }
  },
  holdStops: async <T>(body: (isStopped: () => boolean) => Promise<T>): Promise<T> => {
    const received: NodeJS.Signals[] = []
    const unsubscribe: () => void = subscribeToStops((signal: NodeJS.Signals): void => {
      // eslint-disable-next-line functional/immutable-data -- the first stop is kept until the images are removed
      received.push(signal)
    })
    try {
      return await body((): boolean => received.length > 0)
    } finally {
      unsubscribe()
      const [signal] = received
      if (signal !== undefined) {
        process.kill(process.pid, signal)
      }
    }
  },
}

/** The machine a boot under the wrapper runs on. */
export const SYSTEM_BOOT_RUNTIME: BootRuntime = {
  docker: (commandArguments: readonly string[], environment: Readonly<Record<string, string>> = {}): RunResult =>
    run('docker', commandArguments, { cwd: process.cwd(), env: environment }),
  probe: askOnce,
  read: askOnce,
  freePort: async (): Promise<number> => {
    const [port = 0] = await freePorts(1)
    return port
  },
  pause,
  now: (): number => performance.now(),
  environment: process.env,
}
