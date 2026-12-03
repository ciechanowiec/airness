import { describe, expect, it } from 'vitest'
import { findBlockedPackages } from '@/payload-blocklist.js'

describe('findBlockedPackages', () => {
  it('names every refused package with its reason and replacement', () => {
    const findings: readonly string[] = findBlockedPackages(['@payloadcms/db-mongodb', 'payload', 'tedious'])
    expect(findings).toHaveLength(2)
    expect(findings[0]).toContain('@payloadcms/db-mongodb is refused by the Payload layer')
    expect(findings[0]).toContain('Use @payloadcms/db-postgres instead')
    expect(findings[1]).toContain('Payload has no adapter')
  })

  it('passes a resolved set without a refused package', () => {
    expect(findBlockedPackages(['payload', '@payloadcms/db-postgres', 'pg'])).toStrictEqual([])
  })
})
