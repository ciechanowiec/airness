// The session a page is opened in, as each engine sends it.
//
// An application served over HTTPS marks its session cookie `Secure`, and the runs open it on plain HTTP at the
// loopback address. Chromium and Firefox take that address for a trustworthy one and send the cookie. WebKit does not,
// so it opened every page behind a sign-in as a visitor without a session and judged the sign-in page in its place.
import type { BrowserContext } from '@playwright/test'
import { isRecord } from '#src/json-shapes'

/** A session as Playwright stores it. */
export type SessionState = Awaited<ReturnType<BrowserContext['storageState']>>

type Cookie = SessionState['cookies'][number]

export const NO_SESSION: SessionState = { cookies: [], origins: [] }

/**
 * Whether a parsed file holds a session.
 * @param value the parsed value.
 * @returns true for a session as Playwright stores it.
 */
export const isSessionState = (value: unknown): value is SessionState =>
  isRecord(value) && Array.isArray(value['cookies']) && Array.isArray(value['origins'])

const isKeepingCookiesBack = (engine: string, address: string): boolean =>
  engine === 'webkit' && new URL(address).protocol === 'http:'

// A cookie sent anywhere has to be `Secure` as well. The page is the application's own, where `Lax` sends it too.
const sendable = (cookie: Cookie): Cookie => ({
  ...cookie,
  secure: false,
  sameSite: cookie.sameSite === 'None' ? 'Lax' : cookie.sameSite,
})

/**
 * The session to open a page with in one engine. WebKit is handed the cookies without `Secure` where the application is
 * on plain HTTP, and every other engine and every address on HTTPS the session as it is.
 * @param state the session, as the sign-in left it.
 * @param engine the engine that opens the page.
 * @param address the address of the application.
 * @returns the session the engine sends.
 */
export const sessionStateIn = (state: SessionState, engine: string, address: string): SessionState =>
  isKeepingCookiesBack(engine, address)
    ? { ...state, cookies: state.cookies.map((cookie: Cookie): Cookie => sendable(cookie)) }
    : state

const SECURE_NAME: RegExp = /^__(?:Host|Secure)-/iu

/**
 * The cookies no engine setting makes WebKit send on plain HTTP, because their very name promises `Secure`.
 * @param state the session, as the sign-in left it.
 * @param engine the engine that opens the page.
 * @param address the address of the application.
 * @returns their names, none where the engine sends every cookie.
 */
export const cookiesKeptBack = (state: SessionState, engine: string, address: string): readonly string[] =>
  isKeepingCookiesBack(engine, address)
    ? state.cookies
        .map((cookie: Cookie): string => cookie.name)
        .filter((name: string): boolean => SECURE_NAME.test(name))
    : []
