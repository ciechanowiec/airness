// A story that does not finish rendering is never judged unfinished, and is loaded once more on its own before it
// fails. The shipped sweep runs here against real servers in every pinned engine: a story that finishes only on its
// second load, one that never finishes, one held up by a request that never answers, one whose page never loads, more
// of them than a pass loads again, and two that discovery itself meets.
//
// Most scenarios are swept in each engine by a sweep of its own, narrowed to discovery and the one pass of the engine
// that loads a story at the held width, and the sweeps run side by side: nearly all of their time is the half minute a
// load waits before it gives up, which second loads of one sweep spend one after another.
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { type PinnedServer, startPinnedServer } from '#browser/pinned-server'
import { PINNED_ENGINES } from '#browser/planted-cases'
import { freePorts } from '#harness/browser/browser-origin'
import { SWEEP_WORKERS_ENVIRONMENT_VARIABLE } from '#harness/browser/browser-run'
import { VERIFICATION_ENVIRONMENT_VARIABLE } from '#harness/browser/browser-server-policy'
import type { BrowserFinding, Viewport } from '#harness/browser/scan/browser-findings'
import { BASELINE_VIEWPORTS, STRESS_VIEWPORTS } from '#harness/browser/scan/browser-viewports'
import { LOADED_AGAIN_LIMIT } from '#harness/browser/sweep/story/set-aside'
import { e2eOutputDirectory, SWEEP_DIRECTORY } from '#harness/browser/sweep/sweep-visitors'
import { type RunResult, runStreaming } from '#harness/exec'
import { isArray, isRecord } from '#harness/json-shapes'
import { readJson, resolveTool } from '#harness/project'

const CHROMIUM: string = 'chromium'

// A sweep of every engine at once.
const TOGETHER: string = 'every engine'

// Enough workers for two parts of the engine's pass, of which WebKit runs half as many as there are workers, and one
// for each engine where they run together.
const WORKERS: Readonly<Record<string, number>> = { chromium: 2, firefox: 2, webkit: 4, [TOGETHER]: 3 }

// The tests every sweep runs beside the pass it is about.
const DISCOVERY: string = 'discovers every route'
const SUMMARY: string = 'every exemption excuses something'
const RESTING: readonly string[] = ['every page passes the resting rules', 'every sampled page passes in this engine']
const TEXT_STRESS: readonly string[] = ['text survives WCAG spacing']

const SERVER: string = fileURLToPath(new URL('story-server.ts', import.meta.url))
const CONFIG: string = fileURLToPath(new URL('../../dist/browser/playwright.js', import.meta.url))

const TWICE: string = 'did not finish rendering in either of two loads'
const ALONE: string = 'with 1 part of the pass running and 1 across the sweep'

/** What the sweep's report.json says that the contract reads. */
interface SweepReport {
  readonly findings: readonly BrowserFinding[]
  readonly problems: readonly string[]
  /** The notes of discovery. */
  readonly notes: readonly string[]
  readonly missing: readonly string[]
  readonly passes: readonly {
    readonly engine: string
    readonly places: number
    readonly notes: readonly string[]
  }[]
}

const isSweepReport = (value: unknown): value is SweepReport =>
  isRecord(value) &&
  ['findings', 'problems', 'notes', 'missing', 'passes'].every((key: string): boolean => isArray(value[key]))

/** What one sweep left behind. */
interface Swept {
  readonly report: SweepReport
  readonly coverage: string
  readonly log: string
}

/** The stories a sweep is served, the engines it runs in, and what must hold in each, by its description. */
interface Scenario {
  readonly name: string
  readonly stories: readonly string[]
  readonly engines: readonly string[]
  /** The titles of the pass the sweep is narrowed to, in each engine. */
  readonly passes: readonly string[]
  /** The workers it runs on, when not those of its engine. */
  readonly workers?: number
  readonly expected: (swept: Swept, engine: string) => Readonly<Record<string, boolean>>
}

