// What the machine gave the browser sweep while it ran, which the run prints when the suite ends, so the log of
// a run on any machine shows whether its browser servers, its memory or neither held the sweep back: a server
// busy at a whole processor is the limit of the workers it serves, and a machine that ran low on free memory or
// swapped ran as many workers as it could hold, or more. A server's container also holds the browsers it
// started, so the server itself is measured by the processor time its own process has used, between readings.

const BYTES_PER_GIBIBYTE: number = 1_073_741_824
const KIBIBYTE: number = 1024
const PERCENT: number = 100

/** What one browser server used, as one reading saw it. */
export interface ServerUse {
  /** The processor time the server's own process has used since it started, in seconds, when it was read. */
  readonly cpuSeconds: number | undefined
  /** What its container, the server and its browsers, held. */
  readonly memoryBytes: number
}

/** The memory of the machine the run starts on, where it reports it. */
export interface MachineMemory {
  readonly availableBytes: number
  readonly swapUsedBytes: number
}

/** One reading of the browser servers, by container name, and of the machine, taken at `atMs`. */
export interface CapacitySample {
  readonly atMs: number
  readonly servers: Readonly<Record<string, ServerUse>>
  readonly machine: MachineMemory | undefined
}

/** What the readings of one run add up to. */
export interface CapacityPeaks {
  readonly samples: number
  /** How busy each server was across the intervals between readings that both saw its process. */
  readonly servers: Readonly<
    Record<
      string,
      {
        /** The processor time and wall time of every such interval, in seconds. */
        readonly cpuSeconds: number
        readonly wallSeconds: number
        /** The busiest interval, where 100 is one whole processor. */
        readonly highestPercent: number
        /** The last reading of the server's process, which the next interval starts from. */
        readonly last: { readonly cpuSeconds: number; readonly atMs: number } | undefined
      }
    >
  >
  /** The most the servers' containers held at once. */
  readonly browserMemoryBytes: number
  readonly lowestAvailableBytes: number | undefined
  readonly highestSwapUsedBytes: number | undefined
}

/** How busy one server was, as the readings add it up. */
type ServerLoad = CapacityPeaks['servers'][string]

/** Readings of no moment at all. */
export const NO_PEAKS: CapacityPeaks = {
  samples: 0,
  servers: {},
  browserMemoryBytes: 0,
  lowestAvailableBytes: undefined,
  highestSwapUsedBytes: undefined,
}

/** The `docker` arguments that list the processes of a server's container with the processor time each used. */
export const dockerTopArguments = (name: string): readonly string[] => ['top', name, '-o', 'pid,time,args']

const SECONDS_PER_MINUTE: number = 60
const SECONDS_PER_DAY: number = 86_400

// `ps` writes processor time as [[days-]hours:]minutes:seconds.
const secondsOfTime = (time: string): number | undefined => {
  const parts: RegExpExecArray | null = /^(?:(\d+)-)?(?:(\d+):)?(\d+):(\d+)$/u.exec(time)
  if (parts === null) {
    return undefined
  }
  const [, days = 0, hours = 0, minutes, seconds]: readonly (string | number | undefined)[] = parts
  return (
    Number(days) * SECONDS_PER_DAY +
    (Number(hours) * SECONDS_PER_MINUTE + Number(minutes)) * SECONDS_PER_MINUTE +
    Number(seconds)
  )
}

// The server's own command line. The container's init process names `run-server` as well, ahead of the script.
const SERVER_COMMAND: string = 'cli.js run-server '

/**
 * Read the processor time of the server's own process from what `dockerTopArguments` reports.
 * @param output what `docker` wrote.
 * @returns the seconds, or undefined when no process of the container is the server.
 */
export const serverSecondsOf = (output: string): number | undefined => {
  const server: string | undefined = output.split('\n').find((line: string): boolean => line.includes(SERVER_COMMAND))
  const time: string | undefined = /^\s*\d+\s+(\S+)\s/u.exec(server ?? '')?.[1]
  return time === undefined ? undefined : secondsOfTime(time)
}

