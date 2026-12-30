// The image of a Next.js application ships the module's third-party notices: the final stage of each of its
// Dockerfiles copies the standalone output airness:shipped-packages copied them into, or the notices themselves, from
// the build context. The rule reads the Dockerfiles alone, so no image is built to judge it.
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import type { GateResult } from '@/gate-result.js'
import type { Member } from '@/project.js'
import { finalStageCopies } from '@/run/dockerfiles.js'
import { image } from '@/run/gate-image.js'
import { imageNoticesFindings } from '@/run/shipped-licenses.js'
import { type Machine, stand, withProject } from '../helpers/image-machine-stand.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt } from '../helpers/temporary-project.js'

const NOTICES: string = 'target/airness/notices'
const STANDALONE: string = '.next/standalone'
const NOTICES_COPY: string = `COPY ${NOTICES}/THIRD-PARTY-NOTICES.txt ${NOTICES}/PRODUCT-LICENSE.txt ./`
const MODULE_RESULTS: string = 'target/airness/node/module'

// An image that builds the application in a stage of its own, so the goal that copies the notices never runs on it.
const REBUILDING: string = [
  'FROM node:26-alpine AS build',
  'WORKDIR /app',
  'COPY . .',
  'RUN pnpm install --frozen-lockfile && pnpm run build',
  'FROM node:26-alpine',
  'WORKDIR /app',
  'COPY --from=build /app/.next/standalone ./',
  'COPY --from=build /app/.next/static ./.next/static',
  'CMD ["node", "server.js"]',
  '',
].join('\n')

// An image that copies the standalone output the host built, with the static files beside it.
const HOST_BUILT: string = [
  'FROM node:26-alpine',
  'WORKDIR /application',
  'COPY --chown=10001:10001 .next/standalone/ ./',
  'COPY --chown=10001:10001 .next/static/ ./.next/static/',
  'COPY certs/bundle.pem /application/certs/bundle.pem',
  'USER 10001:10001',
  'CMD ["node", "server.js"]',
  '',
].join('\n')

const findings = (dockerfile: string, notices: string | undefined): readonly string[] =>
  imageNoticesFindings('Dockerfile', dockerfile, notices, STANDALONE)

const withFinalStage = (...lines: readonly string[]): string => `${REBUILDING}${lines.join('\n')}\n`

describe('the copies of a final stage', () => {
  it('read the shell form, its flags and a copy from another stage', () => {
    const dockerfile: string = 'FROM a AS b\nCOPY x y\nFROM c\nCOPY --chown=1:1 --link ./x/ /y\nCOPY --from=b /z ./\n'
    expect(finalStageCopies(dockerfile)).toEqual([
      { fromContext: true, sources: ['x'] },
      { fromContext: false, sources: ['z'] },
    ])
  })

  it('read the JSON form and an instruction a backslash continues', () => {
    const dockerfile: string = 'FROM c\nCOPY --chmod=644 ["a/", "./b/.", "/dest"]\ncopy \\\n  c \\\n  d ./\n'
    expect(finalStageCopies(dockerfile)).toEqual([
      { fromContext: true, sources: ['a', 'b'] },
      { fromContext: true, sources: ['c', 'd'] },
    ])
  })

  it('read a malformed JSON form as copying nothing', () => {
    expect(finalStageCopies('FROM c\nCOPY ["a", \n')).toEqual([{ fromContext: true, sources: [] }])
  })
})

