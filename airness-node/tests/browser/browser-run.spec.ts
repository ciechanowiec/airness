import { describe, expect, it } from 'vitest'
import {
  availableMemoryOf,
  clockOf,
  declaredSweepWorkers,
  dockerCapacityOf,
  endpointForWorker,
  enginePassParts,
  itemLimitMs,
  type MachineCapacity,
  partBudgetMs,
  pinnedBrowserEndpoint,
  pinnedBrowserServerArguments,
  playwrightImageOf,
  REAL_CLOCK,
  sweepWorkersAcross,
  sweepWorkersFor,
  type WorkerDecision,
} from '@/browser/browser-run'
import { isPinnedBrowserImage } from '@/browser/browser-run.js'
import type { ContainerOwner } from '@/browser/owned-containers.js'
import { readSettings } from '@/settings'

// The instant a run starts its clocks at unless the project names another.
const DEFAULT_CLOCK_INSTANT: string = '2100-01-01T12:00:00.000Z'

describe('the verification clock', () => {
  it('starts at the default instant unless a project names another or the real clock', () => {
    expect([clockOf(undefined), clockOf('2031-05-06T08:00:00+02:00'), clockOf('real')]).toEqual([
      DEFAULT_CLOCK_INSTANT,
      '2031-05-06T06:00:00.000Z',
      REAL_CLOCK,
    ])
  })

  it('reads a malformed value as the default, so a typo cannot unpin it', () => {
    expect([clockOf('Real'), clockOf('2031-13-45T99:00Z'), clockOf('2031-05-06'), clockOf(1)]).toEqual([
      DEFAULT_CLOCK_INSTANT,
      DEFAULT_CLOCK_INSTANT,
      DEFAULT_CLOCK_INSTANT,
      DEFAULT_CLOCK_INSTANT,
    ])
  })

  it('is read from the Airness settings', () => {
    expect([readSettings({}).clock, readSettings({ airness: { clock: 'real' } }).clock]).toEqual([
      DEFAULT_CLOCK_INSTANT,
      REAL_CLOCK,
    ])
  })
})

describe('the pinned browsers and the pass budgets', () => {
  it('names the Playwright image of the pinned version', () => {
    expect(playwrightImageOf('1.64.1')).toBe('mcr.microsoft.com/playwright:v1.64.1-resolute')
  })

  it('grows a pass budget with the work it discovered', () => {
    const whole: Parameters<typeof partBudgetMs>[2] = { index: 0, count: 1 }
    expect([
      partBudgetMs('resting', 0, whole),
      partBudgetMs('resting', 10, whole),
      partBudgetMs('width-sweep', -1, whole),
    ]).toEqual([60_000, 180_000, 60_000])
  })
})

describe('the budget of one part of a pass', () => {
  it('is the budget of an equal share of the whole pass, rounded up to a whole unit', () => {
    expect([
      partBudgetMs('resting', 8, { index: 0, count: 4 }),
      partBudgetMs('resting', 9, { index: 3, count: 4 }),
      partBudgetMs('resting', 0, { index: 0, count: 4 }),
    ]).toEqual([84_000, 96_000, 60_000])
  })
})

const OWNER: ContainerOwner = {
  pid: 4321,
  started: 'Mon Oct 26 09:52:44 2026',
  host: 'builder',
}

