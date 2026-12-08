import { describe, expect, it } from 'vitest'
import {
  type CapacityPeaks,
  type CapacitySample,
  capacityReport,
  containerMemoryOf,
  dockerStatsArguments,
  dockerTopArguments,
  machineMemoryOf,
  NO_PEAKS,
  serverSecondsOf,
  watchCapacity,
} from '@/browser/capacity-report'

const GIB: number = 1024 ** 3
const MIB: number = 1024 ** 2

// What `docker top` lists for a server container whose server process has used `time`.
const top = (time: string): string =>
  'PID   TIME   COMMAND\n' +
  '1765  00:00:00  /sbin/docker-init -- sh -c exec node "$0" run-server "$@" /airness/playwright-core/cli.js\n' +
  `1797  ${time}  node /airness/playwright-core/cli.js run-server --port=58759 --host=0.0.0.0 --path=/1cd5\n` +
  '6115  00:09:17  /ms-playwright/chromium_headless_shell-1255/chrome-headless-shell --disable-field-trial\n'

describe('the readings of the browser servers', () => {
  it('asks Docker once for the memory of every named server, one tab-separated line each', () => {
    expect(dockerStatsArguments(['airness-browsers-4100', 'airness-browsers-4101'])).toEqual([
      'stats',
      '--no-stream',
      '--format',
      '{{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}',
      'airness-browsers-4100',
      'airness-browsers-4101',
    ])
  })

  it('reads the memory of each container in the binary units Docker writes', () => {
    expect(
      containerMemoryOf(
        'airness-browsers-4100\t104.52%\t1.5GiB / 31.28GiB\n' + 'airness-browsers-4101\t3.10%\t512MiB / 31.28GiB\n',
      ),
    ).toEqual({
      'airness-browsers-4100': 1.5 * GIB,
      'airness-browsers-4101': 512 * MIB,
    })
  })

  it('leaves out a line it cannot read, and reads nothing from no output', () => {
    expect([
      containerMemoryOf('airness-browsers-4100\t--\t-- / --\nerror response from daemon\n'),
      containerMemoryOf(''),
    ]).toEqual([{}, {}])
  })

  it('asks Docker for the processor time of each process of a server container', () => {
    expect(dockerTopArguments('airness-browsers-4100')).toEqual(['top', 'airness-browsers-4100', '-o', 'pid,time,args'])
  })

  it('reads the processor time of the server process alone, beside the browsers it started', () => {
    expect(
      [top('00:00:29'), top('01:02:03'), top('2-00:00:01'), top('29')].map((output: string): number | undefined =>
        serverSecondsOf(output),
      ),
    ).toEqual([29, 3723, 172_801, undefined])
  })

  it('reads no time where the container runs no server', () => {
    expect([serverSecondsOf(''), serverSecondsOf('PID TIME COMMAND\n1 00:00:01 sleep 60\n')]).toEqual([
      undefined,
      undefined,
    ])
  })
})

const MEMINFO: string = [
  'MemTotal:       15728640 kB',
  'MemAvailable:    6291456 kB',
  'SwapTotal:      16777216 kB',
  'SwapFree:       15728640 kB',
].join('\n')

describe('the memory of the machine a run starts on', () => {
  it('reads the memory free and the swap in use', () => {
    expect(machineMemoryOf(MEMINFO)).toEqual({ availableBytes: 6 * GIB, swapUsedBytes: GIB })
  })

  it('reads nothing where the machine reports no free memory or swap', () => {
    expect([machineMemoryOf(undefined), machineMemoryOf('MemTotal: 15728640 kB')]).toEqual([undefined, undefined])
  })
})

// A reading at `seconds` into the run, with each server's processor time so far.
const sample = (
  seconds: number,
  servers: Readonly<Record<string, number | undefined>>,
  machine?: { readonly free: number; readonly swap: number },
): CapacitySample => ({
  atMs: seconds * 1000,
  servers: Object.fromEntries(
    Object.entries(servers).map(([name, cpuSeconds]: readonly [string, number | undefined]) => [
      name,
      { cpuSeconds, memoryBytes: 2 * GIB },
    ]),
  ),
  machine: machine === undefined ? undefined : { availableBytes: machine.free, swapUsedBytes: machine.swap },
})

