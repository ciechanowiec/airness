// What a story that did not finish rendering is reported as. The load that gave up on it says how far the story got,
// which requests held it up and what else the sweep was doing, because the same silence has two causes: a story that
// never finishes, and a machine too busy to finish it in time. A pass therefore loads such a story once more with
// nothing else of the sweep running, and the second load tells the two apart. `story-load` reads the browser, and
// `set-aside` keeps the items for their second load.
import { PAGE_ERROR_RULE } from '#src/browser/browser-health'
import { type FindingPlace, findingAt } from '#src/browser/scan/browser-findings'
import { duration } from '#src/browser/sweep/sweep-progress'
import type { Visit } from '#src/browser/sweep/sweep-records'
import { isRecord } from '#src/json-shapes'

const MS_PER_SECOND: number = 1000

/** How many of the requests still open a report names, the longest first. */
const NAMED_REQUESTS: number = 3

/** The longest stretch of an address a report repeats. */
const ADDRESS_LENGTH: number = 160

/** A request the page had sent and not finished when the wait ran out. */
export interface OpenRequest {
  readonly method: string
  readonly url: string
  readonly waitedMs: number
}

/**
 * How far a story got, as its page answered: whether the preview had started, and the phase of the story it was
 * rendering, if it had chosen one. Undefined when the page was too busy to answer.
 */
export type StoryProgress = { readonly hasPreview: boolean; readonly phase: string | undefined } | undefined

/** What the sweep was doing as a load started. */
export interface LoadMoment {
  /** How long the pass had been running. */
  readonly intoPassMs: number
  /** How many parts of the pass were running, the one loading the story included. */
  readonly partsOfPass: number
  /** How many parts of every pass, engine and visitor were running, those of the pass included. */
  readonly partsOfSweep: number
}

/** One load of a story that did not finish. */
export interface UnfinishedLoad {
  /** What the load was waiting for when it gave up: the page's load event, or the story's last phase after it. */
  readonly awaited: 'page' | 'story'
  readonly limitMs: number
  readonly progress: StoryProgress
  readonly requests: readonly OpenRequest[]
  readonly moment: LoadMoment
}

/** A story a load gave up on, as the load hands it to the pass that asked for it. */
export interface StoryTimeout {
  /** Where it was loaded, with the viewport. */
  readonly place: FindingPlace
  /** What `unfinishedLoadText` says of the load. */
  readonly details: string
  /**
   * Reads what the browser reported of the page, then takes the page off the story, which ends its requests. Only the
   * pass that still waits for the visit calls it: a visit given up at its limit runs on, and its page is then another's.
   */
  readonly leave: () => Promise<Visit>
}

const seconds = (ms: number): string => `${(ms / MS_PER_SECOND).toFixed(1)}s`

const progressText = (progress: StoryProgress): string => {
  if (progress === undefined) {
    return 'The page was too busy to say which Storybook phase the story was in'
  }
  if (!progress.hasPreview) {
    return 'The Storybook preview had not started'
  }
  return progress.phase === undefined
    ? 'The Storybook preview had started and had not begun to render the story'
    : `The story was in the Storybook phase "${progress.phase}"`
}

const addressText = (url: string): string => (url.length > ADDRESS_LENGTH ? `${url.slice(0, ADDRESS_LENGTH)}...` : url)

const requestsText = (requests: readonly OpenRequest[]): string => {
  if (requests.length === 0) {
    return 'No request was open'
  }
  const named: readonly string[] = requests
    .toSorted((first: OpenRequest, second: OpenRequest): number => second.waitedMs - first.waitedMs)
    .slice(0, NAMED_REQUESTS)
    .map(
      (request: OpenRequest): string =>
        `${request.method} ${addressText(request.url)} for ${seconds(request.waitedMs)}`,
    )
  const count: string = requests.length === 1 ? '1 request was open' : `${String(requests.length)} requests were open`
  return `${count}${requests.length > named.length ? ', the longest' : ''}: ${named.join(', ')}`
}

