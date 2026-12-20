import type { Payload } from 'payload'

export const everyPost = async (payload: Payload): Promise<unknown> =>
  await payload.find({ collection: 'posts' })
