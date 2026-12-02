import { describe, expect, it } from 'vitest'
import { Posts } from '@/collections/Posts'
import { Users } from '@/collections/Users'

describe('the collections', () => {
  it('turn native login off and authenticate accounts by API key', () => {
    expect(Users.auth).toMatchObject({ disableLocalStrategy: true, useAPIKey: true })
  })

  it('mark the session cookie Secure in production alone, which the test run is not', () => {
    expect(Users.auth).toMatchObject({ cookies: { secure: false, sameSite: 'Lax' } })
  })

  it('keep the versions of a post', () => {
    expect(Posts.versions).toBe(true)
  })
})
