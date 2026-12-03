// The health check a load balancer and the container runtime ask, through Payload's real request pipeline.
import { getPayload, handleEndpoints, type Payload } from 'payload'
import { describe, expect, it } from 'vitest'

import config from '@/payload.config'
import { callApi, OK, ORIGIN } from '../helpers/api'

const SERVICE_UNAVAILABLE: number = 503

// A Payload instance of its own, cached under this key, whose connections to the database are closed, as they are
// for a server that lost its database.
const WITHOUT_DATABASE: string = 'health-without-database'

describe('the health check', () => {
  it('answers ok, never cached, while the database answers', async () => {
    const response: Response = await callApi({ method: 'GET', path: '/health', origin: null })
    expect(response.status).toBe(OK)
    expect(await response.json()).toEqual({ status: 'ok' })
    expect(response.headers.get('cache-control')).toBe('no-store')
  })

  it('answers unavailable, naming nothing more, once the database does not answer', async () => {
    const payload: Payload = await getPayload({ config, key: WITHOUT_DATABASE })
    await payload.db.pool.end()
    const response: Response = await handleEndpoints({
      config,
      payloadInstanceCacheKey: WITHOUT_DATABASE,
      request: new Request(`${ORIGIN}/api/health`),
    })
    expect(response.status).toBe(SERVICE_UNAVAILABLE)
    expect(await response.json()).toEqual({ status: 'unavailable' })
    expect(response.headers.get('cache-control')).toBe('no-store')
  })
})
