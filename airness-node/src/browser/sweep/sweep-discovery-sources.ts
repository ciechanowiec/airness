// Where discovery finds pages beside the links it follows: the sitemaps of the application, and the stories its
// auxiliary Storybook servers list, which `story/story-reads` then loads.
import type { APIResponse, Page } from '@playwright/test'
import { isSkippedSweepRoute } from '#src/browser/scan/a11y'
import {
  type DiscoveredStory,
  onOrigin,
  type SitemapEntries,
  sitemapEntries,
  storiesOfIndex,
} from '#src/browser/scan/browser-discovery'
import { projectSettings } from '#src/project-settings'
import { origin } from './sweep-shared.js'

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

const STATIC_ASSET: RegExp = /\.[a-z\d]+$/iu

/**
 * The route an address is swept under.
 * @param href the address, absolute or relative.
 * @returns its path, or undefined for another origin, a skipped prefix and a static file.
 */
export const toRoute = (href: string): string | undefined => {
  const url: URL | undefined = parseUrl(href)
  if (url?.origin !== origin) {
    return undefined
  }
  return isSkippedSweepRoute(url.pathname) || STATIC_ASSET.test(url.pathname) ? undefined : url.pathname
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
