// What the image builds are served of an unpublished harness: the packages a registry of this machine holds, answered by
// the script of the container, and a Dockerfile whose every command reads them.

import { mkdirSync, writeFileSync } from 'node:fs'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import path from 'node:path'
import { inspect } from 'node:util'
import { describe, expect, it } from 'vitest'
import { run } from '@/exec.js'
import { asRecord } from '@/json-shapes.js'
import {
  ANSWERING_SCRIPT,
  REGISTRY_CONFIGURATION,
  routedDockerfile,
  SERVED_DIRECTORY,
  type ServedFiles,
  servedFiles,
} from '@/run/image-registry.js'
import { withProject } from '../helpers/image-machine-stand.js'
import { PROCESS_TIME } from '../helpers/process-time.js'

const TARBALL: string = 'the packed harness'
const INTEGRITY: string =
  'sha512-' +
  Buffer.from(new Uint8Array(await crypto.subtle.digest('SHA-512', Buffer.from(TARBALL)))).toString('base64')

/** What the registry of the build answers for a path: a status and a body. */
type Answers = Readonly<Record<string, readonly [number, string]>>

// The registry of the build on a port of this machine, with the line of the .npmrc that leads to it.
const withRegistry = async (
  answers: (address: string) => Answers,
  body: (projectRoot: string) => Promise<void>,
): Promise<void> => {
  const server: Server = createServer((request, response): void => {
    const { port }: AddressInfo = server.address() as AddressInfo
    const [status, text] = answers(`http://127.0.0.1:${String(port)}`)[decodeURIComponent(request.url ?? '')] ?? [
      404,
      '{}',
    ]
    response.writeHead(status).end(text)
  })
  await new Promise<void>((resolve: () => void): void => {
    server.listen(0, '127.0.0.1', resolve)
  })
  const { port }: AddressInfo = server.address() as AddressInfo
  try {
    await withProject({ '.npmrc': `@airness:registry=http://127.0.0.1:${String(port)}/\n` }, body)
  } finally {
    server.close()
  }
}

const documentOf = (address: string): string =>
  JSON.stringify({
    name: '@airness/node',
    versions: {
      '9.8.8-SNAPSHOT': { name: '@airness/node', bin: './bin.js', dist: { tarball: `${address}/packed.tgz` } },
      '9.8.7': { name: '@airness/node', dist: { tarball: `${address}/released.tgz` } },
    },
  })

const served = (address: string): Answers => ({
  '/@airness/node': [200, documentOf(address)],
  '/packed.tgz': [200, TARBALL],
})

describe('the packages served to the image builds', () => {
  it('are the SNAPSHOT versions of the harness, at addresses the builds reach', async () => {
    await withRegistry(served, async (projectRoot: string): Promise<void> => {
      const files: ServedFiles = await servedFiles(projectRoot)
      expect([...files.keys()]).toEqual(['@airness~node', '@airness~node~-~node-9.8.8-SNAPSHOT.tgz'])
      expect(files.get('@airness~node~-~node-9.8.8-SNAPSHOT.tgz')?.toString()).toBe(TARBALL)
      const document: unknown = JSON.parse(files.get('@airness~node')?.toString() ?? '')
      const versions: Record<string, unknown> = asRecord(asRecord(document)['versions'])
      expect(Object.keys(versions)).toEqual(['9.8.8-SNAPSHOT'])
      const { bin, dist }: Record<string, unknown> = asRecord(versions['9.8.8-SNAPSHOT'])
      expect(bin).toBe('./bin.js')
      expect(asRecord(dist)['integrity']).toBe(INTEGRITY)
      expect(String(asRecord(dist)['tarball'])).toMatch(
        /:\/\/airness-registry:4873\/@airness\/node\/-\/node-9\.8\.8-SNAPSHOT\.tgz$/u,
      )
    })
  })

  it('are none where the registry holds no SNAPSHOT', async () => {
    await withRegistry(
      () => ({ '/@airness/node': [200, '{"versions":{"9.8.7":{}}}'] }),
      async (projectRoot: string): Promise<void> => {
        const files: ServedFiles = await servedFiles(projectRoot)
        expect(files.size).toBe(0)
      },
    )
  })

  it.each([
    ['the document', (): Answers => ({ '/@airness/node': [500, ''] })],
    ['the tarball', (address: string): Answers => ({ '/@airness/node': [200, documentOf(address)] })],
  ])('cannot be read while the registry refuses %s', async (_what: string, answers: (address: string) => Answers) => {
    await withRegistry(answers, async (projectRoot: string): Promise<void> => {
      await expect(servedFiles(projectRoot)).rejects.toThrow('while the harness packages of the images were read')
    })
  })

  it.each([
    ['http://reader:hidden@127.0.0.1:9/?key=hidden#', 'http://127.0.0.1:9/ could not be asked'],
    ['reader:hidden@registry', 'a registry without a web address could not be asked'],
  ])('cannot be read from %s, and the error holds no credential', async (registry: string, problem: string) => {
    await withProject({ '.npmrc': `@airness:registry=${registry}\n` }, async (projectRoot: string): Promise<void> => {
      const [outcome] = await Promise.allSettled([servedFiles(projectRoot)])
      expect(inspect(outcome)).toContain(problem)
      expect(inspect(outcome)).not.toContain('hidden')
    })
  })
})

