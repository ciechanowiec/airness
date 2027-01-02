import { describe, expect, it } from 'vitest'
import type { RunResult } from '@/exec.js'
import { type BootRequest, type BootRuntime, type BootVerdict, bootImage, parseBootRequest } from '@/run/image-boot.js'
import { answered } from '../helpers/run-result.js'

const REQUEST: BootRequest = {
  image: 'airness-image-ab12:verification',
  containerPort: 3000,
  serverUrl: 'http://localhost:3000',
  serverUrlVariables: ['NEXT_PUBLIC_SERVER_URL'],
  probes: ['/', '/admin'],
  beyond: { undecodable: '/%FF', staticFile: '/file.txt' },
  scan: undefined,
}

const SCANNED: BootRequest = { ...REQUEST, scan: { scanner: 'airness-nuclei:ab12', exemptions: [] } }

const DESCRIPTION: string = JSON.stringify({
  prefix: 'shop-ab12',
  network: 'shop-ab12',
  labels: ['--label=airness.owner.pid=7'],
  variables: ['DATABASE_URL', 'CACHE_URL', 'SIGNING_SECRET'],
  published: [
    { port: 50_001, host: 'shop-ab12-db', containerPort: 5432 },
    { port: 50_002, host: 'shop-ab12-cache', containerPort: 6379 },
  ],
})

const ENVIRONMENT: Readonly<Record<string, string>> = {
  AIRNESS_SERVICES: DESCRIPTION,
  DATABASE_URL: 'postgres://shop:secret@127.0.0.1:50001/shop',
  CACHE_URL: 'redis://localhost:50002',
  SIGNING_SECRET: 'signing-secret',
  HOME: '/home/builder',
}

type Probe = Awaited<ReturnType<BootRuntime['probe']>>

// What Nuclei prints for a scan in which the templates matched, and the statistics it ends with.
const scanned = (...templates: readonly string[]): RunResult => {
  const matches: string = templates
    .map((id: string): string =>
      JSON.stringify({ 'template-id': id, 'matched-at': 'http://localhost:3000/.git/config', info: { name: id } }),
    )
    .join('\n')
  return {
    code: 0,
    stdout: matches,
    output: `${matches}\n{"requests":"1000","errors":"3"}\nTop Status Codes:\n  404: 990`,
  }
}

// An answer with the status, declaring that nothing may store it, and with the headers named.
const status = (code: number, headers: Readonly<Record<string, string>> = {}): Probe => ({
  status: code,
  headers: { 'cache-control': 'no-store', ...headers },
})

/** One docker call the stand-in machine saw, with the variables it was started with. */
interface DockerCall {
  readonly commandArguments: readonly string[]
  readonly environment: Readonly<Record<string, string>>
}

interface Machine {
  readonly runtime: BootRuntime
  readonly calls: readonly DockerCall[]
  readonly asked: readonly string[]
}

interface MachineOptions {
  /** What a probe of the path answers on the given attempt, counting from 0. */
  readonly answer?: (path: string, attempt: number) => Probe
  readonly running?: boolean
  /** What each look at the container's state shows, in order; running once they are over. */
  readonly states?: readonly string[]
  readonly started?: RunResult
  /** What each docker run of the scanner printed, in order. */
  readonly scans?: readonly RunResult[]
  /** What the application answers a request for its body with. */
  readonly body?: string
  readonly environment?: Readonly<Record<string, string>>
}

const SERVED_PORT: number = 41_234

const NETWORKS_FORMAT: string = '{{json .NetworkSettings.Networks}}'

// What docker answers each command with: the services of the run, the started container, its state, its log and scans.
const dockerReplies = (options: MachineOptions): ((commandArguments: readonly string[]) => RunResult) => {
  const scans: Iterator<RunResult, undefined> = (options.scans ?? []).values()
  const states: Iterator<string, undefined> = (options.states ?? []).values()
  const inspected = (format: string): RunResult => {
    if (format === NETWORKS_FORMAT) {
      return answered('{"shop-ab12":{"Aliases":["store"]}}')
    }
    return answered(options.running === false ? 'false 1' : (states.next().value ?? 'true 0'))
  }
  const replies: Readonly<Record<string, (commandArguments: readonly string[]) => RunResult>> = {
    network: ([, action]) => answered(action === 'inspect' ? 'shop-ab12-db shop-ab12-cache ' : ''),
    start: () => options.started ?? answered('container-id'),
    inspect: (commandArguments) => inspected(commandArguments[2] ?? ''),
    logs: () => answered('Error: relation "users" does not exist\n'),
    run: () => scans.next().value ?? scanned('airness-control'),
  }
  return (commandArguments) => replies[commandArguments[0] ?? '']?.(commandArguments) ?? answered('')
}

