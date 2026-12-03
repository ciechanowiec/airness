// What a search engine reads: the sitemap of the public pages and the rules for crawling them.
import type { MetadataRoute } from 'next'
import { describe, expect, it } from 'vitest'

import robots from '@/app/robots'
import sitemap from '@/app/sitemap'
import { loadServerEnvironment } from '@/lib/environment'
import type { Category, Media, Post } from '@/payload-types'
import { createCategory, createCover, createPost } from '../helpers/content'

const PURPOSE: string = 'seo'
// Later than every post another spec publishes, so the post of this spec is among the newest the sitemap lists.
const LATER_THAN_EVERY_CLOCK: string = '2300-01-01T00:00:00.000Z'

const ORIGIN: string = loadServerEnvironment().serverUrl

const at = (path: string): string => new URL(path, ORIGIN).href

const addressesOf = (entries: MetadataRoute.Sitemap): readonly string[] =>
  entries.map((entry: MetadataRoute.Sitemap[number]): string => entry.url)

describe('the sitemap', () => {
  it('lists the home page and the list of posts at the public origin', async () => {
    expect(addressesOf(await sitemap())).toEqual(expect.arrayContaining([at('/'), at('/posts')]))
  })

  it('lists a published post with the time it last changed, and every category', async () => {
    const [category, cover]: [Category, Media] = await Promise.all([createCategory(PURPOSE), createCover()])
    const post: Post = await createPost({ category, cover, status: 'published', publishedAt: LATER_THAN_EVERY_CLOCK })
    const entries: MetadataRoute.Sitemap = await sitemap()
    expect(entries).toEqual(
      expect.arrayContaining([
        { url: at(`/posts/${post.slug}`), lastModified: post.updatedAt },
        { url: at(`/categories/${category.slug}`), lastModified: category.updatedAt },
      ]),
    )
  })

  it('leaves a draft out', async () => {
    const [category, cover]: [Category, Media] = await Promise.all([createCategory(PURPOSE), createCover()])
    const draft: Post = await createPost({ category, cover, status: 'draft', publishedAt: LATER_THAN_EVERY_CLOCK })
    expect(addressesOf(await sitemap())).not.toContain(at(`/posts/${draft.slug}`))
  })
})

describe('the crawling rules', () => {
  it('open the site and close the admin panel, the API and the draft previews', () => {
    const rules: MetadataRoute.Robots = robots()
    expect(rules.rules).toEqual({ userAgent: '*', allow: '/', disallow: ['/admin', '/api', '/preview'] })
  })

  it('name the sitemap at the public origin', () => {
    const rules: MetadataRoute.Robots = robots()
    expect(rules.sitemap).toBe(at('/sitemap.xml'))
  })
})
