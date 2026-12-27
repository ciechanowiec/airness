// Loading a story: the page, then the story to its last phase, each within a limit of its own. A load that runs out
// of time reads what the story was waiting for before anything is taken away, because the page still shows it then.
// How that is worded is `story-timeout`.
import { errors, type Page, type Request, test } from '@playwright/test'
import { SETTLED_STORY_PHASES } from '#src/browser/scan/browser-discovery'
import type { Visit } from '#src/browser/sweep/sweep-records'
import { withinLimit } from '#src/deadline'
import { leavePage, sweepTurns } from './playwright-turns.js'
import { type LoadMoment, type OpenRequest, type StoryProgress, unfinishedLoadText } from './story-timeout.js'
import { type PartsAtWork, partsAtWork, type SweepPart } from './sweep-turns.js'

/** How long a story's page may take to load, and then the story to reach its last phase. */
const STORY_RENDER_MS: number = 30_000

/** How long a page that gave no story may take to answer each question about it, busy as it may be. */
const ANSWER_MS: number = 3000

// Storybook defines `__STORYBOOK_PREVIEW__` on the preview window only once its preview has started,
// so it is read as a property of the global rather than declared as a name that may not exist yet.
const isStoryInPhaseInPage = (phases: readonly string[]): boolean => {
  const preview: unknown = Reflect.get(globalThis, '__STORYBOOK_PREVIEW__')
  const render: unknown =
    typeof preview === 'object' && preview !== null ? Reflect.get(preview, 'currentRender') : undefined
  const phase: unknown = typeof render === 'object' && render !== null ? Reflect.get(render, 'phase') : undefined
  return phases.includes(typeof phase === 'string' ? phase : '')
}

const storyProgressInPage = (): { readonly hasPreview: boolean; readonly phase: string | undefined } => {
  const preview: unknown = Reflect.get(globalThis, '__STORYBOOK_PREVIEW__')
  if (typeof preview !== 'object' || preview === null) {
    return { hasPreview: false, phase: undefined }
  }
  const render: unknown = Reflect.get(preview, 'currentRender')
  const phase: unknown = typeof render === 'object' && render !== null ? Reflect.get(render, 'phase') : undefined
  return { hasPreview: true, phase: typeof phase === 'string' ? phase : undefined }
}

/** The requests a page has sent and not finished, since the watch started. */
interface RequestWatch {
  readonly open: () => readonly OpenRequest[]
  readonly stop: () => void
}

const watchRequests = (page: Page): RequestWatch => {
  const sentAt: Map<Request, number> = new Map<Request, number>()
  const onSent = (request: Request): void => {
    // eslint-disable-next-line functional/immutable-data -- each request is kept until it ends, so what is left is what the page waits for
    sentAt.set(request, performance.now())
  }
  const onEnded = (request: Request): void => {
    // eslint-disable-next-line functional/immutable-data -- a request that ended holds nothing up
    sentAt.delete(request)
  }
  page.on('request', onSent)
  page.on('requestfinished', onEnded)
  page.on('requestfailed', onEnded)
  return {
    open: (): readonly OpenRequest[] =>
      [...sentAt].map(
        ([request, at]: readonly [Request, number]): OpenRequest => ({
          method: request.method(),
          url: request.url(),
          waitedMs: performance.now() - at,
        }),
      ),
    stop: (): void => {
      page.off('request', onSent)
      page.off('requestfinished', onEnded)
      page.off('requestfailed', onEnded)
    },
  }
}

// The real clock, which every process of the run shares: only `Date` is shifted.
const epochMs = (): number => performance.timeOrigin + performance.now()

const momentNow = (): LoadMoment => {
  const { own, all }: PartsAtWork = partsAtWork(sweepTurns(test.info()))
  return {
    intoPassMs: own === undefined ? 0 : Math.max(0, epochMs() - own.passStartedAt),
    partsOfPass: all.filter((part: SweepPart): boolean => part.pass === own?.pass).length,
    partsOfSweep: all.length,
  }
}

