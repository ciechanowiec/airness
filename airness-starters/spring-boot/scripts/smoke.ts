// Asks a deployed environment, from outside, whether it serves: the readiness endpoint answers 200, the home page
// answers 200, and starting a sign-in sends the browser on to the identity provider rather than back to this
// application, which is where a sign-in lands whose provider could not be reached. The release workflow runs it after
// each apply as `node scripts/smoke.ts <origin>`, with Node alone and no installed package.
//
// A failing round is asked again every few seconds until a few minutes have passed, which covers the moment after a
// deployment in which the edge still reaches an instance that is stopping.

const HEALTH_PATH: string = '/actuator/health/readiness'
const HOME_PATH: string = '/'
const SIGN_IN_PATH: string = '/oauth2/authorization/app'

const HTTP_OK: number = 200
const HTTP_FOUND: number = 302
const HTTP_SEE_OTHER: number = 303
const REDIRECTS: ReadonlySet<number> = new Set([HTTP_FOUND, HTTP_SEE_OTHER])
const REQUEST_TIMEOUT_MS: number = 10_000
const PATIENCE_MS: number = 180_000
const PAUSE_MS: number = 5000

const EXIT_SERVES: number = 0
const EXIT_FAILS: number = 1
const EXIT_USAGE: number = 2
// The arguments after the Node executable and the script.
const FIRST_ARGUMENT: number = 2

interface Check {
  readonly path: string
  readonly expectation: string
  readonly passes: (response: Response, origin: URL) => boolean
}

/** What a check of an environment found: the exit code and the lines that say why. */
export interface Verdict {
  readonly exitCode: number
  readonly report: string
}

const isOk = (response: Response): boolean => response.status === HTTP_OK

const isSentToProvider = (response: Response, origin: URL): boolean => {
  const location: string | null = response.headers.get('location')
  return REDIRECTS.has(response.status) && location !== null && new URL(location, origin).origin !== origin.origin
}

const CHECKS: readonly Check[] = [
  { path: HEALTH_PATH, expectation: 'answers 200', passes: isOk },
  { path: HOME_PATH, expectation: 'answers 200', passes: isOk },
  { path: SIGN_IN_PATH, expectation: 'redirects to the identity provider', passes: isSentToProvider },
]

const failureOf = async (check: Check, origin: URL): Promise<string | undefined> => {
  const target: URL = new URL(check.path, origin)
  try {
    const response: Response = await fetch(target, {
      redirect: 'manual',
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    })
    await response.body?.cancel()
    return check.passes(response, origin)
      ? undefined
      : `${target.href} ${check.expectation}, but answered ${String(response.status)}`
  } catch (error: unknown) {
    return `${target.href} ${check.expectation}, but could not be reached: ${String(error)}`
  }
}

const failuresOf = async (origin: URL, patienceMs: number, pauseMs: number): Promise<readonly string[]> => {
  const deadline: number = Date.now() + patienceMs
  for (;;) {
    const outcomes: readonly (string | undefined)[] = await Promise.all(
      CHECKS.map(async (check: Check): Promise<string | undefined> => failureOf(check, origin)),
    )
    const failures: readonly string[] = outcomes.filter(
      (failure: string | undefined): failure is string => failure !== undefined,
    )
    if (failures.length === 0 || Date.now() + pauseMs > deadline) {
      return failures
    }
    await new Promise<void>((resolve: () => void): void => {
      setTimeout(resolve, pauseMs)
    })
  }
}

/**
 * Checks the environment whose origin the arguments name until it serves or the patience runs out.
 * @param commandArguments the command's arguments, the origin first, such as `https://app.example.com`.
 * @param patienceMs how long a failing round is asked again.
 * @param pauseMs how long to wait between two rounds.
 * @returns the exit code, 0 when the environment serves, and the report to print.
 */
export const smoke = async (
  commandArguments: readonly string[],
  patienceMs: number = PATIENCE_MS,
  pauseMs: number = PAUSE_MS,
): Promise<Verdict> => {
  const [address]: readonly (string | undefined)[] = commandArguments
  if (address === undefined) {
    return { exitCode: EXIT_USAGE, report: 'Name the origin to check: node scripts/smoke.ts https://app.example.com\n' }
  }
  const failures: readonly string[] = await failuresOf(new URL(address), patienceMs, pauseMs)
  return failures.length === 0
    ? { exitCode: EXIT_SERVES, report: `${address} serves.\n` }
    : {
        exitCode: EXIT_FAILS,
        report: failures.map((failure: string): string => `Smoke check failed: ${failure}\n`).join(''),
      }
}

if (import.meta.main) {
  const verdict: Verdict = await smoke(process.argv.slice(FIRST_ARGUMENT))
  ;(verdict.exitCode === EXIT_SERVES ? process.stdout : process.stderr).write(verdict.report)
  process.exitCode = verdict.exitCode
}