describe('the pinned browser server', () => {
  it('runs the host Playwright, read-only, against the image browsers on a loopback port', () => {
    expect(
      pinnedBrowserServerArguments({
        image: 'mcr.microsoft.com/playwright:v1.64.1-resolute',
        name: 'airness-browsers-4100',
        port: 4100,
        playwrightCore: '/repo/node_modules/playwright-core',
        isHostNetwork: false,
        secret: 'f3a9',
        owner: OWNER,
      }),
    ).toEqual([
      'run',
      '--detach',
      '--rm',
      '--init',
      '--ipc=host',
      '--oom-score-adj=500',
      '--name=airness-browsers-4100',
      '--label=airness.owner.pid=4321',
      '--label=airness.owner.started=Mon Oct 26 09:52:44 2026',
      '--label=airness.owner.host=builder',
      '--publish=127.0.0.1:4100:4100',
      '--volume=/repo/node_modules/playwright-core:/airness/playwright-core:ro',
      '--env=MOZ_WEBGL_FORCE_EGL=1',
      '--workdir=/tmp',
      'mcr.microsoft.com/playwright:v1.64.1-resolute',
      'sh',
      '-c',
      'for config in /ms-playwright/firefox-*/firefox/playwright.cfg; do ' +
        String.raw`printf "\npref(\"webgl.force-enabled\", true);\n" >> "$config"; done; ` +
        'exec node "$0" run-server "$@"',
      '/airness/playwright-core/cli.js',
      '--port=4100',
      '--host=0.0.0.0',
      '--path=/f3a9',
    ])
    expect(pinnedBrowserEndpoint(4100, 'f3a9')).toBe('ws://127.0.0.1:4100/f3a9')
  })

  it('shares the host network instead of publishing a port where the host network reaches loopback', () => {
    const hostArguments: readonly string[] = pinnedBrowserServerArguments({
      image: 'mcr.microsoft.com/playwright:v1.64.1-resolute',
      name: 'airness-browsers-4100',
      port: 4100,
      playwrightCore: '/repo/node_modules/playwright-core',
      isHostNetwork: true,
      secret: 'f3a9',
      owner: OWNER,
    })
    expect([
      hostArguments.includes('--network=host'),
      hostArguments.some((part: string): boolean => part.startsWith('--publish')),
      hostArguments.at(-2),
    ]).toEqual([true, false, '--host=127.0.0.1'])
  })
})

describe('the time one item of a pass may take', () => {
  it('is a minute at least, so a page that hangs costs a minute rather than the whole budget of its part', () => {
    expect([itemLimitMs('engine', 1), itemLimitMs('resting', 1), itemLimitMs('width-sweep', 0)]).toEqual([
      60_000, 60_000, 60_000,
    ])
  })

  it('gives a disclosure visit a second per control, so a heavy page is not cut short', () => {
    expect([itemLimitMs('disclosures', 9), itemLimitMs('disclosures', 193)]).toEqual([60_000, 772_000])
  })

  it('grows with the work an item carries, so a page with many controls is not cut short', () => {
    expect([itemLimitMs('interaction', 21), itemLimitMs('width-sweep', 50)]).toEqual([420_000, 400_000])
  })
})

const GIB: number = 1024 ** 3

describe('the workers a browser run spreads the sweep over', () => {
  it('gives a worker for every processor beyond the first two and every two gibibytes, the fewer', () => {
    expect([sweepWorkersFor(4, 16 * GIB), sweepWorkersFor(12, 6 * GIB), sweepWorkersFor(12, 64 * GIB)]).toEqual([
      2, 3, 10,
    ])
  })

  it('runs one worker on a machine with too little for two, and never none', () => {
    expect([sweepWorkersFor(2, 8 * GIB), sweepWorkersFor(16, 3 * GIB), sweepWorkersFor(1, GIB / 2)]).toEqual([1, 1, 1])
  })

  it('takes no more than twenty-four, however large the machine', () => {
    expect([sweepWorkersFor(18, 64 * GIB), sweepWorkersFor(32, 118 * GIB), sweepWorkersFor(64, 256 * GIB)]).toEqual([
      16, 24, 24,
    ])
  })
})

const MEMINFO: string = [
  'MemTotal:       15728640 kB',
  'MemFree:         1048576 kB',
  'MemAvailable:    6291456 kB',
  'Buffers:          262144 kB',
].join('\n')