const messagesAt = ({ report }: Swept, story: string): readonly string[] =>
  report.findings
    .filter((finding: BrowserFinding): boolean => finding.location === `story:fixture-${story}--default`)
    .map((finding: BrowserFinding): string => finding.message)

const notesOf = ({ report }: Swept): readonly string[] => report.passes.flatMap((pass): readonly string[] => pass.notes)

const placesOf = ({ report }: Swept): number =>
  report.passes.reduce((total: number, pass): number => total + pass.places, 0)

// Whether there is one text, which holds every part.
const isOneWith = (texts: readonly string[], parts: readonly string[]): boolean =>
  texts.length === 1 && parts.every((part: string): boolean => texts[0]?.includes(part) === true)

const isEachWith = (texts: readonly string[], count: number, parts: readonly string[]): boolean =>
  texts.length === count && texts.every((text: string): boolean => isOneWith([text], parts))

// The home page and each story, each at every viewport of the pass.
const placesWith = (stories: number, viewports: readonly Viewport[] = BASELINE_VIEWPORTS): number =>
  (stories + 1) * viewports.length

// The stories of the first scenario: one finishes on its second load, and the others on neither.
const HELD_UP: readonly string[] = ['held', 'blocked']
const FIRST_UNFINISHED: readonly string[] = ['late', ...HELD_UP]

// How many stories discovery loads at once, after which it stops when all of them failed.
const STORIES_AT_ONCE: number = LOADED_AGAIN_LIMIT + 1
const LEFT_UNREAD: number = 5
const BROKEN: readonly string[] = Array.from(
  { length: STORIES_AT_ONCE + LEFT_UNREAD },
  (_unused: unknown, index: number): string => `absent${String(index)}`,
)

