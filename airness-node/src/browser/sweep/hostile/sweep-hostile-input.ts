// The sweep's last step: it asks every kind of address with a parameter, every part of a path a route reads, and every
// kind of form an anonymous visitor sees, with the values of `hostile-input-policy.ts`. It runs once every other pass
// and specification has finished, because a form it sends may write what they would then read.
//
// Addresses are asked as each visitor of the sweep, and must not change state on a GET. Forms are sent as the anonymous
// visitor alone: signed in, a form may delete a record, end the session or change the password it was opened with.
import { existsSync } from 'node:fs'
import { type APIRequestContext, expect, type Page, request, test } from '@playwright/test'
import { type BrowserFinding, findingLine } from '#src/browser/scan/browser-findings'
import { endedSessionIn } from '#src/browser/sweep/sweep-session'
import {
  type Discovery,
  discoveryFile,
  discoveryReportFile,
  isDiscovery,
  isDiscoveryReport,
  origin,
  preparePage,
  readJson,
  visitedAs,
} from '#src/browser/sweep/sweep-shared'
import { hasSignedInVisitor, sessionFile, type Visitor } from '#src/browser/sweep/sweep-visitors'
import { projectDirectory } from '#src/project-settings'
import { type FormPlace, fieldsOf, type InputAddress, inputAddresses } from './hostile-input-policy.js'
import { addressFindings, formFindings, INPUT_WITHIN_MS } from './hostile-requests.js'

/** What one visitor asked, for the coverage line and the verdict. */
interface Outcome {
  readonly line: string
  readonly failures: readonly string[]
}

const discovered = (visitor: Visitor): Discovery => {
  const discovery: Discovery | undefined = readJson(discoveryFile(test.info(), visitor), isDiscovery)
  if (discovery === undefined) {
    throw new Error(`discovery (${visitor}) did not record what to ask; its own test names the reason`)
  }
  return discovery
}

const probeRoute = (): string | undefined =>
  readJson(discoveryReportFile(test.info(), 'signed-in'), isDiscoveryReport)?.probeRoute

const outcomeOf = async (page: Page, visitor: Visitor): Promise<Outcome> => {
  const { inputs, samples }: Discovery = discovered(visitor)
  const addresses: readonly InputAddress[] = inputAddresses(origin, inputs.addresses, samples)
  const forms: readonly FormPlace[] = visitor === 'signed-in' ? [] : inputs.forms
  const parts: number = addresses.flatMap((address: InputAddress) => address.inputs).length
  const fields: number = forms.flatMap((form: FormPlace): readonly string[] => fieldsOf(form.names)).length
  test.setTimeout(test.info().timeout + (parts + fields) * INPUT_WITHIN_MS)
  const { outputDir } = test.info().project
  const context: APIRequestContext = await request.newContext({
    storageState: visitor === 'signed-in' ? sessionFile(outputDir) : { cookies: [], origins: [] },
    extraHTTPHeaders: { accept: 'text/html,application/xhtml+xml,*/*;q=0.8' },
  })
  try {
    const asked: readonly BrowserFinding[] = await addressFindings(page, context, addresses)
    const findings: readonly BrowserFinding[] = visitedAs([...asked, ...(await formFindings(page, forms))], visitor)
    // An address that ended the session left every later one answered by the sign-in page, which proves nothing.
    const ended: readonly string[] = visitor === 'signed-in' ? await endedSessionIn(context, probeRoute()) : []
    return {
      line:
        `hostile input (${visitor}): ${String(parts)} parameters and parts of paths, ${String(fields)} fields of ` +
        `${String(forms.length)} forms, ${String(findings.length)} findings`,
      failures: [...findings.map((finding: BrowserFinding): string => findingLine(finding)), ...ended],
    }
  } finally {
    await context.dispose()
  }
}

/**
 * Ask the application with input no reader would send, and fail on every input it failed on or obeyed.
 * @param page the test's page, without a session.
 */
export const expectHostileInputRefused = async (page: Page): Promise<void> => {
  await preparePage(page)
  const anonymous: Outcome = await outcomeOf(page, 'anonymous')
  const signedIn: readonly Outcome[] = hasSignedInVisitor(projectDirectory, existsSync)
    ? [await outcomeOf(page, 'signed-in')]
    : []
  const outcomes: readonly Outcome[] = [anonymous, ...signedIn]
  process.stdout.write(`\n${outcomes.map((outcome: Outcome): string => outcome.line).join('\n')}\n`)
  expect(
    outcomes.flatMap((outcome: Outcome): readonly string[] => outcome.failures),
    'input the application failed on or obeyed',
  ).toEqual([])
}
