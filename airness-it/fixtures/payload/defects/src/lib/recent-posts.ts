import type { PayloadHandler } from 'payload'

export const recentPosts: PayloadHandler = async (req) =>
  Response.json(await req.payload.find({ collection: 'posts', req, depth: 0, limit: 10 }))