describe('the memory the machine a run starts on can give the sweep', () => {
  it('reads what Linux says it could give without swapping, not what is installed or idle', () => {
    expect(availableMemoryOf({ meminfo: MEMINFO, freeBytes: GIB, processBytes: 15 * GIB })).toBe(6 * GIB)
  })

  it('takes what the system calls free where the machine reports nothing else', () => {
    expect([
      availableMemoryOf({ meminfo: undefined, freeBytes: 5 * GIB, processBytes: 15 * GIB }),
      availableMemoryOf({ meminfo: 'MemTotal: 15728640 kB', freeBytes: 5 * GIB, processBytes: 15 * GIB }),
    ]).toEqual([5 * GIB, 5 * GIB])
  })

  it('takes no more than the limit of a control group the run is held in', () => {
    expect(availableMemoryOf({ meminfo: MEMINFO, freeBytes: GIB, processBytes: 2 * GIB })).toBe(2 * GIB)
  })
})

describe('the workers a run gives the sweep, across the host and the machine of the browsers', () => {
  it('reads the processors and memory Docker reports, and nothing from output it cannot read', () => {
    expect([dockerCapacityOf('9 33582346240\n'), dockerCapacityOf(''), dockerCapacityOf('error')]).toEqual([
      { processors: 9, memoryBytes: 33_582_346_240 },
      undefined,
      undefined,
    ])
  })

  it('takes the fewer of the host and a smaller virtual machine the browsers run in', () => {
    const mac: MachineCapacity = { processors: 18, memoryBytes: 64 * GIB }
    expect(
      [
        sweepWorkersAcross(mac, { processors: 9, memoryBytes: 32 * GIB }),
        sweepWorkersAcross({ processors: 16, memoryBytes: 64 * GIB }, { processors: 16, memoryBytes: 64 * GIB }),
        sweepWorkersAcross(mac, undefined),
      ].map((decision: WorkerDecision): number => decision.workers),
    ).toEqual([7, 14, 16])
  })

  it('sizes a host by the memory it has free, which the browsers on the same machine cannot raise', () => {
    const laptop: WorkerDecision = sweepWorkersAcross(
      { processors: 12, memoryBytes: 6 * GIB },
      { processors: 12, memoryBytes: 15 * GIB },
    )
    expect(laptop.workers).toBe(3)
  })

  it('says how many workers it chose and what each machine allowed', () => {
    expect(
      sweepWorkersAcross({ processors: 12, memoryBytes: 6 * GIB }, { processors: 12, memoryBytes: 15 * GIB }).reason,
    ).toBe(
      "sweep workers: 3, the fewest that this machine's 12 processors (10), the 6.0 GiB of memory it has free " +
        "(3), the browsers' machine's 12 processors (10) and its 15.0 GiB (7) allow, at one worker for every " +
        'processor beyond the first 2 and every 2 GiB, from 1 to 24; browser servers: 1, one for every 4 workers',
    )
  })

  it('names only the host when the machine of the browsers is unknown', () => {
    expect(sweepWorkersAcross({ processors: 4, memoryBytes: GIB }, undefined).reason).toBe(
      "sweep workers: 1, the fewest that this machine's 4 processors (2) and the 1.0 GiB of memory it has free " +
        '(0) allow, at one worker for every processor beyond the first 2 and every 2 GiB, from 1 to 24; browser ' +
        'servers: 1, one for every 4 workers',
    )
  })

  it('carries a worker count the sweep allows, and refuses any other', () => {
    expect(['1', '4', '9', '24', '0', '25', 'six', undefined].map((value) => declaredSweepWorkers(value))).toEqual([
      1,
      4,
      9,
      24,
      undefined,
      undefined,
      undefined,
      undefined,
    ])
  })
})

