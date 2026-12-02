// What a sign-in has to remember between sending the browser to the identity provider and receiving its answer.
//
// The state binds the answer to the browser that asked, so an answer an attacker started elsewhere is refused; the
// nonce binds the ID token to this attempt; the verifier proves, through PKCE, that the code is redeemed by the one
// who asked for it. The three travel in a cookie of their own, sealed with AES-256-GCM under a key derived from the
// Payload secret, so the browser carries them but can neither read nor alter them, and they lapse after ten minutes.
import {
  type CipherGCM,
  type CipherGCMTypes,
  createCipheriv,
  createDecipheriv,
  createHash,
  type DecipherGCM,
  randomBytes,
} from 'node:crypto'

/** The values one sign-in attempt checks the provider's answer against. */
export interface SignInTransaction {
  readonly state: string
  readonly nonce: string
  readonly verifier: string
}

/** How long a sign-in attempt stays open, in milliseconds. */
export const TRANSACTION_LIFETIME_MS: number = 600_000

const CIPHER: CipherGCMTypes = 'aes-256-gcm'
const IV_BYTES: number = 12
const TAG_BYTES: number = 16

// A key of its own, so the cookie is never sealed under a key anything else of Payload's uses.
const keyOf = (keyMaterial: string): Buffer => createHash('sha256').update(`oidc-transaction\0${keyMaterial}`).digest()

/**
 * Seal a sign-in attempt into a cookie value.
 * @param transaction - the attempt's values.
 * @param keyMaterial - the Payload secret the key is derived from.
 * @param now - the current time, in milliseconds.
 * @returns the cookie value, base64url.
 */
export const sealTransaction = (transaction: SignInTransaction, keyMaterial: string, now: number): string => {
  const iv: Buffer = randomBytes(IV_BYTES)
  const cipher: CipherGCM = createCipheriv(CIPHER, keyOf(keyMaterial), iv)
  const plain: string = JSON.stringify({ ...transaction, expiresAt: now + TRANSACTION_LIFETIME_MS })
  const sealed: Buffer = Buffer.concat([cipher.update(plain, 'utf8'), cipher.final()])
  return Buffer.concat([iv, cipher.getAuthTag(), sealed]).toString('base64url')
}

const isText = (value: unknown): value is string => typeof value === 'string' && value.length > 0

const transactionOf = (value: unknown, now: number): SignInTransaction | undefined => {
  if (typeof value !== 'object' || value === null) {
    return undefined
  }
  const state: unknown = Reflect.get(value, 'state')
  const nonce: unknown = Reflect.get(value, 'nonce')
  const verifier: unknown = Reflect.get(value, 'verifier')
  const expiresAt: unknown = Reflect.get(value, 'expiresAt')
  return typeof expiresAt === 'number' && expiresAt > now && isText(state) && isText(nonce) && isText(verifier)
    ? { state, nonce, verifier }
    : undefined
}

/**
 * Open a sealed sign-in attempt.
 * @param sealed - the cookie value.
 * @param keyMaterial - the Payload secret the key is derived from.
 * @param now - the current time, in milliseconds.
 * @returns the attempt's values, or undefined when the value was altered, sealed under another key, or has lapsed.
 */
export const openTransaction = (sealed: string, keyMaterial: string, now: number): SignInTransaction | undefined => {
  const bytes: Buffer = Buffer.from(sealed, 'base64url')
  if (bytes.length <= IV_BYTES + TAG_BYTES) {
    return undefined
  }
  const decipher: DecipherGCM = createDecipheriv(CIPHER, keyOf(keyMaterial), bytes.subarray(0, IV_BYTES))
  decipher.setAuthTag(bytes.subarray(IV_BYTES, IV_BYTES + TAG_BYTES))
  try {
    const plain: string = Buffer.concat([
      decipher.update(bytes.subarray(IV_BYTES + TAG_BYTES)),
      decipher.final(),
    ]).toString('utf8')
    return transactionOf(JSON.parse(plain), now)
  } catch {
    return undefined
  }
}