/** The `docker` arguments that read what the named containers use, one tab-separated line each. */
export const dockerStatsArguments = (names: readonly string[]): readonly string[] => [
  'stats',
  '--no-stream',
  '--format',
  '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}',
  ...names,
]

// Docker writes memory in binary units, each a kibibyte times the one before.
const BINARY_UNITS: readonly string[] = ['B', 'KiB', 'MiB', 'GiB', 'TiB']

const bytesOf = (amount: string): number | undefined => {
  const [, value, unit]: readonly (string | undefined)[] = /^([\d.]+)\s*([A-Za-z]+)$/u.exec(amount.trim()) ?? []
  const power: number = BINARY_UNITS.indexOf(unit ?? '')
  return value === undefined || power === -1 ? undefined : Number(value) * KIBIBYTE ** power
}

/**
 * Read the memory each container held from what `dockerStatsArguments` reports.
 * @param output what `docker` wrote.
 * @returns each container's memory, by name, leaving out a line it cannot read.
 */
export const containerMemoryOf = (output: string): Readonly<Record<string, number>> =>
  Object.fromEntries(
    output.split('\n').flatMap((line: string): readonly (readonly [string, number])[] => {
      // The name, the processor use and the memory held, before the slash that precedes the limit.
      const [, name, memory]: readonly (string | undefined)[] = /^([^\t]+)\t[^\t]*\t([^/]+)\//u.exec(line) ?? []
      const memoryBytes: number | undefined = bytesOf(memory ?? '')
      return name === undefined || name === '' || memoryBytes === undefined ? [] : [[name, memoryBytes]]
    }),
  )

const meminfoBytes = (meminfo: string, field: string): number | undefined => {
  const kibibytes: string | undefined = new RegExp(String.raw`^${field}:\s+(\d+)\s+kB$`, 'mu').exec(meminfo)?.[1]
  return kibibytes === undefined ? undefined : Number(kibibytes) * KIBIBYTE
}

/**
 * Read the free memory and the swap in use from the text of `/proc/meminfo`.
 * @param meminfo the text, or undefined where the machine has none.
 * @returns the memory, or undefined when the text does not report it.
 */
export const machineMemoryOf = (meminfo: string | undefined): MachineMemory | undefined => {
  const available: number | undefined = meminfoBytes(meminfo ?? '', 'MemAvailable')
  const swapTotal: number | undefined = meminfoBytes(meminfo ?? '', 'SwapTotal')
  const swapFree: number | undefined = meminfoBytes(meminfo ?? '', 'SwapFree')
  return available === undefined || swapTotal === undefined || swapFree === undefined
    ? undefined
    : { availableBytes: available, swapUsedBytes: swapTotal - swapFree }
}

const lower = (current: number | undefined, next: number | undefined): number | undefined =>
  current === undefined ? next : Math.min(current, next ?? current)

const higher = (current: number | undefined, next: number | undefined): number | undefined =>
  current === undefined ? next : Math.max(current, next ?? current)

const NO_LOAD: ServerLoad = { cpuSeconds: 0, wallSeconds: 0, highestPercent: 0, last: undefined }

const MILLISECONDS_PER_SECOND: number = 1000

// One server's load with one more reading: the interval since the last reading of its process, when both saw it
// and the process used no less time than before, which a restarted process would.
const loadWith = (load: ServerLoad, use: ServerUse, atMs: number): ServerLoad => {
  if (use.cpuSeconds === undefined) {
    return { ...load, last: undefined }
  }
  const last: { readonly cpuSeconds: number; readonly atMs: number } = { cpuSeconds: use.cpuSeconds, atMs }
  const cpu: number = use.cpuSeconds - (load.last?.cpuSeconds ?? use.cpuSeconds)
  const wall: number = (atMs - (load.last?.atMs ?? atMs)) / MILLISECONDS_PER_SECOND
  return cpu < 0 || wall <= 0
    ? { ...load, last }
    : {
        cpuSeconds: load.cpuSeconds + cpu,
        wallSeconds: load.wallSeconds + wall,
        highestPercent: Math.max(load.highestPercent, (cpu / wall) * PERCENT),
        last,
      }
}