describe('the browser servers a run starts', () => {
  it('starts one for every four workers, so no server serves more than four', () => {
    expect(
      [1, 4, 5, 7, 8, 9, 16, 24].map(
        (workers: number): number =>
          sweepWorkersAcross({ processors: workers + 2, memoryBytes: 64 * GIB }, undefined).servers,
      ),
    ).toEqual([1, 1, 2, 2, 2, 3, 4, 6])
  })

  it('sizes each kind of machine a run meets by its own processors and memory', () => {
    const decisions: readonly WorkerDecision[] = [
      // A laptop of 12 processors with 6 GiB free, its browsers in its own Docker engine.
      sweepWorkersAcross({ processors: 12, memoryBytes: 6 * GIB }, { processors: 12, memoryBytes: 15 * GIB }),
      // A hosted runner of 4 processors and 16 GiB.
      sweepWorkersAcross({ processors: 4, memoryBytes: 14 * GIB }, { processors: 4, memoryBytes: 16 * GIB }),
      // A laptop of 18 processors and 64 GiB whose browsers run in a virtual machine of 14 and 31 GiB.
      sweepWorkersAcross({ processors: 18, memoryBytes: 64 * GIB }, { processors: 14, memoryBytes: 31 * GIB }),
      // A dedicated build machine of 32 processors with 118 GiB free.
      sweepWorkersAcross({ processors: 32, memoryBytes: 118 * GIB }, { processors: 32, memoryBytes: 125 * GIB }),
    ]
    expect(decisions.map((decision: WorkerDecision) => [decision.workers, decision.servers])).toEqual([
      [3, 1],
      [2, 1],
      [12, 3],
      [24, 6],
    ])
  })
})

describe('the browser server a process of the suite connects to', () => {
  const endpoints: string = 'ws://127.0.0.1:4100/a ws://127.0.0.1:4101/b'

  it('spreads the workers across the servers by their number', () => {
    expect(['0', '1', '2', '3', '6'].map((index: string) => endpointForWorker(endpoints, index))).toEqual([
      'ws://127.0.0.1:4100/a',
      'ws://127.0.0.1:4101/b',
      'ws://127.0.0.1:4100/a',
      'ws://127.0.0.1:4101/b',
      'ws://127.0.0.1:4100/a',
    ])
  })

  it('gives the runner, which has no number, the first server', () => {
    expect([endpointForWorker(endpoints, undefined), endpointForWorker(endpoints, 'runner')]).toEqual([
      'ws://127.0.0.1:4100/a',
      'ws://127.0.0.1:4100/a',
    ])
  })

  it('names a single server to every worker, and none where no server is named', () => {
    expect([
      endpointForWorker('ws://127.0.0.1:4100/a', '5'),
      endpointForWorker(undefined, '0'),
      endpointForWorker(' ', '0'),
    ]).toEqual(['ws://127.0.0.1:4100/a', undefined, undefined])
  })
})

describe('the parts an engine pass runs in', () => {
  it('halves the parts of the engine that draws in software', () => {
    expect(enginePassParts('webkit', 4)).toBe(2)
    expect(enginePassParts('webkit', 7)).toBe(3)
    expect(enginePassParts('webkit', 8)).toBe(4)
    expect(enginePassParts('webkit', 16)).toBe(8)
  })

  it('keeps at least one part', () => {
    expect(enginePassParts('webkit', 1)).toBe(1)
  })

  it('keeps the parts of every other engine', () => {
    expect(enginePassParts('firefox', 4)).toBe(4)
    expect(enginePassParts('chromium', 8)).toBe(8)
  })
})

describe('the harness browser image pin', () => {
  it('requires an immutable digest at the installed Playwright version', () => {
    const digest: string = 'a'.repeat(64)
    const image: string = `mcr.microsoft.com/playwright:v1.64.1-resolute@sha256:${digest}`
    expect(isPinnedBrowserImage('1.64.1', image)).toBe(true)
    expect(isPinnedBrowserImage('1.63.0', image)).toBe(false)
    expect(isPinnedBrowserImage('1.64.1', 'mcr.microsoft.com/playwright:v1.64.1-resolute')).toBe(false)
    expect(isPinnedBrowserImage('1.64.1', image.slice(0, -1))).toBe(false)
  })
})
