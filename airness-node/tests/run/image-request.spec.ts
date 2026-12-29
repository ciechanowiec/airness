import { createServer, type Server, type ServerResponse } from 'node:http'
import type { AddressInfo } from 'node:net'
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import { askOnce, type SentRequest } from '@/run/image-request.js'
import { PROCESS_TIME } from '../helpers/process-time.js'

const ORIGIN: string = 'http://shop.example:3000'

const portOf = (server: Server): number => {
  const address: AddressInfo | string | null = server.address()
  return typeof address === 'object' && address !== null ? address.port : 0
}

describe('one request to a booted application', PROCESS_TIME, () => {
  const cookies: readonly (readonly [string, string])[] = [
    ['Set-Cookie', 'session=abc; Secure'],
    ['Set-Cookie', 'theme=dark; Expires=Wed, 21 Oct 2099 07:28:00 GMT'],
    ['Cache-Control', 'private'],
    ['Cache-Control', 'max-age=60'],
  ]
  const heads: ReadonlyMap<string, (response: ServerResponse) => ServerResponse> = new Map([
    [
      '/moved',
      (response): ServerResponse => response.writeHead(302, { location: '/elsewhere', 'X-Powered-By': 'Express' }),
    ],
    ['/session', (response): ServerResponse => response.writeHead(200, cookies.flat())],
    ['/broken', (response): ServerResponse => response.writeHead(500)],
  ])
  const server: Server = createServer((request, response): void => {
    const { method = '', url = '', headers } = request
    if (url === '/silent') {
      return
    }
    if (url === '/endless') {
      response.write('part')
      return
    }
    heads.get(url)?.(response)
    response.end(`${method} ${url} of ${headers.host ?? ''}`)
  })
  const port = (): number => portOf(server)

  beforeAll(async () => {
    await new Promise<void>((resolve): void => {
      server.listen(0, '127.0.0.1', resolve)
    })
  })

  afterAll(async () => {
    await new Promise<void>((resolve): void => {
      server.close((): void => {
        resolve()
      })
    })
  })

  it('reads the status and the headers in lower case, without following a redirect', async () => {
    expect(await askOnce(`${ORIGIN}/`, port())).toMatchObject({ status: 200 })
    expect(await askOnce(`${ORIGIN}/broken`, port())).toMatchObject({ status: 500 })
    expect(await askOnce(`${ORIGIN}/moved`, port())).toMatchObject({
      status: 302,
      headers: { location: '/elsewhere', 'x-powered-by': 'Express' },
    })
  })

  it('keeps every cookie and every line of a repeated header', async () => {
    expect(await askOnce(`${ORIGIN}/session`, port())).toMatchObject({
      status: 200,
      headers: {
        'set-cookie': 'session=abc; Secure\ntheme=dark; Expires=Wed, 21 Oct 2099 07:28:00 GMT',
        'cache-control': 'private, max-age=60',
      },
    })
  })

  it('names the address it asks, although another port answers it', async () => {
    expect(await askOnce(`${ORIGIN}/shop?a=%25%25`, port())).toMatchObject({
      body: 'GET /shop?a=%25%25 of shop.example:3000',
    })
  })

  it('sends the method, the headers and the body of a request that has them', async () => {
    const sent: SentRequest = { method: 'PUT', headers: { 'content-type': 'text/plain' }, body: 'x' }
    expect(await askOnce(`${ORIGIN}/`, port(), sent)).toMatchObject({ body: 'PUT / of shop.example:3000' })
  })

  it('says how long it waited for an answer that never came, or came in part', async () => {
    expect(await askOnce(`${ORIGIN}/silent`, port(), undefined, 100)).toEqual({ problem: 'nothing within 0.1 seconds' })
    expect(await askOnce(`${ORIGIN}/endless`, port(), undefined, 100)).toEqual({
      problem: 'nothing within 0.1 seconds',
    })
  })

  it('speaks TLS to an https origin, which a server of plain HTTP does not answer', async () => {
    expect(JSON.stringify(await askOnce('https://shop.example/', port()))).toMatch(/^\{"problem":"E[A-Z_]+"\}$/u)
  })

  it('names the error of a connection nothing accepts', async () => {
    const closed: Server = createServer()
    await new Promise<void>((resolve): void => {
      closed.listen(0, '127.0.0.1', resolve)
    })
    const free: number = portOf(closed)
    await new Promise<void>((resolve): void => {
      closed.close((): void => {
        resolve()
      })
    })
    expect(await askOnce(`${ORIGIN}/`, free)).toEqual({ problem: 'ECONNREFUSED' })
  })
})
