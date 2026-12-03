// The client configuration the S3 adapter stores uploads with, made from the validated storage environment.
//
// The same code reaches two kinds of storage. On this machine and in the tests it is RustFS, which the endpoint names
// and which serves a bucket under the endpoint's path, signed with the key pair of the run. In AWS it is Amazon S3,
// reached at the regional address the SDK derives, with the bucket as a subdomain, and signed with the credentials the
// SDK finds itself, such as those of the ECS task role, so no key is stored anywhere.
import type { S3StorageOptions } from '@payloadcms/storage-s3'

import type { StorageEnvironment } from './environment'

/** What the S3 adapter takes as its client configuration. */
type S3ClientConfig = S3StorageOptions['config']

/**
 * The S3 client configuration for the storage the environment names.
 * @param storage - the validated storage environment.
 * @returns the configuration: path-style addressing only on an endpoint the environment names, and the key pair only
 * when the environment holds one, so the SDK's own credential chain signs every other request.
 */
export const s3ClientConfig = (storage: StorageEnvironment): S3ClientConfig => ({
  region: storage.region,
  ...(storage.endpoint !== undefined && { endpoint: storage.endpoint, forcePathStyle: true }),
  ...(storage.credentials !== undefined && { credentials: { ...storage.credentials } }),
})