describe('an image of a Next.js application', () => {
  it('ships without the notices when its final stage copies the output another stage built', () => {
    const found: readonly string[] = findings(REBUILDING, NOTICES)
    expect(found).toHaveLength(1)
    expect(found[0]).toContain(`add "${NOTICES_COPY}" to the final stage`)
  })

  it('names the build that must run before the image build when the repair copies the notices files', () => {
    const found: string = findings(REBUILDING, NOTICES)[0] ?? ''
    expect(found).toContain(
      "the module's build writes those files at prepare-package and completes them for a Next.js application under " +
        'Extended verification, so build the image after that build, in the same ' +
        'working tree, or hand a separate image build the notices it wrote',
    )
    expect(found).toContain('not after a build under -DskipTests unless the module builds its frontend with')
  })

  it('ships them when it copies the standalone output the host built', () => {
    expect(findings(HOST_BUILT, NOTICES)).toEqual([])
  })

  it.each([
    NOTICES_COPY,
    `COPY ./${NOTICES}/THIRD-PARTY-NOTICES.txt ./${NOTICES}/PRODUCT-LICENSE.txt ./`,
    `COPY /${NOTICES}/THIRD-PARTY-NOTICES.txt /${NOTICES}/PRODUCT-LICENSE.txt ./`,
    `COPY ["${NOTICES}/THIRD-PARTY-NOTICES.txt", "${NOTICES}/PRODUCT-LICENSE.txt", "./"]`,
    `COPY --chown=10001:10001 --link ${NOTICES}/THIRD-PARTY-NOTICES.txt ${NOTICES}/PRODUCT-LICENSE.txt ./`,
    `copy ${NOTICES}/THIRD-PARTY-NOTICES.txt ${NOTICES}/PRODUCT-LICENSE.txt ./`,
    `COPY ${NOTICES}/THIRD-PARTY-NOTICES.txt ./\nCOPY ${NOTICES}/PRODUCT-LICENSE.txt ./`,
    `COPY ${NOTICES}/ ./`,
    `COPY ${NOTICES}/. ./`,
  ])('ships them when its final stage adds %j', (line: string) => {
    expect(findings(withFinalStage(line), NOTICES)).toEqual([])
  })

  it.each(['COPY .next/standalone/ ./', 'COPY ./.next/standalone ./', 'COPY ["web/.next/standalone", "./"]'])(
    'ships them when its final stage copies the standalone output with %j',
    (line: string) => {
      expect(findings(withFinalStage(line), NOTICES)).toEqual([])
    },
  )

  it.each([
    { case: 'one of the two notices files', line: `COPY ${NOTICES}/THIRD-PARTY-NOTICES.txt ./` },
    { case: 'the notices from another stage', line: `COPY --from=build /app/${NOTICES}/ ./` },
    { case: 'a directory above the notices', line: 'COPY target/ ./' },
  ])('ships without them when its final stage copies $case', ({ line }: { readonly line: string }) => {
    expect(findings(withFinalStage(line), NOTICES)).toHaveLength(1)
  })

  it('ships without them when only a stage before the final one copies the notices', () => {
    const dockerfile: string = `FROM node:26-alpine AS notices\n${NOTICES_COPY}\nFROM node:26-alpine\nCOPY --from=notices /x ./\n`
    expect(findings(dockerfile, NOTICES)).toHaveLength(1)
  })

  it('names the standalone output to copy when the notices lie outside the build context', () => {
    const found: readonly string[] = findings(withFinalStage(NOTICES_COPY), undefined)
    expect(found).toHaveLength(1)
    expect(found[0]).toContain(`add "COPY ${STANDALONE}/ ./" to the final stage`)
    expect(found[0]).not.toContain('mvn package')
  })
})

const nextMember = (root: string): Member => ({
  ...memberAt(root, { dependencies: { next: '16.0.0' } }),
  hasOwnRuntime: true,
})

const NOTICES_FILES: Readonly<Record<string, string>> = {
  [`${NOTICES}/THIRD-PARTY-NOTICES.txt`]: 'notices\n',
  [`${NOTICES}/PRODUCT-LICENSE.txt`]: 'license\n',
  [`${MODULE_RESULTS}/.keep`]: '',
}

/** What the gate concluded, and what it asked of the stand-in machine. */
interface Judged {
  readonly result: GateResult
  readonly built: readonly string[]
}

const judge = async (root: string, isInNodeGate: boolean = true): Promise<Judged> => {
  const { machine, recorded }: Machine = stand()
  const evidenceDirectory: string | undefined = isInNodeGate ? path.join(root, MODULE_RESULTS) : undefined
  const result: GateResult = await image(nextMember(root), { evidenceDirectory }, machine)
  return { result, built: recorded.built }
}

describe('the image gate', PROCESS_TIME, () => {
  it('fails a Next.js application whose image would ship without the notices, building no image', async () => {
    await withProject({ Dockerfile: REBUILDING, ...NOTICES_FILES }, async (root: string): Promise<void> => {
      const judged: Judged = await judge(root)
      expect(judged.result.ok).toBe(false)
      expect(judged.result.findings.join('\n')).toContain(NOTICES_COPY)
      expect(judged.built).toEqual([])
    })
  })

  it('builds the image of a Next.js application whose final stage copies the notices', async () => {
    const dockerfile: string = withFinalStage(NOTICES_COPY, 'EXPOSE 3000')
    await withProject({ Dockerfile: dockerfile, ...NOTICES_FILES }, async (root: string): Promise<void> => {
      const judged: Judged = await judge(root)
      expect(judged.result.ok).toBe(true)
      expect(judged.built).toEqual(['Dockerfile=airness-image-0:verification'])
    })
  })

  it.each([
    { case: 'outside airness:node-gate', files: NOTICES_FILES, isInNodeGate: false },
    { case: 'in a module that ships no third-party component', files: {}, isInNodeGate: true },
  ])('leaves the notices unjudged $case', async ({ files, isInNodeGate }) => {
    const project: Readonly<Record<string, string>> = {
      Dockerfile: `${REBUILDING}EXPOSE 3000\n`,
      [`${MODULE_RESULTS}/.keep`]: '',
      ...files,
    }
    await withProject(project, async (root: string): Promise<void> => {
      const judged: Judged = await judge(root, isInNodeGate)
      expect(judged.built).toEqual(['Dockerfile=airness-image-0:verification'])
    })
  })
})
