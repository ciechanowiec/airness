import type { CollectionAfterChangeHook } from 'payload'

export const countPosts: CollectionAfterChangeHook = async ({ doc, req: { payload } }) => {
  await payload.count({ collection: 'posts' })
  return doc
}
