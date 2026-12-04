import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import type { AddressInfo } from 'node:net'
import { smoke, type Verdict } from '@scripts/smoke'
import { describe, expect, it } from 'vitest'

interface Answer {
  readonly status: number
  readonly location?: string
}

const LOOPBACK: string = '127.0.0.1'
const PROVIDER: string = 'https://provider.example.test/authorize'

const SERVING: Readonly<Record<string, Answer>> = {
  '/actuator/health/readiness': { status: 200 },
  '/': { status: 200 },
  '/oauth2/authorization/app': { status: 302, location: PROVIDER },
}

// An environment that answers every request to a path with the answer given for it.
const environment = (answers: Readonly<Record<string, Answer>>): Server =>
  createServer((request: IncomingMessage, response: ServerResponse): void => {
    const answer: Answer = answers[request.url ?? '/'] ?? { status: 404 }
    response.writeHead(answer.status, answer.location === undefined ? {} : { location: answer.location })
    response.end()
  })

const listen = async (server: Server): Promise<string> => {
  await new Promise<void>((resolve: () => void): void => {
    server.listen(0, LOOPBACK, resolve)
  })
  const address: string | AddressInfo | null = server.address()
  return `http://${LOOPBACK}:${String(typeof address === 'object' && address !== null ? address.port : 0)}`
}

const close = async (server: Server): Promise<void> =>
  new Promise<void>((resolve: () => void): void => {
    server.close((): void => {
      resolve()
    })
  })

// Checks an environment that answers as given, and closes it afterwards.
const verdictOf = async (answers: Readonly<Record<string, Answer>>): Promise<Verdict & { readonly origin: string }> => {
  const server: Server = environment(answers)
  const origin: string = await listen(server)
  try {
    return { ...(await smoke([origin], 0, 0)), origin }
  } finally {
    await close(server)
  }
}

describe('the smoke check of a deployed environment', (): void => {
  it('passes an environment that serves and sends a sign-in on to the provider', async (): Promise<void> => {
    const verdict: Verdict & { readonly origin: string } = await verdictOf(SERVING)
    expect(verdict).toEqual({ exitCode: 0, report: `${verdict.origin} serves.\n`, origin: verdict.origin })
  })

  it('names each check that still fails once the patience runs out', async (): Promise<void> => {
    const verdict: Verdict & { readonly origin: string } = await verdictOf({
      ...SERVING,
      '/actuator/health/readiness': { status: 503 },
      '/oauth2/authorization/app': { status: 302, location: '/login?failed=true' },
    })
    expect(verdict.exitCode).toBe(1)
    expect(verdict.report).toBe(
      `Smoke check failed: ${verdict.origin}/actuator/health/readiness answers 200, but answered 503\n` +
        `Smoke check failed: ${verdict.origin}/oauth2/authorization/app redirects to the identity provider, ` +
        'but answered 302\n',
    )
  })

  it('fails a sign-in that answers without sending the browser anywhere', async (): Promise<void> => {
    const verdict: Verdict = await verdictOf({ ...SERVING, '/oauth2/authorization/app': { status: 302 } })
    expect(verdict.exitCode).toBe(1)
  })

  it('asks again until an environment that is starting serves', async (): Promise<void> => {
    const probe: Server = environment(SERVING)
    const origin: string = await listen(probe)
    await close(probe)
    const server: Server = environment(SERVING)
    const starting: NodeJS.Timeout = setTimeout((): void => {
      server.listen(Number(new URL(origin).port), LOOPBACK)
    }, 100)
    try {
      expect(await smoke([origin], 5000, 20)).toEqual({ exitCode: 0, report: `${origin} serves.\n` })
    } finally {
      clearTimeout(starting)
      await close(server)
    }
  })

  it('fails an environment it cannot reach', async (): Promise<void> => {
    const server: Server = environment(SERVING)
    const origin: string = await listen(server)
    await close(server)
    const verdict: Verdict = await smoke([origin], 0, 0)
    expect(verdict.exitCode).toBe(1)
    expect(verdict.report).toContain('could not be reached')
  })

  it('asks for an origin when none is named', async (): Promise<void> => {
    expect(await smoke([])).toEqual({
      exitCode: 2,
      report: 'Name the origin to check: node scripts/smoke.ts https://app.example.com\n',
    })
  })
})
