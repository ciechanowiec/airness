// The packages the image gate lists from each image it builds, against a stand-in machine.
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import type { GateResult } from '@/gate-result.js'
import type { Member } from '@/project.js'
import { image } from '@/run/gate-image.js'
import {
  answered,
  DOCKERFILE,
  LISTED_DOCUMENT,
  type Machine,
  SCANNER,
  stand,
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
          `catalogue airness-image-0:verification with ${SCANNER}`,
          'remove airness-image-0:verification',
          `catalogue airness-image-1:verification with ${SCANNER}`,
          'remove airness-image-1:verification',
        ])
        const written: unknown = JSON.parse(readFileSync(path.join(directory, 'image-web.Dockerfile.json'), 'utf8'))
        expect(written).toEqual({ contract: 1, dockerfile: 'web.Dockerfile', sbom: LISTED_DOCUMENT })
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

  it('fail when no scanner image is named, naming the command that passes the pinned one', async () => {
    await withProject({ Dockerfile: DOCKERFILE }, async (root: string): Promise<void> => {
      await withEvidence(async (directory: string): Promise<void> => {
        const { machine, recorded }: Machine = stand({ scanner: undefined })
        const result: GateResult = await image(memberAt(root), { evidenceDirectory: directory }, machine)
        expect(result.ok).toBe(false)
        expect(result.findings[0]).toContain('AIRNESS_TRIVY_IMAGE names no scanner image')
        expect(result.findings[0]).toContain('mvn verify -Pextended')
        expect(recorded.events).toEqual(['remove airness-image-0:verification'])
      })
    })
  })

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
        expect(written).toEqual({ contract: 1, dockerfile: 'apps/web/Dockerfile', sbom: LISTED_DOCUMENT })
      })
    })
  })
})
