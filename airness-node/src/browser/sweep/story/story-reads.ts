// Discovery's reading of the stories: each is loaded once on a page of its own for what the passes need to know of it,
// and one that does not finish rendering is loaded once more after the others.
import type { Page } from '@playwright/test'
import {
  type DiscoveredStory,
  inIndexOrder,
  type ReadStory,
  storyLocation,
  storyUrl,
} from '#src/browser/scan/browser-discovery'
import type { BrowserFinding } from '#src/browser/scan/browser-findings'
import { breakpointEdges } from '#src/browser/scan/browser-viewports'
import { settleForScan } from '#src/browser/settle'
import { type PageFacts, readPageFacts } from '#src/browser/sweep/sweep-page-facts'
import { noticeLine } from '#src/browser/sweep/sweep-progress'
import {
  DESKTOP,
  loadLocation,
  placeAt,
  preparePage,
  type SweepLocation,
  type Visit,
} from '#src/browser/sweep/sweep-shared'
import { LOADED_AGAIN_LIMIT } from './set-aside.js'
import {
  failedStory,
  firstLoadNote,
  type StoryTimeout,
  storyTimeoutOf,
  twiceUnfinishedMessage,
  unreadStoriesProblem,
  unrepeatedMessage,
} from './story-timeout.js'

const readStoryLocation = async (page: Page, story: DiscoveredStory): Promise<SweepLocation> => {
  const location: SweepLocation = {
    location: storyLocation(story),
    url: storyUrl(story),
    isStory: true,
    edges: [],
    hasDarkMedia: false,
    controls: 0,
  }
  await loadLocation(page, location, DESKTOP, placeAt(page, location, undefined, 'discovery'))
  await settleForScan(page)
  const facts: PageFacts = await readPageFacts(page)
  return {
    ...location,
    edges: breakpointEdges(facts.mediaTexts),
    hasDarkMedia: facts.hasDarkMedia,
    controls: facts.controls,
  }
}

/** A story that did not finish: the load that gave up on it, and what the browser reported. */
interface UnfinishedRead {
  readonly story: DiscoveredStory
  readonly timeout: StoryTimeout
  readonly reported: Visit
}

/** What reading one story came to. */
type StoryRead = ReadStory<SweepLocation> | UnfinishedRead

const isUnfinished = (read: StoryRead): read is UnfinishedRead => 'timeout' in read

const readOrTimeout = async (page: Page, story: DiscoveredStory): Promise<StoryRead> => {
  try {
    return { story, read: await readStoryLocation(page, story) }
  } catch (error: unknown) {
    const timeout: StoryTimeout | undefined = storyTimeoutOf(error)
    if (timeout === undefined) {
      throw error
    }
    return { story, timeout, reported: await timeout.leave() }
  }
}

// Each story is read on a page of its own, so a story's state cannot reach the next one.
const storyRead = async (page: Page, story: DiscoveredStory): Promise<StoryRead> => {
  const storyPage: Page = await page.context().newPage()
  try {
    await preparePage(storyPage)
    return await readOrTimeout(storyPage, story)
  } finally {
    await storyPage.close()
  }
}

// Stories are read this many at a time. Each read is one load, independent of the others; the route
// crawl stays sequential, because the routes it visits next depend on the links it has read.
const STORY_CONCURRENCY: number = 4

const unfinishedOf = (reads: readonly StoryRead[]): readonly UnfinishedRead[] =>
  reads.filter((read: StoryRead): read is UnfinishedRead => isUnfinished(read))

// Stops once more stories did not finish than are loaded again: the run has failed by then, and a Storybook that is
// broken would hold every other story up for as long as it held these.
const storyReads = async (
  page: Page,
  stories: readonly DiscoveredStory[],
  earlier: readonly StoryRead[],
): Promise<readonly StoryRead[]> => {
  if (stories.length === 0 || unfinishedOf(earlier).length > LOADED_AGAIN_LIMIT) {
    return earlier
  }
  const batch: readonly StoryRead[] = await Promise.all(
    stories
      .slice(0, STORY_CONCURRENCY)
      .map(async (story: DiscoveredStory): Promise<StoryRead> => await storyRead(page, story)),
  )
  return await storyReads(page, stories.slice(STORY_CONCURRENCY), [...earlier, ...batch])
}

