// What a request asks as the unprivileged account with: the session its sign-in setup saved, for every check that asks
// the application again as that account, the sweep's own and a stack layer's.
//
// Playwright's storage state carries cookies and no header, so an application that knows its callers by an
// Authorization header alone would answer the saved session as it answers a stranger. The setup hands that header
// over beside the session, and it is kept in a file of its own, because the storage state has no place for it.
import { chmodSync, existsSync, mkdirSync } from 'node:fs'
import path from 'node:path'
import { asText, readKey } from '#src/json-shapes'
import { readJson, writeJson } from '#src/project'
import { unprivilegedSessionFile } from './sweep-visitors.js'

export { hasUnprivilegedVisitor, UNPRIVILEGED_SETUP } from './sweep-visitors.js'

/** The options a request context is opened with to ask as the unprivileged account. */
export interface UnprivilegedSession {
  /** The file of the saved storage state. */
  readonly storageState: string
  /** The headers that sign a request in, empty for an account a cookie alone signs in. */
  readonly extraHTTPHeaders: Readonly<Record<string, string>>
}

// Read, write and enter for the user the run belongs to, and nothing for anyone else on the machine.
const OWNER_ONLY: number = 0o700

const authorizationFile = (outputDirectory: string): string =>
  path.join(path.dirname(unprivilegedSessionFile(outputDirectory)), 'authorization.json')

/**
 * Keep the Authorization header the unprivileged sign-in setup handed over beside its session. It is written by every
 * save, so a setup that hands none over leaves none of an earlier run. The directory it shares with the session is
 * closed to other users of the machine before the header is written, because the header may be a long-lived key.
 * @param outputDirectory the run's output directory.
 * @param authorization the header's value, or undefined for an account a cookie signs in.
 */
export const saveUnprivilegedAuthorization = (outputDirectory: string, authorization: string | undefined): void => {
  const file: string = authorizationFile(outputDirectory)
  const directory: string = path.dirname(file)
  mkdirSync(directory, { recursive: true })
  chmodSync(directory, OWNER_ONLY)
  writeJson(file, { authorization })
}

/**
 * The session the unprivileged sign-in setup saved.
 * @param outputDirectory the run's output directory.
 * @returns the options of a request context in that session, or undefined when the setup saved none.
 */
export const unprivilegedSession = (outputDirectory: string): UnprivilegedSession | undefined => {
  const storageState: string = unprivilegedSessionFile(outputDirectory)
  if (!existsSync(storageState)) {
    return undefined
  }
  const saved: unknown = readJson(authorizationFile(outputDirectory))
  const authorization: string = asText(readKey(saved, 'authorization'))
  return { storageState, extraHTTPHeaders: authorization === '' ? {} : { authorization } }
}
