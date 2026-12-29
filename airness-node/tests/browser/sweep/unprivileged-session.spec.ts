import { mkdtempSync, rmSync, statSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { describe, expect, it } from 'vitest'
import { unprivilegedSessionFile } from '@/browser/sweep/sweep-visitors'
import {
  saveUnprivilegedAuthorization,
  type UnprivilegedSession,
  unprivilegedSession,
} from '@/browser/sweep/unprivileged-session'
import { writeJson } from '@/project'

const AUTHORIZATION: string = 'Bearer fixture'

// The permission bits are the last three octal digits of a mode.
const ALL_PERMISSIONS: number = 0o1000
const OWNER_ONLY: number = 0o700

const inDirectory = (check: (directory: string) => void): void => {
  const directory: string = mkdtempSync(path.join(tmpdir(), 'airness-unprivileged-session-'))
  try {
    check(directory)
  } finally {
    rmSync(directory, { recursive: true, force: true })
  }
}

const saveSession = (directory: string): void => {
  writeJson(unprivilegedSessionFile(directory), { cookies: [], origins: [] })
}

describe('the session of the unprivileged account', () => {
  it('is absent until the setup saved it, whatever header was handed over', () => {
    inDirectory((directory: string): void => {
      expect(unprivilegedSession(directory)).toBeUndefined()
      saveUnprivilegedAuthorization(directory, AUTHORIZATION)
      expect(unprivilegedSession(directory)).toBeUndefined()
    })
  })

  it('carries the storage state alone for an account a cookie signs in', () => {
    inDirectory((directory: string): void => {
      saveSession(directory)
      const session: UnprivilegedSession = { storageState: unprivilegedSessionFile(directory), extraHTTPHeaders: {} }
      expect(unprivilegedSession(directory)).toEqual(session)
      saveUnprivilegedAuthorization(directory, undefined)
      expect(unprivilegedSession(directory)).toEqual(session)
    })
  })

  it('carries the Authorization header the setup handed over', () => {
    inDirectory((directory: string): void => {
      saveSession(directory)
      saveUnprivilegedAuthorization(directory, AUTHORIZATION)
      expect(unprivilegedSession(directory)?.extraHTTPHeaders).toEqual({ authorization: AUTHORIZATION })
    })
  })

  it('closes the directory of the session and the header to other users, one an earlier save opened included', () => {
    inDirectory((directory: string): void => {
      saveSession(directory)
      saveUnprivilegedAuthorization(directory, AUTHORIZATION)
      const { mode } = statSync(path.dirname(unprivilegedSessionFile(directory)))
      expect(mode % ALL_PERMISSIONS).toBe(OWNER_ONLY)
    })
  })

  it('forgets the header of an earlier run once a setup hands none over', () => {
    inDirectory((directory: string): void => {
      saveSession(directory)
      saveUnprivilegedAuthorization(directory, AUTHORIZATION)
      saveUnprivilegedAuthorization(directory, undefined)
      expect(unprivilegedSession(directory)?.extraHTTPHeaders).toEqual({})
    })
  })
})
