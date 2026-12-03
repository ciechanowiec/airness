// The sitemap a search engine reads at /sitemap.xml: the home page, the list of posts, every published post and every
// category, at the public origin. It reads the content through src/queries as an anonymous visitor does, so a draft
// never appears in it.
import type { MetadataRoute } from 'next'

import { loadServerEnvironment } from '@/lib/environment'
import type { PageLink } from '@/lib/views'
import { findCategoryLinks } from '@/queries/categories'
import { findPublishedPostLinks } from '@/queries/posts'

// Rendered per request rather than at build time, for the reason the site's pages are: the content and the public origin
// belong to the running server, and the build reaches neither.
export const dynamic: 'force-dynamic' = 'force-dynamic'

export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  const origin: string = loadServerEnvironment().serverUrl
  const at = (href: string): string => new URL(href, origin).href
  const pages: readonly (readonly PageLink[])[] = await Promise.all([findPublishedPostLinks(), findCategoryLinks()])
  return [
    { url: at('/') },
    { url: at('/posts') },
    ...pages.flat().map((page: PageLink) => ({ url: at(page.href), lastModified: page.updatedAt })),
  ]
}