describe('the configuration of a build step', () => {
  it('names the registry for the scope of the harness alone', () => {
    expect(REGISTRY_CONFIGURATION).toBe('@airness:registry=http://airness-registry:4873/\n')
  })
})

const answerTo = async (request: string): Promise<string> => {
  const answers: string[] = []
  await withProject({}, async (root: string): Promise<void> => {
    mkdirSync(path.join(root, 'served'))
    writeFileSync(path.join(root, 'served', '@airness~node'), '{"name":"@airness/node"}')
    writeFileSync(path.join(root, 'secret'), 'kept')
    const script: string = ANSWERING_SCRIPT.split(SERVED_DIRECTORY).join(path.join(root, 'served'))
    // eslint-disable-next-line functional/immutable-data -- what the process printed leaves the project's lifetime
    answers.push(run('sh', ['-c', script], { cwd: root, input: request }).stdout)
    await Promise.resolve()
  })
  return answers.join('')
}

describe('the script of the registry', PROCESS_TIME, () => {
  it.each(['/@airness/node', '/@airness%2fnode', '/@airness%2Fnode'])('answers %s with the file', async (asked) => {
    const answer: string = await answerTo(`GET ${asked} HTTP/1.1\r\nHost: airness-registry\r\n\r\n`)
    expect(answer).toBe('HTTP/1.1 200 OK\r\nContent-Length: 24\r\nConnection: close\r\n\r\n{"name":"@airness/node"}')
  })

  it.each(['/', '/left-pad', '/../secret', '/%2e%2e%2fsecret', '/$(cat secret)'])(
    'finds nothing at %s',
    async (asked) => {
      const answer: string = await answerTo(`GET ${asked} HTTP/1.1\r\nHost: airness-registry\r\n\r\n`)
      expect(answer).toBe('HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n')
    },
  )
})

describe('a Dockerfile that reaches the registry', () => {
  const Mounted: string = 'RUN --mount=type=secret,id=airness-npmrc,target=/run/airness/npmrc,mode=0444,required=true'
  const Named: string = 'ARG NPM_CONFIG_USERCONFIG=/run/airness/npmrc'

  it.each([
    ['a command', 'RUN pnpm install', [Named, `${Mounted} pnpm install`]],
    ['a command in lower case', 'run npm ci', [Named, `${Mounted.replace('RUN', 'run')} npm ci`]],
    ['the JSON form', 'RUN ["npm", "ci"]', [Named, `${Mounted} ["npm", "ci"]`]],
    [
      'a mount of its own',
      'RUN --mount=type=cache,target=/c npm ci',
      [Named, `${Mounted} --mount=type=cache,target=/c npm ci`],
    ],
    ['a continued command', 'RUN a && \\\n  # why\n\n  RUN b', [Named, `${Mounted} a && \\`, '  # why', '', '  RUN b']],
    ['a document', 'RUN <<EOF\nRUN x\nEOF\nRUN y', [Named, `${Mounted} <<EOF`, 'RUN x', 'EOF', Named, `${Mounted} y`]],
    [
      'an indented document',
      'RUN <<-"E"\n\tRUN x\n\tE\nRUN y',
      [Named, `${Mounted} <<-"E"`, '\tRUN x', '\tE', Named, `${Mounted} y`],
    ],
    [
      'a copied document',
      'COPY <<A <<B /\nRUN x\nA\nRUN y\nB\nUSER 1',
      ['COPY <<A <<B /', 'RUN x', 'A', 'RUN y', 'B', 'USER 1'],
    ],
    ['a shift of bits', 'RUN echo $((1<<n))\nRUN y', [Named, `${Mounted} echo $((1<<n))`, Named, `${Mounted} y`]],
    [
      'a word in quotation marks',
      'RUN echo "a <<b c"\nRUN y',
      [Named, `${Mounted} echo "a <<b c"`, Named, `${Mounted} y`],
    ],
  ])('mounts the configuration for %s', (_what: string, instructions: string, routed: readonly string[]) => {
    expect(routedDockerfile(`FROM node:26\n${instructions}\n`)).toBe(['FROM node:26', ...routed, ''].join('\n'))
  })

  it('is left as it stands where it runs no command', () => {
    const dockerfile: string = '# RUN npm ci\nFROM node:26\nCOPY RUN ./\nCMD ["npm", "run", "serve"]\n'
    expect(routedDockerfile(dockerfile)).toBe(dockerfile)
  })
})
