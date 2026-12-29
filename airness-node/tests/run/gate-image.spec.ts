import { describe, expect, it } from 'vitest'
import type { RunResult } from '@/exec.js'
import type { GateResult } from '@/gate-result.js'
import type { Member } from '@/project.js'
import { doesInstallPackages, isDockerfile, memberDockerfiles } from '@/run/dockerfiles.js'
import { image } from '@/run/gate-image.js'
import type { BootRequest, BootVerdict } from '@/run/image-boot.js'
import { scannerBuild } from '@/run/image-scanner.js'
import { readSettings } from '@/settings.js'
import {
  answered,
  configured,
  DOCKERFILE,
  type Machine,
  NUCLEI,
  SCANNER_ID,
  stand,
  withProject,
} from '../helpers/image-machine-stand.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt } from '../helpers/temporary-project.js'

const SERVED_SETTINGS: Readonly<Record<string, unknown>> = {
  serve: 'serve',
  serverUrl: 'http://127.0.0.1:8080',
  serverUrlVariables: ['APP_ORIGIN'],
}

const SERVED: Readonly<Record<string, unknown>> = {
  airness: SERVED_SETTINGS,
  scripts: { serve: 'node server.ts' },
}

// An image whose build installs the member's packages from a registry.
const INSTALLING: string =
  'FROM node:26-alpine\nCOPY package.json pnpm-lock.yaml ./\nRUN corepack enable && pnpm install --frozen-lockfile\n' +
  'EXPOSE 3000\n'

describe('the Dockerfiles that build a member', PROCESS_TIME, () => {
  it.each([
    'RUN npm ci',
    'RUN npm install',
    'RUN npm i --omit=dev',
    'RUN pnpm install --frozen-lockfile',
    'RUN pnpm i',
    'RUN pnpm add left-pad',
    'RUN pnpm fetch',
    'RUN pnpm deploy --filter=web /out',
    'RUN yarn',
    'RUN yarn install --immutable',
    'RUN yarn add left-pad',
    'RUN bun install',
    'RUN bun i',
    'RUN bun add left-pad',
    'RUN corepack enable && pnpm install',
    'run npm ci',
    'RUN apk add --no-cache git \\\n    && npm ci',
  ])('reads %j as a build that installs packages', (instruction: string) => {
    expect(doesInstallPackages(`FROM node:26-alpine\n${instruction}\n`)).toBe(true)
  })

  it.each([
    'COPY package.json ./',
    'RUN node --version',
    'RUN apk add --no-cache git',
    '# RUN npm ci',
    'CMD ["npm", "start"]',
    'RUN npm run build',
    'RUN yarnpkg-checker --version',
  ])('reads %j as a build that installs no package', (instruction: string) => {
    expect(doesInstallPackages(`FROM node:26-alpine\n${instruction}\n`)).toBe(false)
  })

  it('recognises the three spellings of a Dockerfile', () => {
    expect(['Dockerfile', 'docker/Dockerfile.web', 'web.Dockerfile'].every(isDockerfile)).toBe(true)
    expect(isDockerfile('docker/compose.yaml')).toBe(false)
  })

  it('are those in its own directory, without those of a member nested in it or of the dev container', async () => {
    await withProject(
      {
        Dockerfile: DOCKERFILE,
        'deploy/web.Dockerfile': DOCKERFILE,
        'site/Dockerfile': DOCKERFILE,
        '.devcontainer/Dockerfile': DOCKERFILE,
      },
      async (root: string): Promise<void> => {
        expect(memberDockerfiles({ ...memberAt(root), siblingPaths: ['site'] })).toEqual([
          'deploy/web.Dockerfile',
          'Dockerfile',
        ])
        await Promise.resolve()
      },
    )
  })
})