const SCENARIOS: readonly Scenario[] = [
  {
    name: 'stories whose first load does not finish',
    stories: FIRST_UNFINISHED,
    engines: PINNED_ENGINES,
    passes: RESTING,
    expected: (swept: Swept, engine: string): Readonly<Record<string, boolean>> => ({
      'a story that finishes on its second load is noted, with its phase and what ran beside it': isOneWith(
        notesOf(swept),
        [
          'story:fixture-late--default @768x1024',
          'did not finish rendering on its first load, so it was loaded again',
          'Storybook phase "rendering"',
          'No request was open',
          'into the pass, with ',
        ],
      ),
      'the coverage names the note': swept.coverage.includes('  note: story:fixture-late--default'),
      'the run log names the note as it is made': /^\[airness-sweep\] story:fixture-late--default/mu.test(swept.log),
      'a story held up by a request fails with the request, and its second load ran alone': isOneWith(
        messagesAt(swept, 'held'),
        [TWICE, 'Storybook phase "loading"', '1 request was open: GET http://127.0.0.1:', '/held?data for ', ALONE],
      ),
      'a page held up before it loads fails with the request': isOneWith(messagesAt(swept, 'blocked'), [
        TWICE,
        'The page did not finish loading within 30s',
        '/held?picture for ',
      ]),
      'nothing else fails, so no unfinished page is judged': swept.report.findings.length === HELD_UP.length,
      'every place is counted once': placesOf(swept) === placesWith(FIRST_UNFINISHED.length),
      'the run log says that the engine loads them again': swept.log
        .split('\n')
        .some((line: string): boolean => line.includes(`${engine} `) && line.includes('loading again')),
    }),
  },
  {
    name: 'more stories that never finish than a pass loads again',
    stories: Array.from(
      { length: LOADED_AGAIN_LIMIT + 1 },
      (_unused: unknown, index: number): string => `never${String(index)}`,
    ),
    engines: PINNED_ENGINES,
    passes: RESTING,
    expected: (swept: Swept): Readonly<Record<string, boolean>> => {
      const messages: readonly string[] = swept.report.findings.map(
        (finding: BrowserFinding): string => finding.message,
      )
      return {
        'as many stories as a pass loads again fail with both their loads': isEachWith(
          messages.filter((message: string): boolean => message.includes(TWICE)),
          LOADED_AGAIN_LIMIT,
          ['Storybook phase "rendering"', ALONE],
        ),
        'the one past them fails with its one load': isOneWith(
          messages.filter((message: string): boolean => !message.includes(TWICE)),
          ['Storybook phase "rendering"', `It was not loaded again, because ${String(LOADED_AGAIN_LIMIT)} other items`],
        ),
      }
    },
  },
  {
    name: 'a story that holds up the pass of each engine at once',
    stories: ['held'],
    engines: [TOGETHER],
    passes: RESTING,
    expected: (swept: Swept): Readonly<Record<string, boolean>> => ({
      'each engine loads it again with the other engines holding': isEachWith(
        messagesAt(swept, 'held'),
        PINNED_ENGINES.length,
        [TWICE, ALONE],
      ),
      'nothing else fails': swept.report.findings.length === PINNED_ENGINES.length,
    }),
  },
  {
    name: 'stories that discovery cannot read at first',
    stories: ['early', 'absent'],
    engines: [CHROMIUM],
    passes: RESTING,
    expected: (swept: Swept): Readonly<Record<string, boolean>> => ({
      'a story whose preview never starts fails in discovery': isOneWith(messagesAt(swept, 'absent'), [
        TWICE,
        'The Storybook preview had not started',
      ]),
      'nothing else fails': swept.report.findings.length === 1,
      'the pass leaves it out and judges the other': placesOf(swept) === placesWith(1),
      'discovery notes the story that finished on its second load': swept.coverage.includes(
        '  note: discovery of story:fixture-early--default: the story did not finish rendering on its first load',
      ),
      'the report keeps that note': isOneWith(swept.report.notes, ['discovery of story:fixture-early--default']),
      'discovery is complete': swept.report.problems.length === 0,
    }),
  },
  {
    name: 'a Storybook whose every preview is broken',
    stories: BROKEN,
    engines: [CHROMIUM],
    passes: RESTING,
    expected: (swept: Swept): Readonly<Record<string, boolean>> => ({
      'discovery stops once it has failed': isOneWith(swept.report.problems, [
        `discovery left ${String(LEFT_UNREAD)} of ${String(BROKEN.length)} stories unread`,
      ]),
      'it fails the stories it loaded': swept.report.findings.length === STORIES_AT_ONCE,
      'no pass visits a story': placesOf(swept) === placesWith(0),
    }),
  },
  {
    name: 'a later load of one visit that the server never answers',
    stories: ['stalled'],
    engines: [CHROMIUM],
    passes: TEXT_STRESS,
    workers: 1,
    expected: (swept: Swept): Readonly<Record<string, boolean>> => ({
      'the note does not take the story shown before for this one': isOneWith(notesOf(swept), [
        'story:fixture-stalled--default @1280x800',
        'The Storybook preview had not started',
        '1 request was open: GET http://127.0.0.1:',
        '/iframe.html?id=fixture-stalled--default',
      ]),
      'nothing fails': swept.report.findings.length === 0 && swept.report.problems.length === 0,
      'the pass finishes, with its second load': !swept.report.missing.some(
        (line: string): boolean => line.includes('chromium text-stress') || line.includes('never loaded again'),
      ),
      'each place is counted once': placesOf(swept) === placesWith(1, STRESS_VIEWPORTS),
    }),
  },
]

const node = (role: string, stories: readonly string[]): string =>
  [process.execPath, SERVER, role, ...stories].map((part: string): string => `'${part}'`).join(' ')

// What `story-server` runs as: the application under test, and its Storybook.
const SERVED: readonly [string, string] = ['application', 'storybook']
const [APPLICATION, STORYBOOK]: readonly [string, string] = SERVED

