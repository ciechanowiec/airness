// The containers and networks a run creates, each labelled with the run that owns it. A run that is killed outright, by
// SIGKILL, a timeout or a machine that went to sleep, cannot remove them, so every run first removes those
// whose owner is gone: the pinned browser server, the services a test wrapper starts and their networks alike. Only the
// owner decides, never a name, so concurrent runs on one machine leave each other's alone.
import { hostname } from 'node:os'
import { type RunResult, run } from '#src/exec'

/** How the ownership checks run `ps` and `docker`, replaceable so their decisions can be measured. */
export type ProcessRunner = (command: string, commandArguments: readonly string[]) => RunResult

const runnerIn =
  (cwd: string): ProcessRunner =>
  (command: string, commandArguments: readonly string[]): RunResult =>
    run(command, commandArguments, { cwd })

/**
 * The run that created a container or a network, recorded on it. A later run removes it once this owner is gone.
 */
export interface RunOwner {
  readonly pid: number
  /** When the owner process started, as `ps` reports it, which a process that later reuses the PID does not share. */
  readonly started: string
  /** The machine the owner ran on: a PID means nothing on another machine sharing the Docker engine. */
  readonly host: string
}

/** The labels that record the owner of a container or a network. */
const OWNER_LABELS: Readonly<Record<keyof RunOwner, string>> = {
  pid: 'airness.owner.pid',
  started: 'airness.owner.started',
  host: 'airness.owner.host',
}

const LISTING_SEPARATOR: string = '|'

/**
 * The `docker` arguments that record an owner on the container or network they create.
 * @param owner the run creating it.
 * @returns one `--label` argument per field.
 */
export const ownerLabelArguments = (owner: RunOwner): readonly string[] => [
  `--label=${OWNER_LABELS.pid}=${String(owner.pid)}`,
  `--label=${OWNER_LABELS.started}=${owner.started}`,
  `--label=${OWNER_LABELS.host}=${owner.host}`,
]

/** What a run creates and a later run may have to remove. */
interface ResourceKind {
  readonly name: string
  /** The `docker` arguments that list every one of them. */
  readonly list: readonly string[]
  /** The field of the listing that holds its name. */
  readonly nameField: string
  readonly inspect: readonly string[]
  readonly remove: readonly string[]
  /** What Docker answers to a removal that another run is about to make possible, or is making itself. */
  readonly pending: string
}

const CONTAINERS: ResourceKind = {
  name: 'container',
  list: ['ps', '--all'],
  nameField: '{{.Names}}',
  inspect: ['container', 'inspect'],
  // A volume an image declares is created for its container alone, so it goes with the container.
  remove: ['rm', '--force', '--volumes'],
  // Docker refuses a second removal while the first is still under way, and lists the container until it ends.
  pending: 'is already in progress',
}

const NETWORKS: ResourceKind = {
  name: 'network',
  list: ['network', 'ls'],
  nameField: '{{.Name}}',
  inspect: ['network', 'inspect'],
  remove: ['network', 'rm'],
  // A container that another run is removing holds its network until that removal ends.
  pending: 'has active endpoints',
}

/** The `docker` arguments that list every one of a kind that records its owner, one per line. */
const ownedListingArguments = (kind: ResourceKind): readonly string[] => [
  ...kind.list,
  `--filter=label=${OWNER_LABELS.pid}`,
  `--format=${[
    kind.nameField,
    `{{.Label "${OWNER_LABELS.pid}"}}`,
    `{{.Label "${OWNER_LABELS.started}"}}`,
    `{{.Label "${OWNER_LABELS.host}"}}`,
  ].join(LISTING_SEPARATOR)}`,
]

/** One listed container or network, and its owner when the labels name one completely. */
interface Listed {
  readonly name: string
  readonly owner: RunOwner | undefined
}

const ownerOf = (pid: string, started: string, host: string): RunOwner | undefined =>
  started !== '' && host !== '' && /^[1-9]\d*$/u.test(pid) ? { pid: Number(pid), started, host } : undefined

/**
 * Read the listing `ownedListingArguments` produces.
 * @param listing what `docker` wrote.
 * @returns each listed entry.
 */