/* eslint-disable functional/immutable-data -- the stand-in machine records the docker calls and the requests the boot makes, which is what the tests read */
// A machine on which time moves one second a pause, so a boot that never answers reaches its deadline at once.
const machine = (options: MachineOptions = {}): Machine => {
  const calls: DockerCall[] = []
  const asked: string[] = []
  const attempts: Map<string, number> = new Map<string, number>()
  const clock: { now: number } = { now: 0 }
  const reply: (commandArguments: readonly string[]) => RunResult = dockerReplies(options)
  const runtime: BootRuntime = {
    docker: (commandArguments: readonly string[], environment: Readonly<Record<string, string>> = {}): RunResult => {
      calls.push({ commandArguments, environment })
      return reply(commandArguments)
    },
    probe: async (url: string, port: number): Promise<Probe> => {
      asked.push(`${url} on ${String(port)}`)
      const path: string = new URL(url).pathname
      const attempt: number = attempts.get(path) ?? 0
      attempts.set(path, attempt + 1)
      await Promise.resolve()
      return options.answer?.(path, attempt) ?? status(200)
    },
    read: async (): ReturnType<BootRuntime['read']> => {
      await Promise.resolve()
      return { status: 200, location: undefined, body: options.body ?? '' }
    },
    freePort: async (): Promise<number> => {
      await Promise.resolve()
      return SERVED_PORT
    },
    pause: async (milliseconds: number): Promise<void> => {
      clock.now += milliseconds
      await Promise.resolve()
    },
    now: (): number => clock.now,
    environment: options.environment ?? ENVIRONMENT,
  }
  return { runtime, calls, asked }
}
/* eslint-enable functional/immutable-data -- the tests below only read what the stand-in recorded */

// The call that created the container.
const runCall = (recorded: Machine): DockerCall | undefined =>
  recorded.calls.find((call: DockerCall): boolean => call.commandArguments[0] === 'create')

// Every docker command the boot ran, as one line each.
const commandLines = (recorded: Machine): readonly string[] =>
  recorded.calls.map((call: DockerCall): string => call.commandArguments.join(' '))

