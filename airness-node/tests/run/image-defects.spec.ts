import { describe, expect, it } from 'vitest'
import { defectFindings, type Read } from '@/run/image-defects.js'

type Reading = Awaited<ReturnType<Read>>
type ReadingRequest = Parameters<Read>[1]

const ORIGIN: string = 'http://localhost:41234'

const page = (body: string, status: number = 200): Reading => ({ status, location: undefined, body })

const NOTHING: Reading = page('Not found', 404)

// What an application gets wrong at `/`, by the address asked and, for a request with a body, its method.
const defects = async (answers: Readonly<Record<string, Reading>>): Promise<readonly string[]> =>
  await defectFindings(
    async (url: string, request?: ReadingRequest): Promise<Reading> => {
      await Promise.resolve()
      const asked: string = url.replace(ORIGIN, '')
      return answers[request === undefined ? asked : `${request.method} ${asked}`] ?? NOTHING
    },
    ORIGIN,
    ['/'],
    { undecodable: '/_next/%FF', staticFile: '/file.txt' },
  )

const MAP: Reading = page('{"version":3,"sources":["a.ts"],"mappings":"AAAA"}')

describe('a stack trace', () => {
  it.each([
    ['Java', 'java.lang.IllegalStateException: x\n\tat org.sample.Shop.open(Shop.java:12)'],
    ['a lambda of Java', 'x\n\tat org.sample.Shop.lambda$open$0(Shop.java:12)'],
    ['an inner class of Java', 'x\n\tat org.sample.Shop$Till.open(Shop.java:12)'],
    ['a module of Java', 'x\n\tat java.base/java.lang.Thread.run(Thread.java:1583)'],
    ['Kotlin', 'x\n\tat org.sample.ShopKt.main(Shop.kt:3)'],
    ['Node.js', 'Error: x\n    at open (/app/server.js:10:5)'],
    ['an anonymous function of Node.js', 'Error: x\n    at /app/server.js:10:5'],
    ['a module of Node.js itself', 'x\n    at async run (node:internal/process/task_queues:104:5)'],
    ['a file address', 'x\n    at open (file:///app/server.js:10:5)'],
    ['Node.js inside JSON', String.raw`{"stack":"Error: x\n    at open (/app/server.js:10:5)"}`],
    ['Java inside JSON', String.raw`{"trace":"x\n\tat org.sample.Shop.open(Shop.java:12)"}`],
    ['Python', 'Traceback (most recent call last):\n  File "/app/shop.py", line 3, in open'],
    [
      'Node.js on the error page of Express',
      '<pre>SyntaxError: x<br> &nbsp; &nbsp;at parse (/app/body-parser/json.js:92:19)</pre>',
    ],
    ['Python inside HTML', '<pre>x\n  File &quot;/app/shop.py&quot;, line 3, in open</pre>'],
  ])('of %s is recognized', async (_what: string, body: string) => {
    expect(await defects({ '/%25%25': page(body, 400) })).toEqual([expect.stringContaining('with a stack trace')])
  })

  it.each([
    ['a sentence', 'Meet us at the shop (open 10:00 to 18:30)'],
    ['a line that begins alike', '<p>\nat 10:30:00 the shop opens (Main Street)</p>'],
    ['a file name alone', 'The file Shop.java:12 is missing'],
    ['an error without a trace', '{"errors":[{"message":"Something went wrong."}]}'],
  ])('is not read into %s', async (_what: string, body: string) => {
    expect(await defects({ '/%25%25': page(body, 400) })).toEqual([])
  })
})

