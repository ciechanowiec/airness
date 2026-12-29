// The browser contract's sign-in. Native login is off, and a seeded account authenticates with its API key, which
// Payload's own API-key strategy reads from the Authorization header alone. The browser sweep opens contexts of its own
// from the page's storage state, which carries cookies and no header, so this strategy reads the same key from a
// cookie and finds the account by the index Payload stores for it.
import { createHmac } from 'node:crypto'
import { type AuthStrategy, type AuthStrategyResult, parseCookies } from 'payload'

/** The cookie a specification or a sign-in setup sets to a seeded account's API key. */
const COOKIE: string = 'fixture-api-key'

const NAME: string = 'fixture-session'

const authenticate: AuthStrategy['authenticate'] = async ({ headers, payload }): Promise<AuthStrategyResult> => {
  const key: string | undefined = parseCookies(headers).get(COOKIE)
  if (key === undefined) {
    return { user: null }
  }
  const index: string = createHmac('sha256', payload.secret).update(key).digest('hex')
  const found = await payload.find({ collection: 'users', where: { apiKeyIndex: { equals: index } }, depth: 0, limit: 1 })
  const account = found.docs[0]
  return { user: account === undefined ? null : { ...account, collection: 'users', _strategy: NAME } }
}

/** Signs a request in by a seeded account's API key in a cookie. */
export const fixtureSession: AuthStrategy = { name: NAME, authenticate }
