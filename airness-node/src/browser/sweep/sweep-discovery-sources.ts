// Where discovery finds pages beside the links it follows: the sitemaps of the application, and the stories of
// its auxiliary Storybook servers, each read on a page of its own.
import type { APIResponse, Page } from '@playwright/test'
import {
  type DiscoveredStory,
  onOrigin,
  type SitemapEntries,
  sitemapEntries,
  storiesOfIndex,
  storyLocation,
  storyUrl,
} from '#src/browser/scan/browser-discovery'
import { breakpointEdges } from '#src/browser/scan/browser-viewports'
import { settleForScan } from '#src/browser/settle'
import { projectSettings } from '#src/project-settings'
import { type PageFacts, readPageFacts } from './sweep-page-facts.js'
import { DESKTOP, loadLocation, origin, placeAt, preparePage, type SweepLocation } from './sweep-shared.js'

/**
 * An address read against the application's origin.
 * @param href the address, absolute or relative.
 * @returns the URL, or undefined when it is no address.
 */
export const parseUrl = (href: string): URL | undefined => {
  try {
    return new URL(href, origin)
  } catch {
    return undefined
  }
}

const MAX_SITEMAPS: number = 50

const fetched = async (page: Page, url: string): Promise<APIResponse<unknown> | undefined> => {
  try {
    return await page.request.get(url)
  } catch {
    return undefined
  }
}

const NO_ENTRIES: SitemapEntries = { pages: [], sitemaps: [] }

const sitemapAt = async (page: Page, url: string, read: number): Promise<SitemapEntries> => {
  if (read >= MAX_SITEMAPS || parseUrl(url)?.origin !== origin) {
    return NO_ENTRIES
  }
  const response: APIResponse<unknown> | undefined = await fetched(page, url)
  return response?.ok() === true ? sitemapEntries(await response.text()) : NO_ENTRIES
}

export const sitemapPages = async (
  page: Page,
  urls: readonly string[],
  read: number = 0,
): Promise<readonly string[]> => {
  const [url, ...rest] = urls
  if (url === undefined) {
    return []
  }
  const entries: SitemapEntries = await sitemapAt(page, url, read)
  const local = (locations: readonly string[]): readonly string[] =>
    locations.flatMap((location: string): readonly string[] => {
      const address: string | undefined = onOrigin(location, origin)
      return address === undefined ? [] : [address]
    })
  return [...local(entries.pages), ...(await sitemapPages(page, [...rest, ...local(entries.sitemaps)], read + 1))]
}

export const storiesOf = async (page: Page): Promise<readonly DiscoveredStory[]> => {
  const lists: readonly (readonly DiscoveredStory[])[] = await Promise.all(
    projectSettings.auxiliaryServers.map(async (server): Promise<readonly DiscoveredStory[]> => {
      const serverOrigin: string = new URL(server.url).origin
      const response: APIResponse<unknown> | undefined = await fetched(page, `${serverOrigin}/index.json`)
      if (response?.ok() !== true) {
        return []
      }
      try {
        return storiesOfIndex(await response.json(), serverOrigin) ?? []
      } catch {
        return []
      }
    }),
  )
  return lists.flat()
}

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

// Each story is read on a page of its own, so a story's state cannot reach the next one.
const storyLocationOf = async (page: Page, story: DiscoveredStory): Promise<SweepLocation> => {
  const storyPage: Page = await page.context().newPage()
  try {
    await preparePage(storyPage)
    return await readStoryLocation(storyPage, story)
  } finally {
    await storyPage.close()
  }
}

// Stories are read this many at a time. Each read is one load, independent of the others; the route
// crawl stays sequential, because the routes it visits next depend on the links it has read.
const STORY_CONCURRENCY: number = 4

export const storyLocations = async (
  page: Page,
  stories: readonly DiscoveredStory[],
): Promise<readonly SweepLocation[]> => {
  if (stories.length === 0) {
    return []
  }
  const batch: readonly SweepLocation[] = await Promise.all(
    stories
      .slice(0, STORY_CONCURRENCY)
      .map(async (story: DiscoveredStory): Promise<SweepLocation> => await storyLocationOf(page, story)),
  )
  return [...batch, ...(await storyLocations(page, stories.slice(STORY_CONCURRENCY)))]
}