describe('what an application gets wrong', () => {
  it('is nothing when a malformed request is refused with a message', async () => {
    expect(await defects({ 'POST /': page('Unsupported', 415), '/%25%25': page('Bad Request', 400) })).toEqual([])
  })

  it.each([500, 502, 503])('is a failure of its own where a malformed request is answered %d', async (code: number) => {
    expect(await defects({ 'PUT /': page('Internal Server Error', code), '/%25%25': page('', 499) })).toEqual([
      expect.stringContaining(
        `/: a PUT of a form with a broken escape is answered ${String(code)}, as a failure of the application`,
      ),
    ])
  })

  it.each([
    ['/%25%25', 'GET with an address that names nothing'],
    ['PUT /', 'PUT of a form with a broken escape'],
  ])('is a stack trace answered to %s', async (request: string, what: string) => {
    const findings: readonly string[] = await defects({
      [request]: page('x\n\tat org.sample.Shop.open(Shop.java:12)', 500),
    })
    expect(findings).toEqual([expect.stringContaining(`/: a ${what} is answered 500 with a stack trace`)])
  })

  it.each([
    ['/_next/%FF', '/_next/%FF: a GET with an undecodable address is answered 500'],
    ['POST /file.txt', '/file.txt: a POST to a static file is answered 500'],
  ])(
    'is a failure of its own where %s is answered 500, beside every page',
    async (request: string, finding: string) => {
      expect(await defects({ [request]: page('Internal Server Error', 500) })).toEqual([
        expect.stringContaining(finding),
      ])
    },
  )

  it('asks no static file of an application that ships none, and asks beside the pages once', async () => {
    const asked: string[] = []
    const read: Read = async (url: string, request?: ReadingRequest): Promise<Reading> => {
      // eslint-disable-next-line functional/immutable-data -- what the application was asked is what this reads
      asked.push(`${request?.method ?? 'GET'} ${url.replace(ORIGIN, '')}`)
      await Promise.resolve()
      return NOTHING
    }
    await defectFindings(read, ORIGIN, ['/', '/en'], { undecodable: '/%FF', staticFile: undefined })
    expect(asked.filter((request: string): boolean => request.endsWith('%FF'))).toEqual(['GET /%FF'])
    expect(asked.filter((request: string): boolean => request.startsWith('POST'))).toHaveLength(4)
  })

  it('is the source map a script of the page names, found past a redirect', async () => {
    const findings: readonly string[] = await defects({
      '/': { status: 307, location: '/en', body: '' },
      '/en': page('<script async src="/_next/a.js?v=1&amp;w=2"></script><script src="/_next/b.js"></script>'),
      '/_next/a.js?v=1&w=2': page('run()\n//# sourceMappingURL=a.js.map'),
      '/_next/b.js': page('run()\n/*# sourceMappingURL=b.js.map*/'),
      '/_next/a.js.map': MAP,
      '/_next/b.js.map': MAP,
    })
    expect(findings).toEqual([expect.stringMatching(/^\/: 2 script\(s\) .* such as \/_next\/a\.js\.map,/u)])
  })

  it('is no source map that is not served, or is a page of the application', async () => {
    const script: Reading = page('run()\n//# sourceMappingURL=a.js.map')
    const html: Reading = page('<script src="/a.js"></script>')
    expect(await defects({ '/': html, '/a.js': script })).toEqual([])
    expect(await defects({ '/': html, '/a.js': script, '/a.js.map': page('<html></html>') })).toEqual([])
  })

  it('leaves the scripts and the redirects of another origin alone', async () => {
    expect(await defects({ '/': page('<script src="https://cdn.example/a.js"></script>') })).toEqual([])
    expect(await defects({ '/': { status: 302, location: 'https://login.example/', body: '' } })).toEqual([])
  })

  it('ends at a redirect that leads back to itself', async () => {
    expect(await defects({ '/': { status: 302, location: '/', body: '' } })).toEqual([])
  })

  it.each([
    ['base64', 'data:application/json;base64,'],
    ['base64 and its encoding', 'data:application/json;charset=utf-8;base64,'],
  ])('is a source map a script holds inline in %s', async (_what: string, prefix: string) => {
    const inline: string = Buffer.from('{"version":3,"mappings":"AAAA"}').toString('base64')
    const answers: Readonly<Record<string, Reading>> = {
      '/': page('<script src="/a.js"></script>'),
      '/a.js': page(`run()\n//# sourceMappingURL=${prefix}${inline}`),
    }
    expect(await defects(answers)).toEqual([expect.stringContaining('such as /a.js,')])
    const empty: Reading = page(`run("sourceMappingURL=${prefix}")`)
    expect(await defects({ ...answers, '/a.js': empty })).toEqual([])
  })

  it.each(['<script src=/a.js></script>', '<script src=/a.js defer></script>'])(
    'is the source map of a script named without quotes, as in %s',
    async (html: string) => {
      const script: Reading = page('run()\n//# sourceMappingURL=a.js.map')
      expect(await defects({ '/': page(html), '/a.js': script, '/a.js.map': MAP })).toHaveLength(1)
    },
  )

  it('is unknown, and so a finding, where the application did not answer', async () => {
    const silent: Reading = { problem: 'ECONNRESET' }
    const html: Reading = page('<script src="/a.js"></script>')
    const script: Reading = page('run()\n//# sourceMappingURL=a.js.map')
    expect(await defects({ '/': silent })).toEqual(['/: / got no answer: ECONNRESET'])
    expect(await defects({ '/': html, '/a.js': silent })).toEqual(['/: /a.js got no answer: ECONNRESET'])
    expect(await defects({ '/': html, '/a.js': script, '/a.js.map': silent })).toEqual([
      '/: /a.js.map got no answer: ECONNRESET',
    ])
    expect(await defects({ 'POST /': silent })).toEqual([
      expect.stringMatching(/^\/: a POST of a multipart body without a boundary got no answer: ECONNRESET; /u),
      expect.stringMatching(/^\/: a POST of a truncated JSON body got no answer: ECONNRESET; /u),
    ])
  })
})