const readListing = (listing: string): readonly Listed[] =>
  listing
    .split('\n')
    .filter((line: string): boolean => line.trim() !== '')
    .map((line: string): Listed => {
      const [name = '', pid = '', started = '', host = '']: readonly string[] = line.split(LISTING_SEPARATOR)
      return {
        name: name.trim(),
        owner: ownerOf(pid.trim(), started.trim(), host.trim()),
      }
    })

/**
 * Whether a container or network was left behind by a run that no longer exists. Only one created on this machine
 * is judged, and its owner is gone when no process holds the PID or the one holding it started at another time.
 * @param owner the owner recorded on it.
 * @param host this machine's name.
 * @param running when the process now holding the owner's PID started, or undefined when none does.
 * @returns true when it may be removed.
 */
const isOrphaned = (owner: RunOwner, host: string, running: string | undefined): boolean =>
  running !== owner.started && owner.host === host

/** Why a run could not take ownership of the containers and networks it is about to create. */
export interface OwnershipFailure {
  readonly problem: string
  readonly details: readonly string[]
}

/**
 * Whether a claim failed.
 * @param claim what {@link claimOwnership} returned.
 * @returns true for a failure.
 */
export const isOwnershipFailure = (claim: RunOwner | OwnershipFailure): claim is OwnershipFailure => 'problem' in claim

// `ps` prints a start time in the zone and the language of the process that asks, and runs read each other's: a
// run its gate moved into another zone, as the tests gate moves the wrapper that starts its services into the test
// zone, read every other run's start as a different time and removed the containers of runs that were alive, and
// those runs removed its own. Every start is therefore read in one zone and one language, whoever reads it.
const START_READING: readonly string[] = ['TZ=UTC', 'LC_ALL=C']

// When a process started, as `ps` reports it; undefined when no process holds the PID.
const processStart = (execute: ProcessRunner, pid: number): string | undefined => {
  const result: RunResult = execute('env', [...START_READING, 'ps', '-o', 'lstart=', '-p', String(pid)])
  const started: string = result.output.trim().replaceAll(/\s+/gu, ' ')
  return started !== '' && result.code === 0 ? started : undefined
}

// Another run may remove the same one at the same moment, which is why a failed removal only counts while it is
// still there and nobody else is removing it.
const isStuck = (execute: ProcessRunner, kind: ResourceKind, name: string): boolean => {
  const removed: RunResult = execute('docker', [...kind.remove, name])
  return (
    removed.code !== 0 &&
    !removed.output.includes(kind.pending) &&
    execute('docker', [...kind.inspect, name]).code === 0
  )
}

const removeOrphans = (execute: ProcessRunner, kind: ResourceKind, host: string): OwnershipFailure | undefined => {
  const listed: RunResult = execute('docker', ownedListingArguments(kind))
  if (listed.code !== 0) {
    return {
      problem: `the ${kind.name}s earlier runs created could not be listed`,
      details: [listed.output],
    }
  }
  const stuck: readonly string[] = readListing(listed.output)
    .filter(
      ({ owner }: Listed): boolean => owner !== undefined && isOrphaned(owner, host, processStart(execute, owner.pid)),
    )
    .filter(({ name }: Listed): boolean => isStuck(execute, kind, name))
    .map(({ name }: Listed): string => name)
  return stuck.length === 0
    ? undefined
    : {
        problem: `a ${kind.name} left by a run that no longer exists could not be removed`,
        details: [`remove it with docker ${kind.remove.join(' ')}: ${stuck.join(', ')}`],
      }
}

/**
 * This process as the owner of the containers and networks it is about to create, once those of runs that are gone
 * have been removed: the containers first, since a network cannot be removed while one is attached to it.
 * @param cwd the directory `ps` and `docker` run in.
 * @param execute how `ps` and `docker` are run, replaced only by tests.
 * @returns the owner to record, or why it could not be established.
 */
export const claimOwnership = (cwd: string, execute: ProcessRunner = runnerIn(cwd)): RunOwner | OwnershipFailure => {
  const started: string | undefined = processStart(execute, process.pid)
  if (started === undefined) {
    return {
      problem: 'the run could not read its own start time, which marks the containers it starts',
      details: ['the harness reads it with `ps -o lstart= -p <pid>`; make `ps` available on the PATH'],
    }
  }
  const owner: RunOwner = { pid: process.pid, started, host: hostname() }
  return removeOrphans(execute, CONTAINERS, owner.host) ?? removeOrphans(execute, NETWORKS, owner.host) ?? owner
}