// What the watch over a suite adds up from the readings, the suite ending with the last of them.
const across = async (samples: readonly CapacitySample[]): Promise<CapacityPeaks> => {
  const watching: AbortController = new AbortController()
  const readings: ArrayIterator<[number, CapacitySample]> = samples.entries()
  return await watchCapacity(
    NO_PEAKS,
    watching.signal,
    async (): Promise<CapacitySample> => {
      const [index, reading]: [number, CapacitySample] = readings.next().value ?? [samples.length, sample(0, {})]
      if (index >= samples.length - 1) {
        watching.abort()
      }
      await Promise.resolve()
      return reading
    },
    async (): Promise<void> => {
      await Promise.resolve()
    },
  )
}

describe('what the readings of a run add up to', () => {
  it('measures each server by the processor time it used between readings, and keeps its busiest interval', async () => {
    const peaks: CapacityPeaks = await across([
      sample(0, { a: 100, b: 10 }),
      sample(10, { a: 108, b: 12 }),
      sample(20, { a: 120, b: 13 }),
    ])
    expect(
      [peaks.servers['a'], peaks.servers['b']].map((load) => [
        load?.cpuSeconds,
        load?.wallSeconds,
        load?.highestPercent,
      ]),
    ).toEqual([
      [20, 20, 120],
      [3, 20, 20],
    ])
  })

  it('counts no interval that a reading without the server, or a restarted server, breaks', async () => {
    const peaks: CapacityPeaks = await across([
      sample(0, { a: 100 }),
      sample(10, { a: undefined }),
      sample(20, { a: 110 }),
      sample(30, { a: 5 }),
      sample(40, { a: 10 }),
    ])
    expect([peaks.servers['a']?.cpuSeconds, peaks.servers['a']?.wallSeconds]).toEqual([5, 10])
  })

  it('keeps the most the containers held at once, the least memory free and the most swap in use', async () => {
    const peaks: CapacityPeaks = await across([
      sample(0, { a: 1, b: 1 }, { free: 6 * GIB, swap: 0 }),
      sample(10, { a: 2 }, { free: 4 * GIB, swap: GIB }),
      sample(20, {}, { free: 8 * GIB, swap: 0 }),
    ])
    expect([peaks.browserMemoryBytes, peaks.lowestAvailableBytes, peaks.highestSwapUsedBytes]).toEqual([
      4 * GIB,
      4 * GIB,
      GIB,
    ])
  })

  it('says what the servers used, in the order they were started, and what the machine had left', async () => {
    const peaks: CapacityPeaks = await across([
      sample(0, { b: 0, a: 0 }, { free: 6 * GIB, swap: 0 }),
      sample(10, { b: 5, a: 9 }, { free: 5 * GIB, swap: GIB / 2 }),
      sample(20, { b: 12, a: 20 }, { free: 7 * GIB, swap: 0 }),
    ])
    expect(capacityReport(peaks, ['a', 'b'])).toBe(
      'capacity over 3 readings: the browser servers used 100%, 60% of a processor on average and 110%, 70% at ' +
        'the most, where 100% is one whole processor; the browsers and their servers held 4.0 GiB at the most; ' +
        'this machine had 5.0 GiB free at the least and 0.5 GiB of swap in use at the most',
    )
  })

  it('says when no server could be measured, and nothing without a reading', async () => {
    expect([
      capacityReport(await across([sample(0, { a: undefined })]), ['a']),
      capacityReport(NO_PEAKS, ['a']),
    ]).toEqual([
      'capacity over 1 readings: the browser servers could not be measured; the browsers and their servers held ' +
        '2.0 GiB at the most',
      undefined,
    ])
  })
})

describe('the watch over a running suite', () => {
  it('reads until the suite ends and returns what the readings add up to', async () => {
    const watching: AbortController = new AbortController()
    const peaks: CapacityPeaks = await watchCapacity(
      NO_PEAKS,
      watching.signal,
      async (): Promise<CapacitySample> => {
        await Promise.resolve()
        return sample(0, { a: 1 })
      },
      async (): Promise<void> => {
        watching.abort()
        await Promise.resolve()
      },
    )
    expect(peaks.samples).toBe(1)
  })

  it('reads nothing once the suite has ended', async () => {
    const watching: AbortController = new AbortController()
    watching.abort()
    const ended: CapacityPeaks = await watchCapacity(
      NO_PEAKS,
      watching.signal,
      async (): Promise<CapacitySample> => {
        await Promise.resolve()
        return sample(0, { a: 1 })
      },
      async (): Promise<void> => {
        await Promise.resolve()
      },
    )
    expect(ended.samples).toBe(0)
  })
})
