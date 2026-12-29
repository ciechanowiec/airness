import { describe, expect, it } from 'vitest'
import { type PayloadSettings, readPayloadSettings } from '@/payload-settings.js'

describe('readPayloadSettings', () => {
  it('grants no permission to anyone and supplies the analysis placeholders by default', () => {
    const settings: PayloadSettings = readPayloadSettings({})
    expect(settings.publicAccess).toStrictEqual([])
    expect(settings.signedInAccess).toStrictEqual([])
    expect(
      Object.keys(settings.analysisEnv).toSorted((left: string, right: string): number =>
        left.localeCompare(right, 'en'),
      ),
    ).toStrictEqual(['DATABASE_URL', 'PAYLOAD_SECRET'])
  })

  it('reads the grants a project declares with their reasons and fields', () => {
    const settings: PayloadSettings = readPayloadSettings({
      airnessPayload: {
        publicAccess: [{ entity: 'posts', operation: 'read', reason: 'the published blog', fields: ['title', 7] }],
      },
    })
    expect(settings.publicAccess).toStrictEqual([
      { entity: 'posts', operation: 'read', reason: 'the published blog', fields: ['title'] },
    ])
  })

  it('reads what every signed-in account may do in a list of its own, in the same format', () => {
    const settings: PayloadSettings = readPayloadSettings({
      airnessPayload: {
        signedInAccess: [
          { entity: 'comments', operation: 'create', reason: 'readers comment', fields: ['body'] },
          { entity: 'comments', operation: 'update' },
        ],
      },
    })
    expect(settings.signedInAccess).toStrictEqual([
      { entity: 'comments', operation: 'create', reason: 'readers comment', fields: ['body'] },
    ])
    expect(settings.publicAccess).toStrictEqual([])
  })

  it('drops a grant that names no reason, which restores the finding', () => {
    const settings: PayloadSettings = readPayloadSettings({
      airnessPayload: { publicAccess: [{ entity: 'posts', operation: 'read' }, 'posts', null] },
    })
    expect(settings.publicAccess).toStrictEqual([])
  })

  it('adds the analysis variables a project declares to the placeholders', () => {
    const settings: PayloadSettings = readPayloadSettings({
      airnessPayload: { analysisEnv: { SMTP_HOST: 'localhost', BROKEN: 1 } },
    })
    expect(settings.analysisEnv['SMTP_HOST']).toBe('localhost')
    expect(settings.analysisEnv['BROKEN']).toBeUndefined()
    expect(settings.analysisEnv['PAYLOAD_SECRET']).toBeDefined()
  })

  it('keeps no upload on the local disk by default, and reads the collections a project keeps there', () => {
    expect(readPayloadSettings({}).localStorage).toStrictEqual([])
    const settings: PayloadSettings = readPayloadSettings({
      airnessPayload: {
        localStorage: [
          { collection: 'media', reason: 'one server with a backed-up volume' },
          { collection: 'documents' },
          { reason: 'no collection' },
          'media',
        ],
      },
    })
    expect(settings.localStorage).toStrictEqual([{ collection: 'media', reason: 'one server with a backed-up volume' }])
  })

  it('reads a malformed block as the defaults', () => {
    expect(readPayloadSettings({ airnessPayload: { publicAccess: 'posts' } }).publicAccess).toStrictEqual([])
  })
})
