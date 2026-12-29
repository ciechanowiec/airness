import { getPayload } from 'payload'
import config from '@/payload.config'

const payload: Awaited<ReturnType<typeof getPayload>> = await getPayload({ config })
await payload.create({
  collection: 'users',
  data: { name: 'Browser contract', enableAPIKey: true, apiKey: 'fixture-browser-api-key' },
})
await payload.create({
  collection: 'users',
  data: { name: 'Browser reader', enableAPIKey: true, apiKey: 'fixture-reader-api-key' },
})
await payload.destroy()
