// The two servers of the `story-loads` contract, each on the port the harness hands it in PORT: an application of one
// page, or a Storybook of the stories named on the command line. A story holds back at one width alone, which one pass
// of each engine loads once, so its first load there is held up while discovery and every other viewport pass. The page
// asks the server whether to finish, and the server knows how often the engine has loaded the story at that width.
import { createServer, type IncomingMessage, type ServerResponse } from 'node:http'

const ARGUMENT_OFFSET: number = 2
const [role = '', ...stories]: readonly string[] = process.argv.slice(ARGUMENT_OFFSET)

// Only the resting pass, in Chromium, and the engine pass, in Firefox and WebKit, load a story at this width.
const HELD_WIDTH: string = '768'
// The width discovery reads every story at.
const DISCOVERY_WIDTH: string = '1280'

const OK: number = 200
const NOT_FOUND: number = 404

const HEADERS: Readonly<Record<string, string>> = {
  'cache-control': 'no-store',
  'content-security-policy':
    "default-src 'self'; style-src 'self'; script-src 'self'; frame-ancestors 'none'; base-uri 'self'",
  'permissions-policy': 'camera=(), microphone=(), geolocation=()',
  'referrer-policy': 'strict-origin-when-cross-origin',
  'strict-transport-security': 'max-age=31536000',
  'x-content-type-options': 'nosniff',
  'x-frame-options': 'DENY',
}

const documentOf = (title: string, body: string): string =>
  '<!doctype html><html lang="en"><head><meta charset="utf-8">' +
  '<meta name="viewport" content="width=device-width, initial-scale=1">' +
  `<title>${title}</title></head><body>${body}</body></html>`

const HOME: string = documentOf('Story loads', '<main><h1>Story loads</h1><p>The stories are served beside.</p></main>')

// Until it finishes, the story shows a picture with no text alternative, which every engine would report if the
// unfinished page were judged.
const UNFINISHED: string = '<img id="unfinished" src="/dot.svg" width="40" height="40">'

const PREVIEW: string = documentOf(
  'Story',
  `<main id="root"><h1>Story</h1><p>Story text</p>${UNFINISHED}</main><script src="/preview.js"></script>`,
)

const DOT: string =
  '<svg xmlns="http://www.w3.org/2000/svg" width="40" height="40"><rect width="40" height="40" fill="#111"/></svg>'

// The stand-in for Storybook's preview. `never` stays in its phase, `held` waits for an answer that never comes, and
// `blocked` puts a picture that never arrives on the page before it has loaded, so the page's load event never fires.
const PREVIEW_SCRIPT: string = `const kind = (new URLSearchParams(location.search).get('id') ?? '').split('-')[1] ?? ''
const start = () => {
  const render = { phase: 'rendering' }
  globalThis.__STORYBOOK_PREVIEW__ = { currentRender: render }
  return render
}
const finish = (render) => {
  document.getElementById('unfinished').remove()
  render.phase = 'finished'
}
const mayFinish = async () => {
  const response = await fetch('/arrive?kind=' + kind + '&width=' + innerWidth)
  return (await response.json()).isFinishing
}
if (kind === 'blocked' && innerWidth === ${HELD_WIDTH}) {
  start()
  const picture = document.createElement('img')
  picture.src = '/held?picture'
  picture.alt = 'Never arrives'
  document.getElementById('root').append(picture)
} else if (!kind.startsWith('absent')) {
  const render = start()
  mayFinish().then(async (isFinishing) => {
    if (kind === 'held' && !isFinishing) {
      render.phase = 'loading'
      await fetch('/held?data')
    }
    if (isFinishing) {
      finish(render)
    }
  })
}
`

const engineOf = (request: IncomingMessage): string => {
  const agent: string = request.headers['user-agent'] ?? ''
  if (agent.includes('Firefox/')) {
    return 'firefox'
  }
  return agent.includes('Chrome/') ? 'chromium' : 'webkit'
}

const loads: string[] = []

// Counts this load, and answers whether the story may finish.
const isFinishing = (request: IncomingMessage, query: URLSearchParams): boolean => {
  const kind: string = query.get('kind') ?? ''
  const width: string = query.get('width') ?? ''
  const engine: string = engineOf(request)
  const load: string = `${kind} ${engine} ${width}`
  const isFirst: boolean = !loads.includes(load)
  // eslint-disable-next-line functional/immutable-data -- the server counts the loads for as long as it runs
  loads.push(load)
  if (kind === 'early') {
    return !(isFirst && engine === 'chromium' && width === DISCOVERY_WIDTH)
  }
  return width !== HELD_WIDTH || (kind === 'late' && !isFirst)
}

const INDEX: string = JSON.stringify({
  v: 5,
  entries: Object.fromEntries(
    stories.map((story: string): readonly [string, unknown] => {
      const id: string = `fixture-${story}--default`
      return [id, { type: 'story', id, title: `Fixture/${story}`, name: 'Default' }]
    }),
  ),
})

const send = (response: ServerResponse, type: string, body: string): void => {
  response.writeHead(OK, { ...HEADERS, 'content-type': type }).end(body)
}

// The server leaves the fourth request for the page of `stalled` unanswered: discovery makes the first, and the
// text-stress pass one at the phone's width and two at the desktop's.
const STALLED_REQUEST: number = 4
const stalledRequests: string[] = []

const isStalled = (url: URL): boolean => {
  if (url.searchParams.get('id')?.includes('stalled') !== true) {
    return false
  }
  // eslint-disable-next-line functional/immutable-data -- the server counts the requests for as long as it runs
  stalledRequests.push(url.search)
  return stalledRequests.length === STALLED_REQUEST
}

const FILES: Readonly<Record<string, readonly [string, string]>> = {
  '/': ['text/html; charset=utf-8', PREVIEW],
  '/iframe.html': ['text/html; charset=utf-8', PREVIEW],
  '/index.json': ['application/json', INDEX],
  '/preview.js': ['text/javascript', PREVIEW_SCRIPT],
  '/dot.svg': ['image/svg+xml', DOT],
}

const answerStorybook = (request: IncomingMessage, response: ServerResponse, url: URL): void => {
  if (url.pathname === '/held' || isStalled(url)) {
    // Never answered, which is what holds the story up.
    return
  }
  if (url.pathname === '/arrive') {
    send(response, 'application/json', JSON.stringify({ isFinishing: isFinishing(request, url.searchParams) }))
    return
  }
  const file: readonly [string, string] | undefined = FILES[url.pathname]
  if (file === undefined) {
    response.writeHead(NOT_FOUND, HEADERS).end()
  } else {
    send(response, ...file)
  }
}

const answerApp = (response: ServerResponse, url: URL): void => {
  if (url.pathname === '/') {
    send(response, 'text/html; charset=utf-8', HOME)
  } else {
    response.writeHead(NOT_FOUND, HEADERS).end()
  }
}

createServer((request: IncomingMessage, response: ServerResponse): void => {
  const url: URL = new URL(request.url ?? '/', 'http://127.0.0.1')
  if (role === 'storybook') {
    answerStorybook(request, response, url)
  } else {
    answerApp(response, url)
  }
}).listen(Number(process.env['PORT']), '127.0.0.1')