/**
 * Add one reading to what a run's readings add up to.
 * @param peaks the readings so far.
 * @param sample the next one.
 * @returns the readings with it.
 */
const withSample = (peaks: CapacityPeaks, sample: CapacitySample): CapacityPeaks => ({
  samples: peaks.samples + 1,
  servers: {
    ...peaks.servers,
    ...Object.fromEntries(
      Object.entries(sample.servers).map(([name, use]: readonly [string, ServerUse]): readonly [string, ServerLoad] => [
        name,
        loadWith(peaks.servers[name] ?? NO_LOAD, use, sample.atMs),
      ]),
    ),
  },
  browserMemoryBytes: Math.max(
    peaks.browserMemoryBytes,
    Object.values(sample.servers).reduce((total: number, use: ServerUse): number => total + use.memoryBytes, 0),
  ),
  lowestAvailableBytes: lower(peaks.lowestAvailableBytes, sample.machine?.availableBytes),
  highestSwapUsedBytes: higher(peaks.highestSwapUsedBytes, sample.machine?.swapUsedBytes),
})

const gibibytes = (bytes: number): string => `${(bytes / BYTES_PER_GIBIBYTE).toFixed(1)} GiB`

const percents = (values: readonly number[]): string =>
  values.map((value: number): string => `${String(Math.round(value))}%`).join(', ')

/**
 * What a run's readings say, in the order its servers were named.
 * @param peaks the readings.
 * @param names the containers of the servers.
 * @returns the text the run prints, or undefined when nothing was read.
 */
export const capacityReport = (peaks: CapacityPeaks, names: readonly string[]): string | undefined => {
  const loads: readonly ServerLoad[] = names.flatMap((name: string): readonly ServerLoad[] => {
    const load: ServerLoad | undefined = peaks.servers[name]
    return load === undefined || load.wallSeconds === 0 ? [] : [load]
  })
  if (peaks.samples === 0) {
    return undefined
  }
  const machine: string =
    peaks.lowestAvailableBytes === undefined
      ? ''
      : `; this machine had ${gibibytes(peaks.lowestAvailableBytes)} free at the least and ` +
        `${gibibytes(peaks.highestSwapUsedBytes ?? 0)} of swap in use at the most`
  const servers: string =
    loads.length === 0
      ? 'the browser servers could not be measured'
      : `the browser servers used ${percents(loads.map((load: ServerLoad): number => (load.cpuSeconds / load.wallSeconds) * PERCENT))} ` +
        `of a processor on average and ${percents(loads.map((load: ServerLoad): number => load.highestPercent))} at ` +
        `the most, where ${String(PERCENT)}% is one whole processor`
  return (
    `capacity over ${String(peaks.samples)} readings: ${servers}; the browsers and their servers held ` +
    `${gibibytes(peaks.browserMemoryBytes)} at the most${machine}`
  )
}

/**
 * Read the browser servers and the machine until the signal is aborted.
 * @param peaks the readings so far.
 * @param signal aborted when the suite ends.
 * @param read one reading.
 * @param wait the pause between two readings, which the abort cuts short.
 * @returns what the readings add up to.
 */
export const watchCapacity = async (
  peaks: CapacityPeaks,
  signal: AbortSignal,
  read: () => Promise<CapacitySample>,
  wait: (signal: AbortSignal) => Promise<void>,
): Promise<CapacityPeaks> => {
  if (signal.aborted) {
    return peaks
  }
  const next: CapacityPeaks = withSample(peaks, await read())
  await wait(signal)
  return await watchCapacity(next, signal, read, wait)
}