const progressOf = async (page: Page): Promise<StoryProgress> => {
  try {
    return await withinLimit(page.evaluate(storyProgressInPage), ANSWER_MS)
  } catch {
    // The page navigated or closed as it was asked, so it has no answer either.
    return undefined
  }
}

const isInTime = async (wait: () => Promise<unknown>): Promise<boolean> => {
  try {
    await wait()
    return true
  } catch (error: unknown) {
    if (error instanceof errors.TimeoutError) {
      return false
    }
    throw error
  }
}

/** A story to load and what to do to its page before it renders. */
export interface StoryToLoad {
  readonly url: string
  /** Prepares the page once it has loaded, such as by holding its motion still. */
  readonly prepare: () => Promise<void>
}

const isPrepared = async (story: StoryToLoad): Promise<true> => {
  await story.prepare()
  return true
}

// What is left of a wait that began at a moment: at least a millisecond, since Playwright takes a timeout of none for
// no limit.
const leftOf = (startedAt: number): number => Math.max(1, STORY_RENDER_MS - (performance.now() - startedAt))

// What a load waited for in vain: the server's answer, the page's load event, or the story's last phase.
type Awaited = 'answer' | 'page' | 'story'

const awaitedInVain = async (page: Page, story: StoryToLoad, askedAt: number): Promise<Awaited | undefined> => {
  if (
    !(await isInTime(
      async (): Promise<unknown> => await page.goto(story.url, { waitUntil: 'commit', timeout: STORY_RENDER_MS }),
    ))
  ) {
    return 'answer'
  }
  if (
    !(await isInTime(async (): Promise<void> => {
      await page.waitForLoadState('load', { timeout: leftOf(askedAt) })
    }))
  ) {
    return 'page'
  }
  // Preparing the page counts towards the story's own wait. A page whose script never yields answers nothing, not
  // even that.
  const loadedAt: number = performance.now()
  const isReady: boolean = (await withinLimit(isPrepared(story), STORY_RENDER_MS)) === true
  const isSettled: boolean =
    isReady &&
    (await isInTime(
      async (): Promise<unknown> =>
        await page.waitForFunction(isStoryInPhaseInPage, SETTLED_STORY_PHASES, { timeout: leftOf(loadedAt) }),
    ))
  return isSettled ? undefined : 'story'
}

/**
 * Load a story and wait until it has reached its last phase.
 * @param page the page.
 * @param story the story.
 * @returns undefined once it has, or what the load says of itself when the time ran out.
 */
export const loadStory = async (page: Page, story: StoryToLoad): Promise<string | undefined> => {
  const moment: LoadMoment = momentNow()
  const watch: RequestWatch = watchRequests(page)
  try {
    const awaited: Awaited | undefined = await awaitedInVain(page, story, performance.now())
    if (awaited === undefined) {
      return undefined
    }
    const requests: readonly OpenRequest[] = watch.open()
    return unfinishedLoadText({
      awaited: awaited === 'story' ? 'story' : 'page',
      limitMs: STORY_RENDER_MS,
      // Until the server answers, the page still shows what it loaded before, whose story is not this one.
      progress: awaited === 'answer' ? { hasPreview: false, phase: undefined } : await progressOf(page),
      requests,
      moment,
    })
  } finally {
    watch.stop()
  }
}

const reportedOf = async (report: () => Promise<Visit>): Promise<Visit | undefined> => {
  try {
    return await withinLimit(report(), ANSWER_MS)
  } catch {
    // A page that crashed has nothing to report.
    return undefined
  }
}

/**
 * Take a page off a story that did not finish, so neither its requests nor its scripts run on beside what follows.
 * @param page the page.
 * @param report reads what the browser reported of the story, which also empties its logs for the next page.
 * @returns what the browser reported, or undefined when it did not answer.
 */
export const leaveStory = async (page: Page, report: () => Promise<Visit>): Promise<Visit | undefined> => {
  const reported: Visit | undefined = await reportedOf(report)
  await leavePage(page)
  return reported
}