describe('the image gate', PROCESS_TIME, () => {
  it('does not apply to a member without a Dockerfile', async () => {
    await withProject({ 'package.json': '{}' }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const result: GateResult = await image(memberAt(root, SERVED), undefined, machine)
      expect(result.isApplicable).toBe(false)
      expect(recorded.built).toEqual([])
    })
  })

  // A SNAPSHOT harness package is served only by the build's loopback registry, which no Docker build can reach.
  it.each([
    { block: 'devDependencies', name: '@airness/node' },
    { block: 'dependencies', name: '@airness/node' },
  ])('waits for a released harness while $block names $name at a SNAPSHOT version', async ({ block, name }) => {
    await withProject({ Dockerfile: INSTALLING }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const result: GateResult = await image(
        memberAt(root, {
          ...SERVED,
          [block]: { [name]: '9.8.8-SNAPSHOT' },
        }),
        undefined,
        machine,
      )
      expect(result.isApplicable).toBe(false)
      expect(result.summary).toContain(`${name}@9.8.8-SNAPSHOT`)
      expect(recorded.built).toEqual([])
    })
  })

  // An image that installs nothing reaches no registry, so a SNAPSHOT harness keeps nothing from building it.
  it('builds and boots an image that installs no package while the harness is a SNAPSHOT', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const result: GateResult = await image(
        memberAt(root, { ...SERVED, devDependencies: { '@airness/node': '9.8.8-SNAPSHOT' } }),
        undefined,
        machine,
      )
      expect(result.ok).toBe(true)
      expect(recorded.built).toEqual(['Dockerfile=airness-image-0:verification'])
    })
  })

  it('builds only the Dockerfiles that install no package while the harness is a SNAPSHOT, and names the rest', async () => {
    await withProject({ Dockerfile: INSTALLING, 'web.Dockerfile': DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const result: GateResult = await image(
        memberAt(root, { ...SERVED, devDependencies: { '@airness/node': '9.8.8-SNAPSHOT' } }),
        undefined,
        machine,
      )
      expect(result.ok).toBe(true)
      expect(recorded.built).toEqual(['web.Dockerfile=airness-image-0:verification'])
      expect(result.summary).toContain('Dockerfile installs packages, and is built once the harness is released')
    })
  })

  it.each([
    { what: 'a released harness', dependencies: { '@airness/node': '1.0.11' } },
    {
      what: 'a SNAPSHOT of a package that is not the harness',
      dependencies: { 'left-pad': '1.0.0-SNAPSHOT' },
    },
  ])('builds and boots the image of a member that installs $what', async ({ dependencies }) => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const result: GateResult = await image(
        memberAt(root, { ...SERVED, devDependencies: dependencies }),
        undefined,
        machine,
      )
      expect(result.ok).toBe(true)
      expect(recorded.built).toEqual(['Dockerfile=airness-image-0:verification'])
    })
  })

  it('builds and boots the image of a served member against empty services, and removes it', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const result: GateResult = await image(memberAt(root, SERVED), undefined, machine)
      expect(result.ok).toBe(true)
      expect(result.summary).toBe('every Dockerfile (Dockerfile) builds an image that boots against empty services')
      expect(recorded.boots).toEqual([
        {
          image: 'airness-image-0:verification',
          containerPort: 3000,
          serverUrl: 'http://127.0.0.1:8080',
          serverUrlVariables: ['APP_ORIGIN'],
          probes: ['/'],
          scan: { scanner: SCANNER_ID, exemptions: [] },
        },
      ])
      expect(recorded.removed).toEqual(['airness-image-0:verification'])
    })
  })

  it('scans with one scanner it builds first, and hands it the matches the project declared harmless', async () => {
    const files: Readonly<Record<string, string>> = {
      Dockerfile: DOCKERFILE,
      'worker.Dockerfile': DOCKERFILE,
    }
    await withProject(files, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const scanExemptions: readonly unknown[] = [
        { pattern: 'git-config /docs/config', reason: 'a page of the manual' },
        { pattern: 'generic-env /.env' },
      ]
      await image(
        memberAt(root, {
          ...SERVED,
          airness: { ...SERVED_SETTINGS, scanExemptions },
        }),
        undefined,
        machine,
      )
      expect(recorded.events.filter((event: string): boolean => event.startsWith('scanner '))).toHaveLength(1)
      expect(recorded.events[0]).toBe(`scanner ${scannerBuild(NUCLEI).tag}`)
      // The scan names the image by its ID, never by a tag anything on the machine can move.
      expect(recorded.boots.map((request: BootRequest) => request.scan?.scanner)).toEqual([SCANNER_ID, SCANNER_ID])
      expect(recorded.boots.map((request: BootRequest) => request.scan?.exemptions)).toEqual([
        ['git-config /docs/config'],
        ['git-config /docs/config'],
      ])
    })
  })

  it('fails before it builds any image when the scanner cannot be built', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand({
        scannerBuilt: answered('no route to host', 1),
      })
      const result: GateResult = await image(memberAt(root, SERVED), undefined, machine)
      expect(result.findings).toEqual([
        'the scanner of the running application could not be built (docker build exited 1):',
        '| no route to host',
      ])
      expect(recorded.built).toEqual([])
    })
  })

  it('fails a verification that names no scanner, and scans nothing outside one', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand({ nuclei: undefined })
      const verified: GateResult = await image(memberAt(root, SERVED), { evidenceDirectory: root }, machine)
      expect(verified.findings).toEqual([
        expect.stringContaining('AIRNESS_NUCLEI_IMAGE and AIRNESS_NUCLEI_TEMPLATES name no scanner'),
      ])
      const alone: GateResult = await image(memberAt(root, SERVED), undefined, machine)
      expect(alone.ok).toBe(true)
      expect(recorded.boots.map((request: BootRequest) => request.scan)).toEqual([undefined])
    })
  })

  it('builds no scanner for a member that serves no application', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      await image(memberAt(root, {}), undefined, machine)
      expect(recorded.events).toEqual(['remove airness-image-0:verification'])
    })
  })

  it('asks the paths a stack layer names beside the path of the declared origin', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const layered: Member = {
        ...memberAt(root, SERVED),
        settings: readSettings(
          {
            airness: {
              ...SERVED_SETTINGS,
              serverUrl: 'http://127.0.0.1:8080/site',
            },
          },
          [
            {
              generatedArtefacts: [],
              frameworkGlue: [],
              javascriptRuntimes: [],
              imageProbes: ['/admin', '/site'],
            },
          ],
        ),
      }
      await image(layered, undefined, machine)
      expect(recorded.boots[0]?.probes).toEqual(['/site', '/admin'])
    })
  })

  it('only builds the image of a member that serves nothing', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const result: GateResult = await image(memberAt(root), undefined, machine)
      expect(result.summary).toBe('every Dockerfile (Dockerfile) builds')
      expect(recorded.boots).toEqual([])
      expect(recorded.removed).toHaveLength(1)
    })
  })

  it('fails an image that does not build, with the end of what docker printed, and removes no image', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand({
        build: (): RunResult => answered('#7 [runner 3/6] COPY --from=builder /app/public ./public\nnot found', 1),
      })
      const result: GateResult = await image(memberAt(root, SERVED), undefined, machine)
      expect(result.ok).toBe(false)
      expect(result.findings).toEqual([
        "Dockerfile: the image does not build from the node project's directory with no build argument and no " +
          'service (docker build exited 1):',
        '| #7 [runner 3/6] COPY --from=builder /app/public ./public',
        '| not found',
      ])
      expect(recorded.boots).toEqual([])
      expect(recorded.removed).toEqual([])
    })
  })

  it.each([
    ['null', 'exposes no TCP port'],
    ['{"53/udp":{}}', 'exposes no TCP port'],
    ['{"8080/tcp":{},"8081/tcp":{}}', 'exposes the TCP ports 8080, 8081'],
  ])('refuses to guess the port of an image whose ports are %s', async (exposed: string, finding: string) => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand({
        configured: answered(configured('1000', exposed)),
      })
      const result: GateResult = await image(memberAt(root, SERVED), undefined, machine)
      expect(result.findings[0]).toContain(finding)
      expect(recorded.boots).toEqual([])
    })
  })

  it('fails an image that cannot be inspected', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine }: Machine = stand({
        configured: answered('No such image', 1),
      })
      const result: GateResult = await image(memberAt(root, SERVED), undefined, machine)
      expect(result.findings).toEqual(['Dockerfile: the built image could not be inspected: No such image'])
    })
  })

  it('reports what the boot found under the Dockerfile it judged', async () => {
    const verdict: BootVerdict = {
      ok: false,
      findings: ['GET /admin answered 500'],
    }
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine }: Machine = stand({
        boot: { verdict, result: answered('', 1) },
      })
      const result: GateResult = await image(memberAt(root, SERVED), undefined, machine)
      expect(result.findings).toEqual([
        'Dockerfile: the image does not pass its boot against empty services:',
        '  GET /admin answered 500',
      ])
    })
  })

  it.each([
    ['', 'neither its final stage nor its base image sets USER'],
    ['root', 'it sets USER root'],
    ['0', 'it sets USER 0'],
    ['0:0', 'it sets USER 0:0'],
    ['root:root', 'it sets USER root:root'],
  ])('fails an image that runs as root when its user is "%s"', async (user: string, cause: string) => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand({ configured: answered(configured(user, 'null')) })
      const result: GateResult = await image(memberAt(root), undefined, machine)
      expect(result.ok).toBe(false)
      expect(result.findings).toEqual([
        `Dockerfile: the image runs as root, because ${cause}; add USER with an unprivileged user ID, such as ` +
          'USER 10001:10001, to the final stage after the last step that needs root',
      ])
      expect(recorded.removed).toHaveLength(1)
      expect(recorded.boots).toEqual([])
    })
  })

  it.each(['1000', '1000:1000', 'node', 'node:node', '10001:0'])(
    'passes an image that runs as the unprivileged user "%s"',
    async (user: string) => {
      await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
        const { machine }: Machine = stand({ configured: answered(configured(user, 'null')) })
        const result: GateResult = await image(memberAt(root), undefined, machine)
        expect(result.ok).toBe(true)
      })
    },
  )

  it('fails a boot the test wrapper never completed, with the end of its output', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine }: Machine = stand({
        boot: {
          verdict: undefined,
          result: answered('[services] postgres did not answer', 1),
        },
      })
      const result: GateResult = await image(memberAt(root, SERVED), undefined, machine)
      expect(result.findings).toEqual([
        'Dockerfile: the image could not be booted, because the test wrapper did not complete the boot (exit code 1):',
        '| [services] postgres did not answer',
      ])
    })
  })

  it('judges every Dockerfile, and none once the gate was stopped', async () => {
    await withProject({ Dockerfile: DOCKERFILE, 'web.Dockerfile': DOCKERFILE }, async (root: string): Promise<void> => {
      const judged: Machine = stand()
      await image(memberAt(root, SERVED), undefined, judged.machine)
      expect(judged.recorded.built).toEqual([
        'Dockerfile=airness-image-0:verification',
        'web.Dockerfile=airness-image-1:verification',
      ])
      const stopped: Machine = stand({ stopped: true })
      const result: GateResult = await image(memberAt(root, SERVED), undefined, stopped.machine)
      expect(result.findings).toEqual(['Dockerfile: not judged, because the gate was stopped'])
      expect(stopped.recorded.built).toEqual([])
    })
  })
})
