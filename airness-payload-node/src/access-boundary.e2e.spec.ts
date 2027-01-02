// The Payload layer owns this specification and ships it compiled, so a project never holds a copy of it. What a
// project declares about it goes under the `airnessPayload` key of package.json: the permissions it grants a
// stranger on purpose, as `publicAccess`, and those it grants every signed-in account beyond them, as
// `signedInAccess`.
//
// The static rules read the access block a project wrote. They cannot see what `read: anyone` decides, because
// that is a name, and they cannot see what Payload made of the whole configuration after sanitisation. Payload
// answers the question itself: `/api/access` reports, for the caller making the request, what each collection
// and global permits. Called with no credentials it is exactly the anonymous view, and called as the account that
// may do least it is what every signed-in account may do.
//
// That account is the one the browser sweep asks the guarded pages again as, signed in by the member's own
// `tests/e2e/unprivileged-sign-in.setup.ts`, so a member without that setup is asked anonymously alone.
import { existsSync } from 'node:fs'
import { runLogLine } from '@airness/node/run-log'
import {
  hasUnprivilegedVisitor,
  UNPRIVILEGED_SETUP,
  type UnprivilegedSession,
  unprivilegedSession,
} from '@airness/node/unprivileged-session'
import { type APIRequestContext, type APIResponse, expect, request as requests, test } from '@playwright/test'
import { configuredFields, declaredAccess } from './access.js'
import {
  type AccessReport,
  accessReportOf,
  isSignedIn,
  staleDeclarations,
  undeclaredGrants,
  withoutBookkeeping,
} from './access-boundary.js'
import type { ConfiguredFields } from './configured-fields.js'
import { internalDeclarations } from './internal-fields.js'
import type { DeclaredAccess } from './payload-settings.js'
import { subtreeCoverage } from './subtree-coverage.js'

// Payload's own endpoint for what the caller making this request may do; it exists in every Payload application.
const ACCESS_ENDPOINT: string = '/api/access'

// A trace keeps the headers of every request, and with them what signs the account in, wherever a run's results go.
test.use({ trace: 'off' })

// The error of a request that got no answer quotes the headers it sent, so it is dropped rather than printed.
const answerTo = async (caller: APIRequestContext, origin: string): Promise<APIResponse<unknown> | undefined> => {
  try {
    return await caller.get(`${origin}${ACCESS_ENDPOINT}`)
  } catch {
    return undefined
  }
}

const reportFor = async (caller: APIRequestContext, origin: string): Promise<AccessReport> => {
  expect(origin, 'the harness Playwright configuration must declare a server URL').not.toBe('')
  const answer: APIResponse<unknown> | undefined = await answerTo(caller, origin)
  expect(answer?.ok(), `${ACCESS_ENDPOINT} did not answer; every Payload application serves it`).toBe(true)
  return accessReportOf(await answer?.json())
}

const reportForUnprivileged = async (outputDirectory: string, origin: string): Promise<AccessReport> => {
  const session: UnprivilegedSession | undefined = unprivilegedSession(outputDirectory)
  expect(session, `${UNPRIVILEGED_SETUP} finished without calling saveSweepSession`).toBeDefined()
  const account: APIRequestContext = await requests.newContext(session)
  try {
    return await reportFor(account, origin)
  } finally {
    await account.dispose()
  }
}

const builtFields = async (): Promise<ConfiguredFields> => {
  const configured: ConfiguredFields = await configuredFields()
  expect(Object.keys(configured), 'the Payload configuration of the project holds no collection').not.toEqual([])
  return configured
}

// Printed before the verdict, so a run that passes shows it too. The coverage itself fails nothing.
const printCoverage = (caller: string, lines: readonly string[]): void => {
  const marked: readonly string[] = lines.map((line: string): string => runLogLine(`Open to ${caller}: ${line}`))
  process.stdout.write(marked.map((line: string): string => `${line}\n`).join(''))
}

test.describe('Access boundary', () => {
  test('an unauthenticated caller receives only the access the project declared', async ({
    request,
    baseURL: origin = '',
  }: {
    readonly request: APIRequestContext
    readonly baseURL: string | undefined
  }): Promise<void> => {
    // Anonymous by construction: the request fixture carries no credential, and the harness's configuration
    // sets no storage state a project could extend.
    const report: AccessReport = await reportFor(request, origin)
    const configured: ConfiguredFields = await builtFields()
    const declared: readonly DeclaredAccess[] = declaredAccess('publicAccess')
    printCoverage('a stranger', subtreeCoverage(report, declared, configured, 'publicAccess'))

    expect(report.canAccessAdmin ?? false, 'the admin panel must not admit an unauthenticated caller').toBe(false)
    expect(
      undeclaredGrants(report, declared, configured),
      'the running application grants these to anyone, and the project has not said it meant to. Close the ' +
        'access rule, or record the grant under airnessPayload.publicAccess with the reason it is intended',
    ).toEqual([])
    // An entry the application does not bear out records a decision with no effect, and covers the field the
    // day it is exposed again.
    expect(
      staleDeclarations(report, declared, configured),
      'the project declares these under airnessPayload.publicAccess, and the running application grants none of ' +
        'them to anyone. Correct the path, or remove the entry',
    ).toEqual([])
    expect(
      internalDeclarations(report, declared, configured),
      'the project opens these fields to anyone, and their label or description says they are internal or for ' +
        'editors. Close each with a read rule of its own and take it out of the entry, or, where anyone may read it, ' +
        'correct the label or name the field in the reason of the entry',
    ).toEqual([])
  })
})

if (hasUnprivilegedVisitor(process.cwd(), existsSync)) {
  test.describe('Access boundary of a signed-in account', () => {
    test('the account that may do least receives only the access the project declared', async ({
      baseURL: origin = '',
    }: {
      readonly baseURL: string | undefined
    }): Promise<void> => {
      const answered: AccessReport = await reportForUnprivileged(test.info().project.outputDir, origin)
      // Judged first, because a report made for a stranger grants too little to prove anything about an account.
      expect(
        isSignedIn(answered),
        `Payload answered the session ${UNPRIVILEGED_SETUP} saved as it answers a stranger. Check that the setup ` +
          'signs in before it calls saveSweepSession, and that it hands over the Authorization header, as ' +
          'saveSweepSession(page, { authorization }), when the application signs a request in by that header',
      ).toBe(true)
      const report: AccessReport = withoutBookkeeping(answered)
      const configured: ConfiguredFields = await builtFields()
      const anonymous: readonly DeclaredAccess[] = declaredAccess('publicAccess')
      const signedIn: readonly DeclaredAccess[] = declaredAccess('signedInAccess')
      // An entry of `publicAccess` covers here what a field rule grants an account and refuses a stranger.
      printCoverage('every signed-in account', [
        ...subtreeCoverage(report, anonymous, configured, 'publicAccess'),
        ...subtreeCoverage(report, signedIn, configured, 'signedInAccess'),
      ])

      expect(
        undeclaredGrants(report, [...anonymous, ...signedIn], configured),
        `the running application grants these to the account ${UNPRIVILEGED_SETUP} signs in, and so to every ` +
          'signed-in account, and the project has not said it meant to. Close the access rule, or record the grant ' +
          'under airnessPayload.signedInAccess with the reason it is intended',
      ).toEqual([])
      expect(
        staleDeclarations(report, signedIn, configured, 'signedInAccess'),
        'the project declares these under airnessPayload.signedInAccess, and the running application does not grant ' +
          'them to the account that may do least. Correct the path, or remove the entry',
      ).toEqual([])
    })
  })
}