describe('a boot of the image', () => {
  it('starts the container on a network of its own with the services it reaches there and its served origin', async () => {
    const recorded: Machine = machine()
    expect(await bootImage(REQUEST, recorded.runtime)).toEqual({ ok: true, findings: [] })
    const run: DockerCall | undefined = runCall(recorded)
    expect(run?.commandArguments).toEqual([
      'create',
      '--name=shop-ab12-image',
      '--label=airness.owner.pid=7',
      '--network=shop-ab12-published',
      '--read-only',
      '--tmpfs=/tmp',
      '--cap-drop=ALL',
      '--security-opt=no-new-privileges',
      `--publish=127.0.0.1:${String(SERVED_PORT)}:3000`,
      '--env=DATABASE_URL',
      '--env=CACHE_URL',
      '--env=SIGNING_SECRET',
      '--env=NEXT_PUBLIC_SERVER_URL',
      'airness-image-ab12:verification',
    ])
    expect(run?.environment).toEqual({
      DATABASE_URL: 'postgres://shop:secret@shop-ab12-db:5432/shop',
      CACHE_URL: 'redis://shop-ab12-cache:6379',
      SIGNING_SECRET: 'signing-secret',
      NEXT_PUBLIC_SERVER_URL: 'http://localhost:3000',
    })
    expect(recorded.asked).toEqual([
      `http://localhost:3000/ on ${String(SERVED_PORT)}`,
      `http://localhost:3000/admin on ${String(SERVED_PORT)}`,
    ])
    expect(recorded.calls.at(-1)?.commandArguments).toEqual(['rm', '--force', '--volumes', 'shop-ab12-image'])
  })

  it('rewrites only an address of a published port, whatever loopback name it uses', async () => {
    const recorded: Machine = machine({
      environment: {
        ...ENVIRONMENT,
        DATABASE_URL: 'jdbc:postgresql://[::1]:50001/shop?fallback=127.0.0.1:500010',
        CACHE_URL: 'redis://127.0.0.1:50003',
      },
    })
    await bootImage(REQUEST, recorded.runtime)
    expect(runCall(recorded)?.environment).toMatchObject({
      DATABASE_URL: 'jdbc:postgresql://shop-ab12-db:5432/shop?fallback=127.0.0.1:500010',
      CACHE_URL: 'redis://127.0.0.1:50003',
    })
  })

  it('serves on the host of the declared origin and asks each path of the origin itself', async () => {
    const recorded: Machine = machine()
    await bootImage({ ...REQUEST, serverUrl: 'http://127.0.0.1:8080/shop/', probes: ['/shop/'] }, recorded.runtime)
    expect(recorded.asked).toEqual([`http://127.0.0.1:3000/shop/ on ${String(SERVED_PORT)}`])
    expect(runCall(recorded)?.environment['NEXT_PUBLIC_SERVER_URL']).toBe('http://127.0.0.1:3000')
  })

  it('waits while the application starts and passes once every path answers below 500', async () => {
    const recorded: Machine = machine({
      answer: (path: string, attempt: number): Probe => {
        const code: number = path === '/admin' ? 302 : 404
        return attempt < 2 ? { problem: 'ECONNREFUSED' } : status(code)
      },
    })
    const verdict: BootVerdict = await bootImage(REQUEST, recorded.runtime)
    expect(verdict.ok).toBe(true)
    expect(recorded.asked).toHaveLength(6)
  })

  it('fails an application that answers 500 until the deadline, naming the path and showing its log', async () => {
    const recorded: Machine = machine({
      answer: (path: string): Probe => status(path === '/admin' ? 500 : 200),
    })
    const verdict: BootVerdict = await bootImage(REQUEST, recorded.runtime)
    expect(verdict.ok).toBe(false)
    expect(verdict.findings.slice(0, 2)).toEqual([
      'the application did not answer below 500 within 120 seconds of starting:',
      'GET /admin answered 500',
    ])
    expect(verdict.findings).toContain('| Error: relation "users" does not exist')
    expect(recorded.calls.at(-1)?.commandArguments).toEqual(['rm', '--force', '--volumes', 'shop-ab12-image'])
  })

  it('fails an application whose answers name the software behind them, naming each path', async () => {
    const recorded: Machine = machine({
      answer: (path: string): Probe =>
        status(200, path === '/admin' ? { 'x-powered-by': 'Next.js, Express' } : { server: 'Jetty(12.0.5)' }),
    })
    const verdict: BootVerdict = await bootImage(REQUEST, recorded.runtime)
    expect(verdict).toEqual({
      ok: false,
      findings: [
        expect.stringMatching(/^GET \/: server is "Jetty\(12\.0\.5\)"/u),
        expect.stringMatching(/^GET \/admin: x-powered-by is "Next\.js, Express"/u),
      ],
    })
    expect(recorded.calls.at(-1)?.commandArguments).toEqual(['rm', '--force', '--volumes', 'shop-ab12-image'])
  })

  it('accepts a server header that names no version', async () => {
    const recorded: Machine = machine({ answer: (): Probe => status(200, { server: 'nginx' }) })
    expect(await bootImage(REQUEST, recorded.runtime)).toEqual({ ok: true, findings: [] })
  })

  it('fails an answer that declares no caching, naming the path', async () => {
    const recorded: Machine = machine({
      answer: (path: string): Probe => (path === '/admin' ? { status: 200, headers: {} } : status(200)),
    })
    expect(await bootImage(REQUEST, recorded.runtime)).toEqual({
      ok: false,
      findings: [expect.stringMatching(/^GET \/admin: cache-control must be declared/u)],
    })
  })

  it('fails an answer a shared cache may store although it sets a cookie', async () => {
    const recorded: Machine = machine({
      answer: (): Probe => status(200, { 'cache-control': 'public, max-age=60', 'set-cookie': 'session=abc' }),
    })
    const verdict: BootVerdict = await bootImage(REQUEST, recorded.runtime)
    expect(verdict.ok).toBe(false)
    expect(verdict.findings).toContainEqual(
      expect.stringMatching(/^GET \/: cache-control is "public, max-age=60" on an answer that sets a cookie/u),
    )
  })

  it('accepts a temporary redirect that declares no caching', async () => {
    const recorded: Machine = machine({ answer: (): Probe => ({ status: 302, headers: { location: '/login' } }) })
    expect(await bootImage(REQUEST, recorded.runtime)).toEqual({ ok: true, findings: [] })
  })

  it('names a path that never answered at all', async () => {
    const recorded: Machine = machine({ answer: (): Probe => ({ problem: 'ECONNREFUSED' }) })
    const verdict: BootVerdict = await bootImage(REQUEST, recorded.runtime)
    expect(verdict.findings).toContain('GET / got no answer: ECONNREFUSED')
  })

  it('fails at once, with its log, a container that stopped before it answered', async () => {
    const recorded: Machine = machine({ running: false })
    const verdict: BootVerdict = await bootImage(REQUEST, recorded.runtime)
    expect(verdict.findings[0]).toBe('the container stopped with exit code 1 before it answered')
    expect(verdict.findings).toContain('| Error: relation "users" does not exist')
    expect(verdict.findings.at(-1)).toContain('the container ran with a read-only root filesystem')
    expect(recorded.asked).toEqual([])
  })

  it('fails a container that could not be started, and still removes what may have been created', async () => {
    const recorded: Machine = machine({ started: answered('pull access denied', 125) })
    const verdict: BootVerdict = await bootImage(REQUEST, recorded.runtime)
    expect(verdict).toEqual({ ok: false, findings: ['the container could not be started: pull access denied'] })
    expect(recorded.calls.at(-1)?.commandArguments).toEqual(['rm', '--force', '--volumes', 'shop-ab12-image'])
  })

  it('joins every service to a network that leads nowhere, under its aliases, before the container starts', async () => {
    const recorded: Machine = machine()
    await bootImage(REQUEST, recorded.runtime)
    const lines: readonly string[] = commandLines(recorded)
    expect(lines).toEqual(
      expect.arrayContaining([
        'network create --label=airness.owner.pid=7 shop-ab12-published',
        'network create --label=airness.owner.pid=7 --internal --opt=com.docker.network.bridge.gateway_mode_ipv4=isolated shop-ab12-inner',
        'network connect --alias=store shop-ab12-inner shop-ab12-db',
        'network connect --alias=store shop-ab12-inner shop-ab12-cache',
        'network connect shop-ab12-inner shop-ab12-image',
      ]),
    )
    expect(lines.indexOf('start shop-ab12-image')).toBeGreaterThan(
      lines.indexOf('network connect shop-ab12-inner shop-ab12-image'),
    )
  })

  it('scans nothing when the request names no scanner', async () => {
    const recorded: Machine = machine()
    await bootImage(REQUEST, recorded.runtime)
    expect(commandLines(recorded).filter((line: string): boolean => line.startsWith('run '))).toEqual([])
  })

  it('cuts the application off before it scans it at the declared host and its own port', async () => {
    const recorded: Machine = machine()
    expect(await bootImage(SCANNED, recorded.runtime)).toEqual({ ok: true, findings: [] })
    const lines: readonly string[] = commandLines(recorded)
    const scan: number = lines.findIndex((line: string): boolean => line.startsWith('run '))
    expect(lines.indexOf('network disconnect shop-ab12-published shop-ab12-image')).toBe(scan - 1)
    expect(lines[scan]).toContain('--network=container:shop-ab12-image')
    expect(lines[scan]).toContain('-target http://localhost:3000 ')
  })

  it('scans an application served under a path there, beside its origin', async () => {
    const recorded: Machine = machine()
    await bootImage({ ...SCANNED, serverUrl: 'http://localhost:3000/shop/' }, recorded.runtime)
    const scan: string | undefined = commandLines(recorded).find((line: string): boolean => line.startsWith('run '))
    expect(scan).toContain('-target http://localhost:3000 -target http://localhost:3000/shop/ ')
  })

  it('leaves out of the origin the port its scheme implies', async () => {
    const recorded: Machine = machine()
    await bootImage({ ...REQUEST, containerPort: 80 }, recorded.runtime)
    expect(runCall(recorded)?.environment['NEXT_PUBLIC_SERVER_URL']).toBe('http://localhost')
  })

  it.each([
    ['http://shop.example:3000', ['--add-host=shop.example:127.0.0.1']],
    ['http://shop.localhost:3000', ['--add-host=shop.localhost:127.0.0.1']],
    ['http://localhost:3000', []],
    ['http://127.0.0.1:3000', []],
    ['http://[::1]:3000', []],
  ])('leads the host of %s to the application itself where the container would not', async (serverUrl, hosts) => {
    const recorded: Machine = machine()
    await bootImage({ ...REQUEST, serverUrl }, recorded.runtime)
    const added: readonly string[] | undefined = runCall(recorded)?.commandArguments.filter((argument) =>
      argument.startsWith('--add-host'),
    )
    expect(added).toEqual(hosts)
  })

  it('shows the log of an application a malformed request stopped, instead of scanning it', async () => {
    const recorded: Machine = machine({ states: ['true 0', 'false 1'] })
    const verdict: BootVerdict = await bootImage(SCANNED, recorded.runtime)
    expect(verdict.findings[0]).toMatch(/^the container stopped with exit code 1 before its scan/u)
    expect(verdict.findings).toContain('| Error: relation "users" does not exist')
    expect(commandLines(recorded).filter((line: string): boolean => line.startsWith('run '))).toEqual([])
  })

  it('fails an application the scan matched, beside what its answers already broke', async () => {
    const recorded: Machine = machine({
      answer: (): Probe => status(200, { server: 'Jetty(12.0.5)' }),
      scans: [scanned('airness-control', 'git-config')],
    })
    const verdict: BootVerdict = await bootImage({ ...SCANNED, probes: ['/'] }, recorded.runtime)
    expect(verdict.ok).toBe(false)
    expect(verdict.findings).toEqual([
      expect.stringMatching(/^GET \/: server is "Jetty/u),
      expect.stringMatching(/^git-config matched http:\/\/localhost:3000\/\.git\/config/u),
    ])
  })

  it('shows the log of an application that stopped answering during its scan', async () => {
    const recorded: Machine = machine({ scans: [scanned('airness-control'), scanned()] })
    const verdict: BootVerdict = await bootImage(SCANNED, recorded.runtime)
    expect(verdict.findings[0]).toContain('no longer answered once the scan was over')
    expect(verdict.findings).toContain('| Error: relation "users" does not exist')
  })

  it('fails an application that answers with a stack trace', async () => {
    const recorded: Machine = machine({ body: 'Error: x\n    at run (/app/server.js:10:5)' })
    const verdict: BootVerdict = await bootImage({ ...REQUEST, probes: ['/'] }, recorded.runtime)
    expect(verdict.ok).toBe(false)
    expect(verdict.findings[0]).toContain('with a stack trace')
  })

  it('refuses to start anything when the wrapper described no services', async () => {
    const recorded: Machine = machine({ environment: { DATABASE_URL: 'postgres://127.0.0.1:5432/shop' } })
    const verdict: BootVerdict = await bootImage(REQUEST, recorded.runtime)
    expect(verdict.ok).toBe(false)
    expect(verdict.findings[0]).toContain('start them with withServices from @airness/node/services')
    expect(recorded.calls).toEqual([])
  })
})

describe('a boot request', () => {
  it('is read from the JSON the gate passes, and refused when a field is missing or malformed', () => {
    expect(parseBootRequest(JSON.stringify(REQUEST))).toEqual(REQUEST)
    expect(parseBootRequest(JSON.stringify(SCANNED))).toEqual(SCANNED)
    expect(parseBootRequest(undefined)).toBeUndefined()
    expect(parseBootRequest(JSON.stringify({ ...REQUEST, scan: { scanner: 'x' } }))).toBeUndefined()
    expect(parseBootRequest(JSON.stringify({ ...REQUEST, containerPort: '3000' }))).toBeUndefined()
    expect(parseBootRequest(JSON.stringify({ ...REQUEST, serverUrl: 'not a url' }))).toBeUndefined()
    expect(parseBootRequest(JSON.stringify({ ...REQUEST, probes: [1] }))).toBeUndefined()
    expect(parseBootRequest(JSON.stringify({ ...REQUEST, beyond: {} }))).toBeUndefined()
  })
})
