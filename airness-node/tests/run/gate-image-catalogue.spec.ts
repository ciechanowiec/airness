// The packages the image gate lists from each image it builds, against a stand-in machine.
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import type { RunResult } from '@/exec.js'
import type { GateResult } from '@/gate-result.js'
import type { Member } from '@/project.js'
import { image } from '@/run/gate-image.js'
import {
  answered,
  DOCKERFILE,
  LISTED_DOCUMENT,
  type Machine,
  stand,
  TRIVY,
  withProject,
} from '../helpers/image-machine-stand.js'
import { PROCESS_TIME } from '../helpers/process-time.js'
import { memberAt } from '../helpers/temporary-project.js'

const withEvidence = async (body: (directory: string) => Promise<void>): Promise<void> => {
  const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-image-evidence-'))
  try {
    await body(directory)
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}

describe('the packages of the images the gate builds', PROCESS_TIME, () => {
  it('are listed beside the result for every Dockerfile, each before its image is removed', async () => {
    await withProject({ Dockerfile: DOCKERFILE, 'web.Dockerfile': DOCKERFILE }, async (root: string): Promise<void> => {
      await withEvidence(async (directory: string): Promise<void> => {
        const { machine, recorded }: Machine = stand()
        const result: GateResult = await image(memberAt(root), { evidenceDirectory: directory }, machine)
        expect(result.ok).toBe(true)
        expect(result.evidence).toEqual(['image-Dockerfile.json', 'image-web.Dockerfile.json'])
        expect(recorded.events).toEqual([
          `catalogue airness-image-0:verification with ${TRIVY} to list the packages`,
          'remove airness-image-0:verification',
          `catalogue airness-image-1:verification with ${TRIVY} to list the packages`,
          'remove airness-image-1:verification',
        ])
        const written: unknown = JSON.parse(readFileSync(path.join(directory, 'image-web.Dockerfile.json'), 'utf8'))
        expect(written).toEqual({
          contract: 2,
          dockerfile: 'web.Dockerfile',
          sbom: LISTED_DOCUMENT,
          contents: '',
          versions: {},
        })
      })
    })
  })

  it('are not listed by a run that writes no result, since nothing would read them', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      const { machine, recorded }: Machine = stand()
      const result: GateResult = await image(memberAt(root), undefined, machine)
      expect(result.ok).toBe(true)
      expect(result.evidence).toBeUndefined()
      expect(recorded.events).toEqual(['remove airness-image-0:verification'])
    })
  })

  it('fail an image whose packages cannot be listed, with what the scanner printed, and still remove it', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      await withEvidence(async (directory: string): Promise<void> => {
        const { machine, recorded }: Machine = stand({ catalogue: answered('FATAL no space left on device', 1) })
        const result: GateResult = await image(memberAt(root), { evidenceDirectory: directory }, machine)
        expect(result.ok).toBe(false)
        expect(result.findings).toEqual([
          'Dockerfile: the packages of the image could not be listed (exit code 1):',
          '| FATAL no space left on device',
        ])
        expect(result.evidence).toBeUndefined()
        expect(existsSync(path.join(directory, 'image-Dockerfile.json'))).toBe(false)
        expect(recorded.removed).toEqual(['airness-image-0:verification'])
      })
    })
  })

  it.each(['{"bomFormat": "SPDX"}', 'Unable to find image locally'])(
    'fail a list that is no CycloneDX document rather than write it: %j',
    async (printed: string) => {
      await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
        await withEvidence(async (directory: string): Promise<void> => {
          const { machine }: Machine = stand({ catalogue: answered(printed) })
          const result: GateResult = await image(memberAt(root), { evidenceDirectory: directory }, machine)
          expect(result.ok).toBe(false)
          expect(result.findings[0]).toBe('Dockerfile: the packages of the image could not be listed (exit code 0):')
          expect(existsSync(path.join(directory, 'image-Dockerfile.json'))).toBe(false)
        })
      })
    },
  )

  it.each([
    [{ trivy: undefined }, 'AIRNESS_TRIVY_IMAGE hands over nothing'],
    [{ packagesScript: undefined }, 'AIRNESS_IMAGE_PACKAGES_SCRIPT hands over nothing'],
    [{ packagesScript: '' }, 'AIRNESS_IMAGE_PACKAGES_SCRIPT hands over nothing'],
  ])(
    'fail without what the build hands over, naming the command that passes it: %o',
    async (options: Parameters<typeof stand>[0], finding: string) => {
      await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
        await withEvidence(async (directory: string): Promise<void> => {
          const { machine, recorded }: Machine = stand(options)
          const result: GateResult = await image(memberAt(root), { evidenceDirectory: directory }, machine)
          expect(result.ok).toBe(false)
          expect(result.findings[0]).toContain(finding)
          expect(result.findings[0]).toContain('mvn verify -Pextended')
          expect(recorded.events).toEqual(['remove airness-image-0:verification'])
        })
      })
    },
  )

  it('are written under a name unique to the member, naming the Dockerfile from the node project', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      await withEvidence(async (directory: string): Promise<void> => {
        const { machine }: Machine = stand()
        const member: Member = { ...memberAt(root), path: 'apps/web' }
        const result: GateResult = await image(member, { evidenceDirectory: directory }, machine)
        expect(result.evidence).toEqual(['image-apps-web-Dockerfile.json'])
        const written: unknown = JSON.parse(
          readFileSync(path.join(directory, 'image-apps-web-Dockerfile.json'), 'utf8'),
        )
        expect(written).toEqual({
          contract: 2,
          dockerfile: 'apps/web/Dockerfile',
          sbom: LISTED_DOCUMENT,
          contents: '',
          versions: {},
        })
      })
    })
  })

  it('carry the version each runtime of the image states and the licenses its packages declare', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      await withEvidence(async (directory: string): Promise<void> => {
        const contents: string =
          'declares\tlibgcc\t15.2.0-r9\tGPL-2.0-or-later AND LGPL-2.1-or-later\n' +
          'runtime\tnode\t/usr/local/bin/node\nruntime\tnode\t/app/bin/node\n'
        const { machine }: Machine = stand({
          contents: answered(contents),
          version: (runtime: string): RunResult => answered(runtime.startsWith('/app') ? 'v26.14.0\n' : 'v26.15.1\n'),
        })
        const result: GateResult = await image(memberAt(root), { evidenceDirectory: directory }, machine)
        expect(result.ok).toBe(true)
        expect(result.tools).toEqual([TRIVY])
        expect(JSON.parse(readFileSync(path.join(directory, 'image-Dockerfile.json'), 'utf8'))).toMatchObject({
          contents,
          versions: { '/usr/local/bin/node': 'v26.15.1\n', '/app/bin/node': 'v26.14.0\n' },
        })
      })
    })
  })

  it.each([
    [{ contents: answered('tar: short read', 1) }, 'could not be read (exit code 1)'],
    [{ contentsScript: undefined }, 'AIRNESS_IMAGE_CONTENTS_SCRIPT hands over nothing'],
  ])('fail an image whose files cannot be read: %j', async (options: Parameters<typeof stand>[0], finding: string) => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      await withEvidence(async (directory: string): Promise<void> => {
        const { machine, recorded }: Machine = stand(options)
        const result: GateResult = await image(memberAt(root), { evidenceDirectory: directory }, machine)
        expect(result.ok).toBe(false)
        expect(result.findings[0]).toContain(finding)
        expect(existsSync(path.join(directory, 'image-Dockerfile.json'))).toBe(false)
        expect(recorded.removed).toEqual(['airness-image-0:verification'])
      })
    })
  })
})
