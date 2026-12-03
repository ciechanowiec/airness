// Answers whether the server can serve: a load balancer and the container runtime ask it, and take a server out of
// service while it says no.
//
// It counts the categories, one cheap query that needs the database to answer, and says only whether that worked, so
// an anonymous caller learns nothing of the content. The count runs with the caller's access, like every Local API
// call an endpoint makes, and an anonymous caller may read the categories. Every answer under /api is kept out of every
// cache by next.config.ts, and this one says so itself as well, for a caller that reaches the handler another way.
import type { Endpoint, PayloadHandler, PayloadRequest } from 'payload'

const OK: number = 200
const SERVICE_UNAVAILABLE: number = 503

const isDatabaseAnswering = async (req: PayloadRequest): Promise<boolean> => {
  try {
    await req.payload.count({ collection: 'categories', overrideAccess: false, req })
    return true
  } catch (error: unknown) {
    req.payload.logger.error({ err: error }, 'The database did not answer the health check')
    return false
  }
}

const answer = (status: number, state: string): Response =>
  Response.json({ status: state }, { status, headers: { 'Cache-Control': 'no-store' } })

const health: PayloadHandler = async (req) =>
  (await isDatabaseAnswering(req)) ? answer(OK, 'ok') : answer(SERVICE_UNAVAILABLE, 'unavailable')

/** `GET /api/health`. */
export const healthEndpoint: Endpoint = { path: '/health', method: 'get', handler: health }
