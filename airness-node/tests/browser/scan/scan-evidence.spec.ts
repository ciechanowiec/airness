import { existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  clearCompletedScans,
  completedScanRoutes,
  isPageTypeJudged,
  pageTypeScans,
  recordCompletedScan,
  recordPageTypeScan,
} from '@/browser/scan/scan-evidence'

const inDirectory = (check: (directory: string) => void): void => {
  const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-scan-evidence-'))
  try {
    check(directory)
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}

const recordFile = (directory: string): string => {
  const records: string = path.join(directory, 'airness-project-scans')
  mkdirSync(records, { recursive: true })
  return path.join(records, 'record.json')
}

describe('completed browser scan evidence', () => {
  it('reports no completed routes when this run produced no records', () => {
    inDirectory((directory: string): void => {
      expect(completedScanRoutes(directory, 'http://localhost:3000')).toEqual([])
      clearCompletedScans(directory)
      expect(completedScanRoutes(directory, 'http://localhost:3000')).toEqual([])
    })
  })

  it('records each test and URL while excluding evidence from other origins', () => {
    inDirectory((directory: string): void => {
      recordCompletedScan(directory, 'account-test', 'http://localhost:3000/account?tab=profile')
      recordCompletedScan(directory, 'second-test', 'http://localhost:3000/account?tab=profile')
      recordCompletedScan(directory, 'story-test', 'http://localhost:6006/account')
      expect(completedScanRoutes(directory, 'http://localhost:3000')).toEqual(['/account', '/account'])
      expect(readdirSync(path.join(directory, 'airness-project-scans'))).toHaveLength(3)
      recordCompletedScan(directory, 'account-test', 'http://localhost:3000/account?tab=profile')
      expect(readdirSync(path.join(directory, 'airness-project-scans'))).toHaveLength(3)
    })
  })

  it('keeps a fragment record apart from the page record of the same test, and credits both', () => {
    inDirectory((directory: string): void => {
      recordCompletedScan(directory, 'board-test', 'http://localhost:8080/board')
      recordCompletedScan(directory, 'board-test', 'http://localhost:8080/board', 'fragment')
      recordCompletedScan(directory, 'board-test', 'http://localhost:8080/board/row', 'fragment')
      expect(readdirSync(path.join(directory, 'airness-project-scans'))).toHaveLength(3)
      expect(
        completedScanRoutes(directory, 'http://localhost:8080').toSorted((left: string, right: string): number =>
          left.localeCompare(right, 'en'),
        ),
      ).toEqual(['/board', '/board', '/board/row'])
    })
  })

  it('clears previous scan evidence without removing other output', () => {
    inDirectory((directory: string): void => {
      const retained: string = path.join(directory, 'trace.zip')
      writeFileSync(retained, 'another browser artifact')
      recordCompletedScan(directory, 'old-test', 'http://localhost:3000/private')
      clearCompletedScans(directory)
      expect(completedScanRoutes(directory, 'http://localhost:3000')).toEqual([])
      expect(existsSync(path.join(directory, 'airness-project-scans'))).toBe(false)
      expect(readFileSync(retained, 'utf8')).toBe('another browser artifact')
    })
  })

  it.each([null, [], {}, { url: 1, testId: 'test' }, { url: '/account' }, { url: '/account', testId: 1 }])(
    'refuses malformed evidence %# instead of treating it as an empty scan',
    (record: unknown): void => {
      inDirectory((directory: string): void => {
        writeFileSync(recordFile(directory), JSON.stringify(record))
        expect(() => completedScanRoutes(directory, 'http://localhost:3000')).toThrow('Invalid completed scan record')
      })
    },
  )

  it('refuses invalid JSON and invalid URLs', () => {
    inDirectory((directory: string): void => {
      const file: string = recordFile(directory)
      writeFileSync(file, '{')
      expect(() => completedScanRoutes(directory, 'http://localhost:3000')).toThrow()
      writeFileSync(file, JSON.stringify({ url: 'invalid URL', testId: 'test' }))
      expect(() => completedScanRoutes(directory, 'http://localhost:3000')).toThrow()
    })
  })
})

describe('page types only project scans reach', () => {
  const Type: string = '/items/[slug]'

  it('lets one scan of a type have it judged by every pass', () => {
    inDirectory((directory: string): void => {
      expect(isPageTypeJudged(directory, Type)).toBe(false)
      recordPageTypeScan(directory, { type: Type, shown: Type })
      expect(isPageTypeJudged(directory, Type)).toBe(true)
      expect(pageTypeScans(directory)).toEqual([{ type: Type, shown: Type }])
    })
  })

  it('leaves a type open to a later scan where an address did not open again', () => {
    inDirectory((directory: string): void => {
      recordPageTypeScan(directory, { type: Type, shown: Type, unopened: 'answered 404' })
      expect(isPageTypeJudged(directory, Type)).toBe(false)
      recordPageTypeScan(directory, { type: Type, shown: Type })
      expect(isPageTypeJudged(directory, Type)).toBe(true)
      expect(pageTypeScans(directory)).toHaveLength(2)
    })
  })

  it('forgets the page types of an earlier run', () => {
    inDirectory((directory: string): void => {
      expect(pageTypeScans(directory)).toEqual([])
      recordPageTypeScan(directory, { type: Type, shown: Type })
      clearCompletedScans(directory)
      expect(pageTypeScans(directory)).toEqual([])
    })
  })

  it('fails where a record cannot be written', () => {
    inDirectory((directory: string): void => {
      writeFileSync(path.join(directory, 'airness-page-types'), '')
      expect(() => {
        recordPageTypeScan(directory, { type: Type, shown: Type })
      }).toThrow()
    })
  })

  it('refuses a damaged record', () => {
    inDirectory((directory: string): void => {
      recordPageTypeScan(directory, { type: Type, shown: Type })
      writeFileSync(path.join(directory, 'airness-page-types', 'damaged.json'), '{"type":1}')
      expect(() => pageTypeScans(directory)).toThrow('Invalid page type record')
    })
  })
})
