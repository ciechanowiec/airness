// WebKit sends no `Secure` cookie to a plain loopback address, so it alone is handed the session without the mark.
import { describe, expect, it } from 'vitest'
import { cookiesKeptBack, isSessionState, type SessionState, sessionStateIn } from '@/browser/scan/session-state.js'

const LOOPBACK: string = 'http://127.0.0.1:4100/'

const SESSION: SessionState = {
  cookies: [
    {
      name: 'session',
      value: 'one',
      domain: '127.0.0.1',
      path: '/',
      expires: -1,
      httpOnly: true,
      secure: true,
      sameSite: 'Lax',
    },
  ],
  origins: [{ origin: 'http://127.0.0.1:4100', localStorage: [{ name: 'theme', value: 'dark' }] }],
}

describe('the session a page is opened in', () => {
  it('reaches WebKit on plain HTTP without the mark that keeps its cookies back', () => {
    expect(sessionStateIn(SESSION, 'webkit', LOOPBACK)).toEqual({
      ...SESSION,
      cookies: SESSION.cookies.map((cookie) => ({ ...cookie, secure: false })),
    })
  })

  it('stays as it is over HTTPS', () => {
    expect(sessionStateIn(SESSION, 'webkit', 'https://127.0.0.1:4100/')).toBe(SESSION)
  })

  it.each(['chromium', 'firefox'])('stays as it is in %s', (engine: string) => {
    expect(sessionStateIn(SESSION, engine, LOOPBACK)).toBe(SESSION)
  })

  it('reaches WebKit as a cookie of the application where it was sent anywhere, which takes the mark', () => {
    const anywhere: SessionState = {
      ...SESSION,
      cookies: SESSION.cookies.map((cookie) => ({ ...cookie, sameSite: 'None' })),
    }
    expect(sessionStateIn(anywhere, 'webkit', LOOPBACK).cookies).toEqual([
      expect.objectContaining({ secure: false, sameSite: 'Lax' }),
    ])
  })

  it.each(['__Host-session', '__Secure-session'])('never reaches WebKit on plain HTTP as %s', (name: string) => {
    const named: SessionState = { ...SESSION, cookies: SESSION.cookies.map((cookie) => ({ ...cookie, name })) }
    expect(cookiesKeptBack(named, 'webkit', LOOPBACK)).toEqual([name])
    expect(cookiesKeptBack(named, 'firefox', LOOPBACK)).toEqual([])
    expect(cookiesKeptBack(SESSION, 'webkit', LOOPBACK)).toEqual([])
  })

  it('is read from a file that holds one alone', () => {
    expect(isSessionState(SESSION)).toBe(true)
    expect(isSessionState({ cookies: [] })).toBe(false)
    expect(isSessionState(undefined)).toBe(false)
  })
})