const momentText = ({ intoPassMs, partsOfPass, partsOfSweep }: LoadMoment): string =>
  `The load started ${duration(intoPassMs)} into the pass, with ${String(partsOfPass)} ` +
  `${partsOfPass === 1 ? 'part' : 'parts'} of the pass running and ${String(partsOfSweep)} across the sweep`

/**
 * What a load that did not finish says of itself: what it waited for, how far the story got, the requests that were
 * open, and what the sweep was doing as the load started.
 * @param load the load.
 * @returns the text, as sentences without the last period.
 */
export const unfinishedLoadText = (load: UnfinishedLoad): string =>
  [
    load.awaited === 'page'
      ? `The page did not finish loading within ${duration(load.limitMs)}`
      : `The story did not reach its last phase within ${duration(load.limitMs)} of the page loading`,
    progressText(load.progress),
    requestsText(load.requests),
    momentText(load.moment),
  ].join('. ')

/**
 * What a story that neither load finished fails with.
 * @param first what the first load said.
 * @param second what the second load said.
 * @returns the message.
 */
export const twiceUnfinishedMessage = (first: string, second: string): string =>
  `the story did not finish rendering in either of two loads. First load: ${first}. ` +
  `Second load, with nothing else of the sweep running: ${second}`

/**
 * What a story fails with when its pass had no second load left to give.
 * @param details what its one load said.
 * @param limit how many items a pass loads again.
 * @returns the message.
 */
export const unrepeatedMessage = (details: string, limit: number): string =>
  `the story did not finish rendering. ${details}. It was not loaded again, because ${String(limit)} other items ` +
  'of this pass were already set aside for a second load, the most a pass allows'

/**
 * Why discovery left stories unread: more of them did not finish than are loaded again.
 * @param loaded how many stories it loaded.
 * @param total how many there are.
 * @returns the problem.
 */
export const unreadStoriesProblem = (loaded: number, total: number): string =>
  `discovery left ${String(total - loaded)} of ${String(total)} stories unread and unswept, because too many of those ` +
  'before them did not finish rendering, as its findings say'

/**
 * What the summary says of an item whose second load never came, which no part has judged or failed.
 * @param pass the pass, with its engine and visitor.
 * @param label the item, as the pass names it.
 * @param first what the first load said.
 * @returns the line.
 */
export const neverLoadedAgainLine = (pass: string, label: string, first: string): string =>
  `${pass}: ${label} was set aside and never loaded again, because the pass did not finish. First load: ${first}`

/**
 * The note that keeps a first load that did not finish in view once the item was visited again.
 * @param label the item, as the pass names it.
 * @param first what the first load said.
 * @returns the note.
 */
export const firstLoadNote = (label: string, first: string): string =>
  `${label}: the story did not finish rendering on its first load, so it was loaded again with nothing else of the ` +
  `sweep running. First load: ${first}`

/**
 * What a story fails with: the finding, and what the browser reported of it, such as an error it threw, since that
 * often names what the story died of. Nothing on the unfinished page is judged.
 * @param timeout the story.
 * @param message what the finding says.
 * @param reported what the browser reported.
 * @returns the visit carrying both.
 */
export const failedStory = (timeout: StoryTimeout, message: string, reported: Visit): Visit => ({
  ...reported,
  findings: [findingAt(timeout.place, PAGE_ERROR_RULE, message), ...reported.findings],
})

/**
 * What a load throws when a story does not finish, so nothing after it judges the page.
 * @param timeout the story and what the load says of it.
 * @returns the error.
 */
export const storyTimeoutError = (timeout: StoryTimeout): Error =>
  new Error(`${timeout.place.location}: the story did not finish rendering`, { cause: timeout })

const isStoryTimeout = (value: unknown): value is StoryTimeout =>
  isRecord(value) &&
  isRecord(value['place']) &&
  typeof value['details'] === 'string' &&
  typeof value['leave'] === 'function'

/**
 * The story a failed visit gave up on.
 * @param error what the visit threw.
 * @returns the story, or undefined when the visit failed for any other reason.
 */
export const storyTimeoutOf = (error: unknown): StoryTimeout | undefined =>
  error instanceof Error && isStoryTimeout(error.cause) ? error.cause : undefined