/** What the loads of one story that did not finish at first came to: read after all, or failed. */
interface SecondRead {
  readonly reads: readonly ReadStory<SweepLocation>[]
  readonly findings: readonly BrowserFinding[]
  readonly notes: readonly string[]
}

const failedRead = ({ timeout, reported }: UnfinishedRead, message: string): SecondRead => {
  const { findings, notes }: Visit = failedStory(timeout, message, reported)
  return { reads: [], findings, notes }
}

const secondRead = async (page: Page, first: UnfinishedRead): Promise<SecondRead> => {
  const { details }: StoryTimeout = first.timeout
  const second: StoryRead = await storyRead(page, first.story)
  if (isUnfinished(second)) {
    return failedRead(second, twiceUnfinishedMessage(details, second.timeout.details))
  }
  const note: string = firstLoadNote(`discovery of ${second.read.location}`, details)
  console.info(noticeLine(note))
  return { reads: [second], findings: [], notes: [note] }
}

/** The stories discovery read, and what it says of those that did not finish or were not read. */
export interface StoryFinds {
  /** The stories the passes visit; one that did not finish is not among them, since no pass could judge it. */
  readonly stories: readonly DiscoveredStory[]
  /** Where those stories are and what was read of them. */
  readonly locations: readonly SweepLocation[]
  /** How many stories were loaded, whether or not they finished. */
  readonly loaded: number
  readonly findings: readonly BrowserFinding[]
  readonly notes: readonly string[]
  /** Why the reading is incomplete, if it is. */
  readonly problems: readonly string[]
}

/**
 * Read every story's page for what the passes need of it. A story that does not finish rendering is read once more
 * after all the others, alone, since no pass starts before discovery ends. Past the limit of such stories, none is,
 * and the stories still unread stay so.
 * @param page the discovery test's page.
 * @param stories the stories, in index order.
 * @returns the stories read, in index order, a finding for each that did not finish, a note for each that did on its
 * second load, and a problem when some stay unread.
 */
export const storyLocations = async (page: Page, stories: readonly DiscoveredStory[]): Promise<StoryFinds> => {
  const first: readonly StoryRead[] = await storyReads(page, stories, [])
  const unfinished: readonly UnfinishedRead[] = unfinishedOf(first)
  const again: readonly SecondRead[] = await unfinished
    .slice(0, LOADED_AGAIN_LIMIT)
    .reduce(
      async (earlier: Promise<readonly SecondRead[]>, read: UnfinishedRead): Promise<readonly SecondRead[]> => [
        ...(await earlier),
        await secondRead(page, read),
      ],
      Promise.resolve<readonly SecondRead[]>([]),
    )
  const settled: readonly SecondRead[] = [
    ...again,
    ...unfinished
      .slice(LOADED_AGAIN_LIMIT)
      .map(
        (read: UnfinishedRead): SecondRead =>
          failedRead(read, unrepeatedMessage(read.timeout.details, LOADED_AGAIN_LIMIT)),
      ),
  ]
  const reads: readonly ReadStory<SweepLocation>[] = inIndexOrder(stories, [
    ...first.flatMap((read: StoryRead): readonly ReadStory<SweepLocation>[] => (isUnfinished(read) ? [] : [read])),
    ...settled.flatMap((read: SecondRead): readonly ReadStory<SweepLocation>[] => read.reads),
  ])
  return {
    stories: reads.map(({ story }: ReadStory<SweepLocation>): DiscoveredStory => story),
    locations: reads.map(({ read }: ReadStory<SweepLocation>): SweepLocation => read),
    loaded: first.length,
    findings: settled.flatMap((read: SecondRead): readonly BrowserFinding[] => read.findings),
    notes: settled.flatMap((read: SecondRead): readonly string[] => read.notes),
    problems: first.length === stories.length ? [] : [unreadStoriesProblem(first.length, stories.length)],
  }
}