const writeMember = async (directory: string, stories: readonly string[]): Promise<void> => {
  const [appPort = 0, storyPort = 0]: readonly number[] = await freePorts(SERVED.length)
  mkdirSync(directory, { recursive: true })
  writeFileSync(
    path.join(directory, 'package.json'),
    JSON.stringify({
      name: 'story-loads',
      private: true,
      type: 'module',
      scripts: { serve: node(APPLICATION, []) },
      airness: {
        serve: 'serve',
        serverUrl: `http://127.0.0.1:${String(appPort)}`,
        auxiliaryServers: [{ command: node(STORYBOOK, stories), url: `http://127.0.0.1:${String(storyPort)}` }],
      },
    }),
  )
}

/** One scenario in one engine. */
interface Sweep {
  readonly scenario: Scenario
  readonly engine: string
}

const sweep = async (server: PinnedServer, directory: string, { scenario, engine }: Sweep): Promise<Swept> => {
  const tests: string = [DISCOVERY, ...scenario.passes, SUMMARY].join('|')
  const projectArguments: readonly string[] = engine === TOGETHER ? [] : ['--project', `sweep-${engine}`]
  const lines: string[] = []
  const result: RunResult = await runStreaming(
    process.execPath,
    [resolveTool('@playwright/test', 'playwright'), 'test', '--config', CONFIG, '--grep', tests, ...projectArguments],
    {
      cwd: directory,
      onLine: (line: string): void => {
        // eslint-disable-next-line functional/immutable-data -- the lines the suite prints are kept for the verdict
        lines.push(line)
      },
      env: {
        ...server.suiteEnvironment,
        NODE_ENV: 'production',
        [VERIFICATION_ENVIRONMENT_VARIABLE]: '1',
        [SWEEP_WORKERS_ENVIRONMENT_VARIABLE]: String(scenario.workers ?? WORKERS[engine]),
      },
    },
  )
  const evidence: string = path.join(e2eOutputDirectory(directory), SWEEP_DIRECTORY)
  const log: string = lines.join('\n')
  const report: unknown = readJson(path.join(evidence, 'report.json'))
  if (!isSweepReport(report)) {
    throw new Error(`the sweep left no report and ended with ${String(result.code)}:\n${log}`)
  }
  return { report, coverage: readFileSync(path.join(evidence, 'coverage.txt'), 'utf8'), log }
}

const shortfallsOf = async (server: PinnedServer, root: string, each: Sweep): Promise<readonly string[]> => {
  const { scenario, engine } = each
  const directory: string = path.join(root, `${engine}-${scenario.stories.join('-')}`.replaceAll(' ', '-'))
  await writeMember(directory, scenario.stories)
  const swept: Swept = await sweep(server, directory, each)
  const broken: readonly string[] = Object.entries(scenario.expected(swept, engine)).flatMap(
    ([claim, holds]: readonly [string, boolean]): readonly string[] =>
      holds ? [] : [`${engine}, ${scenario.name}: it does not hold that ${claim}`],
  )
  return broken.length === 0 ? [] : [...broken, swept.coverage, JSON.stringify(swept.report.findings), swept.log]
}

const sweeps: readonly Sweep[] = SCENARIOS.flatMap((scenario: Scenario): readonly Sweep[] =>
  scenario.engines.map((engine: string): Sweep => ({ scenario, engine })),
)
const work: string = mkdtempSync(path.join(tmpdir(), 'airness-story-loads-'))
const server: PinnedServer = await startPinnedServer('story-loads')
try {
  const shortfalls: readonly (readonly string[])[] = await Promise.all(
    sweeps.map(async (each: Sweep): Promise<readonly string[]> => await shortfallsOf(server, work, each)),
  )
  if (shortfalls.flat().length > 0) {
    throw new Error(`Every story must be loaded as planned:\n${shortfalls.flat().join('\n')}`)
  }
  console.info(`every pinned engine loads the stories of ${String(sweeps.length)} sweeps as planned`)
} finally {
  server.stop()
  rmSync(work, { recursive: true, force: true })
}
