import { describe, expect, it } from 'vitest'
import type { StorageEnvironment } from '@/lib/environment'
import { s3ClientConfig } from '@/lib/storage'

type Credentials = StorageEnvironment['credentials']

const KEYS: Credentials = { accessKeyId: 'access', secretAccessKey: 'storage-key' }

const storage = (endpoint: string | undefined, credentials: Credentials): StorageEnvironment => ({
  endpoint,
  bucket: 'uploads',
  region: 'eu-central-1',
  credentials,
})

// RustFS on this machine and in the tests, Amazon S3 in AWS: the configuration names only what the environment does.
describe('the S3 client configuration', () => {
  it('addresses an S3-compatible service by path at its endpoint, signed with the key pair', () => {
    expect(s3ClientConfig(storage('http://127.0.0.1:9000', KEYS))).toEqual({
      region: 'eu-central-1',
      endpoint: 'http://127.0.0.1:9000',
      forcePathStyle: true,
      credentials: { accessKeyId: 'access', secretAccessKey: 'storage-key' },
    })
  })

  it('leaves Amazon S3 to the SDK, by region and virtual host, signed with the credentials the SDK finds', () => {
    expect(s3ClientConfig(storage(undefined, undefined))).toEqual({ region: 'eu-central-1' })
  })

  it('signs requests to Amazon S3 with the key pair when the environment holds one', () => {
    expect(s3ClientConfig(storage(undefined, KEYS))).toEqual({
      region: 'eu-central-1',
      credentials: { accessKeyId: 'access', secretAccessKey: 'storage-key' },
    })
  })

  it('lets the SDK find the credentials for an endpoint the environment names without a key pair', () => {
    expect(s3ClientConfig(storage('https://s3.example.test', undefined))).toEqual({
      region: 'eu-central-1',
      endpoint: 'https://s3.example.test',
      forcePathStyle: true,
    })
  })
})
